/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tripous.Json;
import tripous.PropertyChangedArgs;

import java.io.IOException;
import java.nio.file.Path;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.logging.Handler;
import java.util.logging.LogRecord;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.*;

/** Verifies the two SQL diagnostic switches and cleanup after execution errors. */
class SqlStoreLoggingTest {
    private final Logger logger = Logger.getLogger(SqlStore.class.getName());
    private final boolean propagate = logger.getUseParentHandlers();
    private final Capture capture = new Capture();
    private final DbGlobalSettings settings = Db.settings();
    private final String previous = Json.serialize(settings);
    private final DbConnectionInfo info = new DbConnectionInfo();
    private final SqlStore store = new SqlStore(info);

    //  ● Test isolation
    /** Collects records without emitting test values to the console. */
    @BeforeEach
    void startCapture() {
        logger.addHandler(capture);
        logger.setUseParentHandlers(false);
        info.setConnectionString("Database=:memory:");
    }
    /** Restores the global settings and log handlers. */
    @AfterEach
    void restore() {
        logger.removeHandler(capture);
        logger.setUseParentHandlers(propagate);
        Json.populateObject(settings, previous);
    }

    //  ● Logging
    /** Both switches must be enabled to emit actual values in binding order. */
    @Test
    void logsParameterValuesOnlyWhenRequested() throws SQLException {
        assertFalse(settings.logSqlParameterValues());
        var params = new SqlParams().add("Name", "O'Brien").add("Notes", null)
                .add("Data", new byte[]{1, 2, -1});
        String sql = "select :Name, :Notes, :Name, :Data";
        settings.setLogSqlParameterValues(true);
        store.selectResult(sql, null, params);
        assertTrue(capture.records.isEmpty());
        settings.setLogSqlParameterValues(false);
        settings.setLogSqlStatements(true);
        store.selectResult(sql, null, params);
        assertEquals("select ?, ?, ?, ?", capture.records.getFirst().getMessage());
        settings.setLogSqlParameterValues(true);
        store.selectResult(sql, null, params);
        assertEquals(List.of("select ?, ?, ?, ?", "1. Name = 'O''Brien'", "2. Notes = NULL",
                "3. Name = 'O''Brien'", "4. Data = 0x0102ff"),
                capture.records.getLast().getMessage().lines().toList());
        settings.setLogSqlStatements(false);
        store.selectResult(sql, null, params);
        assertEquals(2, capture.records.size());
    }
    /** Older settings reset the new option and actual changes notify subscribers once. */
    @Test
    void persistsOptIn(@TempDir Path folder) throws IOException {
        var file = folder.resolve("settings.json");
        var changes = new ArrayList<String>();
        Consumer<PropertyChangedArgs> listener = event -> changes.add(event.propertyName());
        settings.addPropertyChangedListener(listener);
        try {
            settings.setLogSqlParameterValues(true);
            settings.setLogSqlParameterValues(true);
            assertEquals(List.of("logSqlParameterValues"), changes);
            settings.save(file);
            settings.setLogSqlParameterValues(false);
            settings.load(file);
            assertTrue(settings.logSqlParameterValues());
            Json.populateObject(settings, "{\"LogSqlStatements\":true}");
            assertFalse(settings.logSqlParameterValues());
        } finally {
            settings.removePropertyChangedListener(listener);
        }
    }
    /** A failed list rolls back previous statements and logs the exception that reached the caller. */
    @Test
    void logsOriginalErrorAndRollsBackList(@TempDir Path folder) throws SQLException {
        info.setConnectionString("Database=" + folder.resolve("list.db"));
        store.execSql("create table sample(id integer primary key)");
        var error = assertThrows(SQLException.class, () -> store.execSql(List.of(
                "insert into sample values(1)", "insert into sample values(1)")));
        assertSame(error, capture.records.getLast().getThrown());
        assertEquals(0, store.integerResult("select count(*) from sample", -1));
    }

    /** A failed load releases the event suspension and leaves completion to the caller. */
    @Test
    void logsLoadFailureAndAllowsRetry() throws SQLException {
        try (var context = store.beginTransactionContext(); var tbl = new MemTable("Customers")) {
            var col = new DataColumn<>("Id", Long.class);
            col.setUnique(true);
            tbl.addColumn(col);
            var error = assertThrows(IllegalArgumentException.class,
                    () -> store.selectTo(context, tbl, "select 1 as Id union all select 1"));
            assertSame(error, capture.records.getLast().getThrown());
            assertFalse(tbl.isLoadingData());
            assertFalse(tbl.eventsDisabled());
            assertTrue(context.isActive());
            assertEquals(1, store.selectTo(context, tbl, "select 2 as Id"));
            assertEquals(2L, tbl.rows().getFirst().get(col));
            context.rollback();
            var inactive = assertThrows(IllegalStateException.class, () -> store.select(context, "select 1"));
            assertSame(inactive, capture.records.getLast().getThrown());
        }
    }

    /** A conflicting SQLite writer must retry the full transaction after the first commit. */
    @Test
    void reportsDeferredWriteConflict(@TempDir Path folder) throws SQLException {
        info.setConnectionString("Database=" + folder.resolve("writers.db") + ";busy_timeout=100");
        info.setCommandTimeoutSeconds(1);
        var provider = info.getSqlProvider();
        store.execSql("CREATE TABLE Counter (Id INTEGER PRIMARY KEY, NextNumber INTEGER NOT NULL)");
        store.execSql("INSERT INTO Counter VALUES (1, 42)");
        try (var first = store.beginTransactionContext(); var second = store.beginTransactionContext()) {
            var before = provider.selectIncrementLocked(store, first, "Counter", "Id", 1, "NextNumber");
            assertEquals(42L, before.get("NextNumber"));
            assertEquals(42, store.integerResult(second, "SELECT NextNumber FROM Counter", -1));
            var conflict = assertThrows(SQLException.class,
                    () -> provider.selectIncrementLocked(store, second, "Counter", "Id", 1, "NextNumber"));
            assertEquals(5, conflict.getErrorCode()); // SQLITE_BUSY
            assertSame(conflict, capture.records.getLast().getThrown());
            second.rollback();
            first.commit();
        }
        try (var retry = store.beginTransactionContext()) {
            var before = provider.selectIncrementLocked(store, retry, "Counter", "Id", 1, "NextNumber");
            assertEquals(43L, before.get("NextNumber"));
            retry.commit();
        }
        assertEquals(44, store.integerResult("SELECT NextNumber FROM Counter", -1));
    }

    //  ● Test logger
    /** Keeps log records inside the test. */
    private static final class Capture extends Handler {
        private final List<LogRecord> records = new ArrayList<>();

        /** Appends the diagnostic record. */
        @Override
        public void publish(LogRecord record) {
            records.add(record);
        }
        /** No buffering is required. */
        @Override
        public void flush() {
        }
        /** No external resources are held. */
        @Override
        public void close() {
        }
    }
}
