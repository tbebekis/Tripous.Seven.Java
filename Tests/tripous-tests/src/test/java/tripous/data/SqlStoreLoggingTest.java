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
import tripous.Sys;
import tripous.TripousRuntimeException;

import java.io.IOException;
import java.nio.file.Path;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.*;

/** Verifies the two SQL diagnostic switches and cleanup after execution errors. */
class SqlStoreLoggingTest {
    private final Consumer<String> previousInfo = Sys.logInfoProc();
    private final Consumer<Throwable> previousException = Sys.logExceptionProc();
    private final Consumer<String> previousUi = Sys.uiLogProc();
    private final List<String> statements = new ArrayList<>();
    private final List<Throwable> errors = new ArrayList<>();
    private final DbGlobalSettings settings = Db.settings();
    private final String previous = Json.serialize(settings);
    private final DbConnectionInfo info = new DbConnectionInfo();
    private final SqlStore store = new SqlStore(info);

    //  ● Test isolation
    /** Collects records without emitting test values to the console. */
    @BeforeEach
    void startCapture() {
        Sys.setUiLogProc(null);
        Sys.setLogInfoProc(statements::add);
        Sys.setLogExceptionProc(errors::add);
        info.setConnectionString("Database=:memory:");
    }
    /** Restores the global settings and log handlers. */
    @AfterEach
    void restore() {
        Sys.setUiLogProc(previousUi);
        Sys.setLogInfoProc(previousInfo);
        Sys.setLogExceptionProc(previousException);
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
        assertTrue(statements.isEmpty());
        settings.setLogSqlParameterValues(false);
        settings.setLogSqlStatements(true);
        store.selectResult(sql, null, params);
        assertEquals("select ?, ?, ?, ?", statements.getFirst());
        settings.setLogSqlParameterValues(true);
        store.selectResult(sql, null, params);
        assertEquals(List.of("select ?, ?, ?, ?", "1. Name = 'O''Brien'", "2. Notes = NULL",
                "3. Name = 'O''Brien'", "4. Data = 0x0102ff"),
                statements.getLast().lines().toList());
        settings.setLogSqlStatements(false);
        store.selectResult(sql, null, params);
        assertEquals(2, statements.size());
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
        assertSame(error, errors.getLast());
        assertEquals(0, store.integerResult("select count(*) from sample", -1));
    }

