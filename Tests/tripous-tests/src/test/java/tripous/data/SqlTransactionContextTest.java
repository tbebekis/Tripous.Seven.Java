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

import java.lang.reflect.Proxy;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.logging.Handler;
import java.util.logging.LogRecord;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises actual SQLite transactions and JDBC failures without a mocking library. */
class SqlTransactionContextTest {
    private final SqlProvider provider = SqlProviders.sqlite();
    private final DbConnectionInfo info = new DbConnectionInfo();

    //  ● Private methods
    /** Inserts a row using the context's internal connection. */
    private void insert(SqlTransactionContext context, int id) throws SQLException {
        try (var command = context.activeConnection().prepareStatement("insert into sample values (?)")) {
            command.setInt(1, id);
            command.executeUpdate();
        }
    }

    //  ● Transaction lifetime
    /** Only the explicitly committed row survives across independent connections. */
    @Test
    void persistsOnlyCommittedChanges(@TempDir Path folder) throws SQLException {
        info.setConnectionString("Database=" + folder.resolve("test.db"));
        try (var context = provider.beginTransactionContext(info)) {
            assertTrue(context.isActive());
            assertFalse(context.isCompleted());
            try (var command = context.activeConnection().createStatement()) {
                command.executeUpdate("create table sample (id integer primary key)");
            }
            insert(context, 1);
            context.commit();
            assertTrue(context.isCompleted());
            assertFalse(context.isActive());
            assertThrows(IllegalStateException.class, context::commit);
            assertThrows(IllegalStateException.class, context::rollback);
            assertThrows(IllegalStateException.class, context::activeConnection);
            assertThrows(IllegalStateException.class, () -> context.beginTransaction(c -> fail()));
        }
        try (var context = provider.beginTransactionContext(info.jdbcConnectionSettings())) {
            insert(context, 2);
            context.rollback();
            assertTrue(context.isCompleted());
            assertFalse(context.isActive());
            assertThrows(IllegalStateException.class, context::commit);
        }
        var abandoned = provider.beginTransactionContext(info);
        var connection = abandoned.activeConnection();
        try (abandoned) {
            insert(abandoned, 3);
        }
        abandoned.close();
        assertTrue(connection.isClosed());
        assertFalse(abandoned.isActive());
        assertFalse(abandoned.isCompleted());
        assertThrows(IllegalStateException.class, abandoned::activeConnection);
        assertThrows(IllegalStateException.class, abandoned::rollback);
        assertThrows(SQLException.class, () -> {
            try (var context = provider.beginTransactionContext(info)) {
                insert(context, 4);
                insert(context, 4);
            }
        });
        try (var check = provider.openConnection(info);
             var command = check.createStatement();
             var rows = command.executeQuery("select id from sample")) {
            assertTrue(rows.next());
            assertEquals(1, rows.getInt(1));
            assertFalse(rows.next());
        }
    }
    /** The public API neither returns nor accepts JDBC connections. */
    @Test
    void keepsConnectionsInternal() {
        for (var type : List.of(SqlProvider.class, SqlProviderSqlite.class, SqlTransactionContext.class)) {
            for (var method : type.getMethods()) {
                assertFalse(Connection.class.isAssignableFrom(method.getReturnType()), method::getName);
                assertFalse(List.of(method.getParameterTypes()).contains(Connection.class), method::getName);
            }
        }
        assertEquals(0, SqlTransactionContext.class.getConstructors().length);
    }

    //  ● Isolation
    /** Checks all JDBC constants and the precedence of per-connection and global defaults. */
    @Test
    void appliesIsolationBeforeDisablingAutoCommit() throws SQLException {
        var previous = DbConfig.defaultTransactionIsolationLevel();
        try {
            DbConfig.setDefaultTransactionIsolationLevel(IsolationLevel.ReadCommitted);
            for (var level : IsolationLevel.values()) {
                info.setTransactionIsolationLevel(level);
                var probe = new Probe();
                try (var context = probe.beginTransactionContext(info)) {
                    int expected = switch (level) {
                        case Unspecified, ReadCommitted -> Connection.TRANSACTION_READ_COMMITTED;
                        case ReadUncommitted -> Connection.TRANSACTION_READ_UNCOMMITTED;
                        case RepeatableRead -> Connection.TRANSACTION_REPEATABLE_READ;
                        case Serializable -> Connection.TRANSACTION_SERIALIZABLE;
                    };
                    assertEquals(List.of("isolation=" + expected, "autoCommit=false"), probe.calls);
                    context.commit();
                }
            }
            DbConfig.setDefaultTransactionIsolationLevel(IsolationLevel.Unspecified);
            var probe = new Probe();
            try (var context = probe.beginTransactionContext(info.jdbcConnectionSettings())) {
                assertEquals(List.of("autoCommit=false"), probe.calls);
                context.rollback();
            }
            assertEquals(List.of("autoCommit=false", "rollback", "close"), probe.calls);
        } finally {
            DbConfig.setDefaultTransactionIsolationLevel(previous);
        }
    }

