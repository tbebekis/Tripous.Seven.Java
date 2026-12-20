/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.nio.file.Path;
import java.sql.SQLException;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/** Verifies locking SQL and caller-controlled counter increments. */
class SqlLockingTest {
    private final DbConnectionInfo info = new DbConnectionInfo();
    private final SqlProvider provider = info.getSqlProvider();
    private final SqlStore store = new SqlStore(info);

    //  ● Private methods
    /** Lists the six SQL dialects without requiring external servers. */
    private static Stream<Arguments> queries() {
        return Stream.of(
                Arguments.of(SqlProviders.sqlite(), "SELECT * FROM Counter WHERE Id = :Id"),
                Arguments.of(new SqlProviderMsSql(), "SELECT * FROM [Counter] WITH (UPDLOCK, ROWLOCK) WHERE [Id] = :Id"),
                Arguments.of(new SqlProviderMySql(), "SELECT * FROM `Counter` WHERE `Id` = :Id FOR UPDATE"),
                Arguments.of(new SqlProviderPostgreSql(), "SELECT * FROM Counter WHERE Id = :Id FOR UPDATE"),
                Arguments.of(new SqlProviderFirebird(), "SELECT * FROM Counter WHERE Id = :Id WITH LOCK"),
                Arguments.of(new SqlProviderOracle(), "SELECT * FROM \"COUNTER\" WHERE \"ID\" = :Id FOR UPDATE"));
    }
    /** Prepares a file database shared by independent transactions. */
    private void initialize(Path folder) throws SQLException {
        info.setConnectionString("Database=" + folder.resolve("series.db"));
        store.execSql("CREATE TABLE Counter (Id INTEGER PRIMARY KEY, NextNumber INTEGER NOT NULL)");
        store.execSql("INSERT INTO Counter VALUES (1, 2147483648)");
    }
    /** Increments the test counter through the provider. */
    private DataRow increment(SqlTransactionContext context) throws SQLException {
        return provider.selectIncrementLocked(store, context, "Counter", "Id", 1, "NextNumber");
    }

    //  ● Dialect SQL
    /** Checks named binding and rejects invalid identifiers before executing any SQL. */
    @ParameterizedTest
    @MethodSource("queries")
    void buildsLockingSelect(SqlProvider dialect, String expected) {
        assertEquals(expected, dialect.selectForUpdateSql("Counter", "Id"));
        var plan = dialect.prepareCommand(expected, new SqlParams().add("Id", 7));
        assertEquals(expected.replace(":Id", "?"), plan.text());
        for (String invalid : new String[]{null, "", "1bad", "a.b", "bad name", "a;delete", "f()"}) {
            assertThrows(IllegalArgumentException.class, () -> dialect.selectForUpdateSql(invalid, "Id"));
            assertThrows(IllegalArgumentException.class, () -> dialect.selectForUpdateSql("Counter", invalid));
        }
        assertThrows(IllegalArgumentException.class, () -> dialect.selectForUpdateSql("Counter", "Id$Key"));
    }

    //  ● Counter updates
    /** A 64-bit counter returns its original value and remains subject to caller rollback. */
    @Test
    void returnsOriginalValueAndRollsBack(@TempDir Path folder) throws SQLException {
        initialize(folder);
        try (var context = store.beginTransactionContext()) {
            var original = increment(context);
            assertEquals(2147483648L, original.get("NextNumber"));
            assertEquals(1L, original.get("Id"));
            assertEquals(2147483649L, store.int64Result(context, "SELECT NextNumber FROM Counter", -1));
            assertTrue(context.isActive());
            context.rollback();
        }
        assertEquals(2147483648L, store.int64Result("SELECT NextNumber FROM Counter", -1));
    }
    /** Missing, ambiguous and null counters are rejected before the update. */
    @Test
    void rejectsInvalidInputs() throws SQLException {
        info.setConnectionString("Database=:memory:");
        try (var context = store.beginTransactionContext()) {
            store.execSql(context, "CREATE TABLE Counter (Id TEXT, NextNumber INTEGER)");
            store.execSql(context, "INSERT INTO Counter VALUES ('A',NULL),('B',1),('B',2),('O''Neil',3)");
            for (String key : new String[]{"A", "B", "missing"}) {
                assertThrows(IllegalStateException.class,
                        () -> provider.selectIncrementLocked(store, context, "Counter", "Id", key, "NextNumber"));
            }
            assertThrows(NullPointerException.class,
                    () -> provider.selectIncrementLocked(store, context, "Counter", "Id", null, "NextNumber"));
            assertThrows(IllegalArgumentException.class,
                    () -> provider.selectIncrementLocked(store, context, "Counter", "Id", "B", "NextNumber + 2"));
            assertEquals(6, store.integerResult(context, "SELECT SUM(NextNumber) FROM Counter", -1));
            var original = provider.selectIncrementLocked(store, context, "Counter", "Id", "O'Neil", "NextNumber");
            assertEquals(3L, original.get("NextNumber"));
            assertEquals(7, store.integerResult(context, "SELECT SUM(NextNumber) FROM Counter", -1));
        }
    }
    /** A trigger suppressing the write must prevent a successful reservation. */
    @Test
    void rejectsSkippedUpdate(@TempDir Path folder) throws SQLException {
        initialize(folder);
        store.execSql("CREATE TRIGGER skip BEFORE UPDATE ON Counter BEGIN SELECT RAISE(IGNORE); END");
        try (var context = store.beginTransactionContext()) {
            assertThrows(IllegalStateException.class, () -> increment(context));
            assertTrue(context.isActive());
        }
    }
}