    /** A failed load releases the event suspension and leaves completion to the caller. */
    @Test
    void logsLoadFailureAndAllowsRetry() throws SQLException {
        try (var context = store.beginTransactionContext(); var tbl = new MemTable("Customers")) {
            var col = new DataColumn<>("Id", Long.class);
            col.setUnique(true);
            tbl.addColumn(col);
            var error = assertThrows(TripousRuntimeException.class,
                    () -> store.selectTo(context, tbl, "select 1 as Id union all select 1"));
            assertSame(error, errors.getLast());
            assertInstanceOf(IllegalArgumentException.class, error.getCause());
            assertEquals("select 1 as Id union all select 1", error.data().get("SQL Statement"));
            assertFalse(tbl.isLoadingData());
            assertFalse(tbl.eventsDisabled());
            assertTrue(context.isActive());
            assertEquals(1, store.selectTo(context, tbl, "select 2 as Id"));
            assertEquals(2L, tbl.rows().getFirst().get(col));
            context.rollback();
            var inactive = assertThrows(TripousRuntimeException.class, () -> store.select(context, "select 1"));
            assertInstanceOf(IllegalStateException.class, inactive.getCause());
            assertSame(inactive, errors.getLast());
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
            assertSame(conflict, errors.getLast());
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
    /** Failing callbacks cannot interrupt a query or hide its original JDBC error. */
    @Test
    void isolatesBrokenCallbacks() throws SQLException {
        settings.setLogSqlStatements(true);
        Sys.setLogInfoProc(text -> {
            statements.add(text);
            throw new IllegalStateException("info callback");
        });
        Sys.setLogExceptionProc(error -> {
            errors.add(error);
            throw new IllegalStateException("exception callback");
        });
        assertEquals(42, store.integerResult("select 42", -1));
        assertEquals(List.of("select 42"), statements);
        var failure = assertThrows(SQLException.class, () -> store.selectResult("select * from MissingTable"));
        assertEquals(1, errors.size());
        assertSame(failure, errors.getFirst());
    }
    /** Diagnostic bindings require explicit consent even when preparing the SQL fails. */
    @Test
    void wrapsJdbcErrorsAndLimitsParameterData() {
        String sql = "select :Name, :Notes, :Photo from MissingTable";
        var params = new SqlParams().add("Name", "customer").add("Notes", null).add("Photo", new byte[3]);
        var failure = assertThrows(TripousSqlException.class, () -> store.selectResult(sql, null, params));
        assertSame(failure, errors.getFirst());
        var cause = assertInstanceOf(SQLException.class, failure.getCause());
        assertEquals(cause.getSQLState(), failure.getSQLState());
        assertEquals(cause.getErrorCode(), failure.getErrorCode());
        assertEquals(1, failure.data().size());
        assertEquals(sql, failure.data().get("SQL Statement"));
        settings.setLogSqlParameterValues(true);
        var detailed = assertThrows(TripousSqlException.class, () -> store.selectResult(sql, null, params));
        assertEquals("customer", detailed.data().get("Parameter: Name"));
        assertTrue(detailed.data().containsKey("Parameter: Notes"));
        assertNull(detailed.data().get("Parameter: Notes"));
        assertEquals("byte[3]", detailed.data().get("Parameter: Photo"));
        assertTrue(statements.isEmpty());
    }

    //  ● Scoped capture
    /** Capture follows the logging switch and DbIni exclusion, without appending values. */
    @Test
    void capturesOnlyEligiblePreparedStatements() throws SQLException {
        var captured = new ArrayList<String>();
        String previousTable = DbConfig.sysDbIniTableName();
        try {
            DbConfig.setSysDbIniTableName("CustomIni");
            int result = SqlStore.captureSqlStatements(() -> {
                store.selectResult("select 1");
                settings.setLogSqlStatements(true);
                settings.setLogSqlParameterValues(true);
                store.selectResult("select 2 as CUSTOMINI");
                return store.integerResult("select :Id", -1, new SqlParams().add("Id", 42));
            }, captured::add);
            assertEquals(42, result);
            assertEquals(List.of("select ?"), captured);
            assertEquals(1, statements.size());
            assertTrue(statements.getFirst().contains("Id = 42"));
        } finally {
            DbConfig.setSysDbIniTableName(previousTable);
        }
    }
    /** The outer consumer resumes after a failed nested operation and expires on return. */
    @Test
    void restoresNestedCaptureAfterFailure() throws SQLException {
        settings.setLogSqlStatements(true);
        var outer = new ArrayList<String>();
        var inner = new ArrayList<String>();
        SqlStore.captureSqlStatements(() -> {
            store.selectResult("select 1");
            assertThrows(TripousSqlException.class, () -> SqlStore.captureSqlStatements(() -> {
                store.selectResult("select 2");
                return store.selectResult("invalid SQL");
            }, inner::add));
            return store.selectResult("select 3");
        }, outer::add);
        store.selectResult("select 4");
        assertEquals(List.of("select 1", "select 3"), outer);
        assertEquals(List.of("select 2"), inner);
    }
    /** A capture consumer cannot prevent execution or regular logging. */
    @Test
    void isolatesBrokenCapture() throws SQLException {
        settings.setLogSqlStatements(true);
        int result = SqlStore.captureSqlStatements(() -> store.integerResult("select 7", -1), sql -> {
            throw new IllegalStateException("capture failed");
        });
        assertEquals(7, result);
        assertEquals(List.of("select 7"), statements);
    }
    /** Overlapping operations on separate threads cannot collect each other's commands. */
    @Test
    void isolatesConcurrentCaptures() throws Exception {
        settings.setLogSqlStatements(true);
        Sys.setLogInfoProc(null);
        var barrier = new CyclicBarrier(2);
        try (var pool = Executors.newFixedThreadPool(2)) {
            var first = pool.submit(() -> captureAfterBarrier(barrier, "select 1"));
            var second = pool.submit(() -> captureAfterBarrier(barrier, "select 2"));
            assertEquals(List.of("select 1"), first.get(10, TimeUnit.SECONDS));
            assertEquals(List.of("select 2"), second.get(10, TimeUnit.SECONDS));
        }
    }
    /** Waits until both consumers are bound before executing a query. */
    private List<String> captureAfterBarrier(CyclicBarrier barrier, String sql) throws Exception {
        var captured = new ArrayList<String>();
        SqlStore.captureSqlStatements(() -> {
            barrier.await(5, TimeUnit.SECONDS);
            return store.selectResult(sql);
        }, captured::add);
        return captured;
    }
}