    //  ● Failures
    /** A failed begin releases the owned connection and preserves the original error. */
    @Test
    void closesAfterStartupFailure() {
        var probe = new Probe();
        probe.failures.add("setAutoCommit");
        assertEquals("setAutoCommit", assertThrows(SQLException.class,
                () -> probe.beginTransactionContext(info)).getMessage());
        assertEquals(List.of("autoCommit=false", "close"), probe.calls);
    }
    /** Failed explicit operations leave the caller able to attempt rollback. */
    @Test
    void allowsRollbackAfterFailedCommit() throws SQLException {
        var probe = new Probe();
        try (var context = probe.beginTransactionContext(info)) {
            probe.failures.add("commit");
            assertThrows(SQLException.class, context::commit);
            assertTrue(context.isActive());
            assertFalse(context.isCompleted());
            probe.failures.add("rollback");
            assertThrows(SQLException.class, context::rollback);
            assertTrue(context.isActive());
            probe.failures.clear();
            context.rollback();
            assertTrue(context.isCompleted());
        }
        assertEquals(List.of("autoCommit=false", "commit", "rollback", "rollback", "close"), probe.calls);
    }
    /** Cleanup always attempts close and cannot replace the original exception. */
    @Test
    void preservesOperationFailureDuringCleanup() throws SQLException {
        var probe = new Probe();
        var context = probe.beginTransactionContext(info);
        probe.failures.addAll(List.of("rollback", "close"));
        var error = new SQLException("operation");
        var logger = Logger.getLogger(SqlTransactionContext.class.getName());
        var handler = new CleanupLog();
        boolean propagate = logger.getUseParentHandlers();
        logger.addHandler(handler);
        logger.setUseParentHandlers(false);
        try {
            assertSame(error, assertThrows(SQLException.class, () -> {
                try (context) {
                    throw error;
                }
            }));
            context.close();
            assertEquals(List.of("rollback", "close"), handler.failures);
        } finally {
            logger.removeHandler(handler);
            logger.setUseParentHandlers(propagate);
        }
        assertEquals(List.of("autoCommit=false", "rollback", "close"), probe.calls);
    }

    //  ● Cleanup logging
    /** Collects expected errors from the JDK logger during the cleanup test. */
    private static final class CleanupLog extends Handler {
        private final List<String> failures = new ArrayList<>();

        /** Records the failed JDBC operation. */
        @Override
        public void publish(LogRecord record) {
            failures.add(record.getThrown().getMessage());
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

    //  ● Test provider
    /** Records calls and injects failures at selected JDBC operations. */
    private static final class Probe extends SqlProvider {
        private final List<String> calls = new ArrayList<>();
        private final List<String> failures = new ArrayList<>();

        /** Matches the default connection type. */
        @Override
        public DbServerType serverType() {
            return DbServerType.Sqlite;
        }
        /** Returns a minimal connection that rejects unexpected JDBC calls. */
        @Override
        Connection openConnection(JdbcConnectionSettings settings) {
            return (Connection) Proxy.newProxyInstance(Connection.class.getClassLoader(),
                    new Class<?>[]{Connection.class}, (proxy, method, args) -> {
                        String name = method.getName();
                        switch (name) {
                            case "isClosed" -> { return false; }
                            case "getAutoCommit" -> { return true; }
                            case "setTransactionIsolation" -> calls.add("isolation=" + args[0]);
                            case "setAutoCommit" -> calls.add("autoCommit=" + args[0]);
                            case "commit", "rollback", "close" -> calls.add(name);
                            default -> throw new AssertionError(name);
                        }
                        if (failures.contains(name)) {
                            throw new SQLException(name);
                        }
                        return null;
                    });
        }
    }
}
