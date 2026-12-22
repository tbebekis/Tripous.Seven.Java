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
import org.junit.jupiter.params.provider.EnumSource;
import tripous.Sys;

import java.nio.file.Path;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Locale;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/** Verifies duplicate handling against JDBC driver errors and ordinary store diagnostics. */
class UniqueConstraintTest {
    private final String table = "TPU" + UUID.randomUUID().toString().substring(0, 8).toUpperCase(Locale.ROOT);
    private final String insert = "insert into " + table + " (Id, LanguageId, ResKey) values (:Id, :Lang, :ResKey)";

    //  ● Fixtures
    /** Uses one private table on the selected server. */
    private DbConnectionInfo connection(DbServerType type, Path directory) {
        var info = new DbConnectionInfo();
        info.setName(table);
        info.setDbServerType(type);
        if (type == DbServerType.Sqlite) {
            info.setConnectionString("Database=" + directory.resolve("keys.db"));
        } else {
            String key = "TRIPOUS_TEST_" + type.name().toUpperCase(Locale.ROOT) + "_MODULE_CONNECTION_STRING";
            String source = System.getenv(key);
            assumeTrue(source != null && !source.isBlank(), key + " is not configured.");
            info.setConnectionString(source);
        }
        return info;
    }
    /** Builds a composite key independently of the primary key. */
    private SqlParams values(int id, int language, int key) {
        return new SqlParams().add("Id", id).add("Lang", language).add("ResKey", key);
    }
    /** Confirms that rollback undoes a preceding successful insert in the same transaction. */
    private void checkDuplicate(SqlStore store, SqlProvider provider, SqlParams params) throws SQLException {
        try (var context = store.beginTransactionContext()) {
            assertNull(store.insertOrGetDuplicate(context, insert, values(3, 2, 1)));
            var statements = new ArrayList<String>();
            var error = SqlStore.captureSqlStatements(() -> store.insertOrGetDuplicate(context, insert, params),
                    statements::add);
            assertNotNull(error);
            assertEquals(1, statements.size());
            assertEquals(insert, error.data().get("SQL Statement"));
            assertTrue(provider.isUniqueConstraintViolation(error));
            assertTrue(provider.isUniqueConstraintViolation(assertInstanceOf(SQLException.class, error.getCause())));
            context.rollback();
        }
        assertEquals(1, store.int64Result("select count(*) from " + table, -1));
    }
    /** Checks duplicate recovery, unrelated errors and normal statement logging separately. */
    private void checkInserts(SqlStore store, SqlProvider provider) throws SQLException {
        var errors = new ArrayList<Throwable>();
        var previous = Sys.logExceptionProc();
        boolean logging = Db.settings().logSqlStatements();
        try {
            Sys.setLogExceptionProc(errors::add);
            Db.settings().setLogSqlStatements(true);
            try (var context = store.beginTransactionContext()) {
                assertNull(store.insertOrGetDuplicate(context, insert, values(1, 1, 1)));
                context.commit();
            }
            checkDuplicate(store, provider, values(2, 1, 1));
            checkDuplicate(store, provider, values(1, 1, 2));
            assertTrue(errors.isEmpty(), errors::toString);
            try (var context = store.beginTransactionContext()) {
                String invalid = "insert into " + table + " (Id, LanguageId, ResKey) values (4, null, 2)";
                var failure = assertThrows(TripousSqlException.class,
                        () -> store.insertOrGetDuplicate(context, invalid, new SqlParams()));
                assertFalse(provider.isUniqueConstraintViolation(failure));
                assertEquals(invalid, failure.data().get("SQL Statement"));
                assertEquals(1, errors.size());
                assertSame(failure, errors.getFirst());
                context.rollback();
            }
            var ordinary = assertThrows(TripousSqlException.class, () -> store.execSql(insert, values(2, 1, 1)));
            assertTrue(provider.isUniqueConstraintViolation(ordinary));
            assertEquals(2, errors.size());
            assertSame(ordinary, errors.getLast());
        } finally {
            Db.settings().setLogSqlStatements(logging);
            Sys.setLogExceptionProc(previous);
        }
    }

    //  ● Diagnostics
    /** Distinguishes vendor codes from general integrity failures and follows JDBC chains. */
    @Test
    void matchesSpecificCodes() {
        for (var type : DbServerType.values()) {
            var provider = SqlProviders.getSqlProvider(type);
            assertFalse(provider.isUniqueConstraintViolation(null));
            assertFalse(provider.isUniqueConstraintViolation(new SQLException("duplicate key", "23000", 19)));
        }
        var chain = new SQLException("Batch failed");
        chain.setNextException(new SQLException("Unique index", "23000", 2601));
        assertTrue(SqlProviders.getSqlProvider(DbServerType.MsSql).isUniqueConstraintViolation(chain));
        var nested = new SQLException(new SQLException("Unique index", "23000", 335544349));
        assertTrue(SqlProviders.getSqlProvider(DbServerType.Firebird).isUniqueConstraintViolation(nested));
    }
    /** Executes real primary key, composite unique key and not-null violations. */
    @ParameterizedTest
    @EnumSource(DbServerType.class)
    void handlesDuplicateInserts(DbServerType type, @TempDir Path directory) throws SQLException {
        var info = connection(type, directory);
        var store = new SqlStore(info);
        store.execSql("create table " + table + " (Id integer not null primary key, LanguageId integer not null,"
                + " ResKey integer not null, unique (LanguageId, ResKey))");
        try {
            checkInserts(store, info.getSqlProvider());
        } finally {
            store.execSql("drop table " + table + (type == DbServerType.Oracle ? " purge" : ""));
        }
    }
}
