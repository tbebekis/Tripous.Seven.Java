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
import tripous.Sys;
import tripous.logging.LogEntry;
import tripous.logging.LogListener;
import tripous.logging.Logger;

import java.lang.reflect.Proxy;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;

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
        var previous = Sys.logExceptionProc();
        var failures = new ArrayList<String>();
        Sys.setLogExceptionProc(failure -> {
            failures.add(failure.getMessage());
            throw new IllegalStateException("exception callback");
        });
        try {
            assertSame(error, assertThrows(SQLException.class, () -> {
                try (context) {
                    throw error;
                }
            }));
            context.close();
            assertEquals(List.of("rollback", "close"), failures);
        } finally {
            Sys.setLogExceptionProc(previous);
        }
        assertEquals(List.of("autoCommit=false", "rollback", "close"), probe.calls);
    }

    /** Cleanup errors reach other listeners without returning to the failing writer. */
    @Test
    void excludesWriterFromCleanupErrors() {
        var probe = new Probe();
        probe.failures.addAll(List.of("rollback", "close"));
        var writes = new ArrayList<String>();
        var received = new ArrayList<String>();
        var previous = Sys.logExceptionProc();
        var writer = new LogListener(false) {
            /** Fails cleanup only for the initial event to bound deliveries even on regression. */
            @Override
            public void processLog(LogEntry entry) throws SQLException {
                writes.add(entry.text());
                if (entry.text().equals("write")) {
                    probe.beginTransactionContext(info).close();
                }
            }
        };
        var other = new LogListener(false) {
            /** Collects the independently delivered diagnostics. */
            @Override
            public void processLog(LogEntry entry) {
                received.add(entry.text());
            }
        };
        try {
            Sys.setLogExceptionProc(Logger::error);
            writer.register();
            other.register();
            Logger.info("write");
            Logger.flush();
            Logger.flush();
            assertEquals(List.of("write"), writes);
            assertEquals(List.of("write", "rollback", "close"), received);
        } finally {
            writer.unregister();
            other.unregister();
            Sys.setLogExceptionProc(previous);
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
