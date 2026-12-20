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
import java.math.BigDecimal;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises command preparation and execution through real SQLite statements. */
class SqlCommandTest {
    private final SqlProvider provider = SqlProviders.sqlite();
    private final DbConnectionInfo info = new DbConnectionInfo();

    //  ● Command preparation
    /** Missing and positional inputs fail before the driver sees the SQL. */
    @Test
    void checksReferencesBeforeAllocatingStatement() {
        var connection = (Connection) Proxy.newProxyInstance(Connection.class.getClassLoader(),
                new Class<?>[]{Connection.class}, (proxy, method, args) -> { throw new AssertionError(method); });
        var params = new SqlParams().add("Name", "secret");
        var error = assertThrows(IllegalArgumentException.class,
                () -> provider.createCommand(connection, "select :Name, :Missing", params));
        assertTrue(error.getMessage().contains("Missing"));
        assertFalse(error.getMessage().contains("secret"));
        assertThrows(IllegalArgumentException.class,
                () -> provider.createCommand(connection, "select :Name, ?", params));
        String sql = "SELECT CAST(:Value AS @INT64), '@DATE' -- @BOOL\n";
        var plan = provider.prepareCommand(sql, new SqlParams().add("Value", 5));
        assertEquals(sql.replace(":Value", "?"), plan.text());
    }
    /** The driver receives repeated values in source order without any string interpolation. */
    @Test
    void bindsRepeatedReferencesAndKeepsStatementMetadata() throws SQLException {
        info.setConnectionString("Database=:memory:");
        var params = new SqlParams().add("City", "Αθήνα").add("Name", "O'Brien :City ?").add("Unused", 12);
        String sql = "select :NAME, ':Name ?', :Name, :city /* :no */";
        try (var connection = provider.openConnection(info)) {
            var command = provider.createCommand(connection, sql, params);
            try (command) {
                assertEquals("select ?, ':Name ?', ?, ? /* :no */", command.commandText());
                assertEquals(List.of(params.get(1), params.get(1), params.get(0)), command.parameters());
                assertThrows(UnsupportedOperationException.class, command.parameters()::clear);
                try (var rows = command.statement().executeQuery()) {
                    assertTrue(rows.next());
                    assertEquals("O'Brien :City ?", rows.getString(1));
                    assertEquals(":Name ?", rows.getString(2));
                    assertEquals("O'Brien :City ?", rows.getString(3));
                    assertEquals("Αθήνα", rows.getString(4));
                }
            }
            assertTrue(command.statement().isClosed());
            assertFalse(connection.isClosed());
        }
    }
    /** A binding failure closes the statement while preserving the original exception. */
    @Test
    void closesFailedStatement() throws SQLException {
        info.setConnectionString("Database=:memory:");
        var failure = new SQLException("binding");
        class FailingProvider extends SqlProvider {
            PreparedStatement allocated;

            /** Uses SQLite syntax. */
            @Override
            public DbServerType serverType() {
                return DbServerType.Sqlite;
            }
            /** Fails after preparation to exercise command cleanup. */
            @Override
            void bindParameter(PreparedStatement statement, int index, SqlParam param) throws SQLException {
                allocated = statement;
                throw failure;
            }
        }
        var failing = new FailingProvider();
        try (var connection = provider.openConnection(info)) {
            assertSame(failure, assertThrows(SQLException.class,
                    () -> failing.createCommand(connection, "select :x", new SqlParams().add("x", 1))));
            assertTrue(failing.allocated.isClosed());
            assertFalse(connection.isClosed());
        }
    }

    /** A timeout failure releases the statement and retains a secondary close failure. */
    @Test
    void preservesTimeoutFailure() throws SQLException {
        var timeout = new SQLException("timeout");
        var cleanup = new SQLException("cleanup");
        var statement = (PreparedStatement) Proxy.newProxyInstance(PreparedStatement.class.getClassLoader(),
                new Class<?>[]{PreparedStatement.class}, (proxy, method, args) -> {
                    switch (method.getName()) {
                        case "setQueryTimeout" -> throw timeout;
                        case "close" -> throw cleanup;
                        default -> throw new AssertionError(method);
                    }
                });
        var connection = (Connection) Proxy.newProxyInstance(Connection.class.getClassLoader(),
                new Class<?>[]{Connection.class}, (proxy, method, args) -> switch (method.getName()) {
                    case "isClosed" -> false;
                    case "getAutoCommit" -> true;
                    case "setAutoCommit", "rollback", "close" -> null;
                    case "prepareStatement" -> statement;
                    default -> throw new AssertionError(method);
                });
        try (var context = new SqlTransactionContext(connection)) {
            context.beginTransaction(c -> c.setAutoCommit(false));
            assertSame(timeout, assertThrows(SQLException.class,
                    () -> provider.createCommand(context, "select 1", new SqlParams(), 3)));
            assertArrayEquals(new Throwable[]{cleanup}, timeout.getSuppressed());
            assertTrue(context.isActive());
        }
    }

    //  ● Transactional execution
    /** Verifies typed inputs, timeout, commit, rollback and a completed context. */
    @Test
    void executesCommandsInTransactions(@TempDir Path folder) throws SQLException {
        info.setConnectionString("Database=" + folder.resolve("commands.db"));
        var date = LocalDate.of(2026, 12, 20);
        var time = LocalDateTime.of(2026, 12, 20, 14, 35, 44);
        var bytes = new byte[]{0, 1, -1};
        var price = new BigDecimal("12.34");
        var values = new SqlParams().add("date", date).add("time", time).add("price", price)
                .add("flag", true).add("data", bytes).add("notes", null).add("id", 1);
        try (var context = provider.beginTransactionContext(info)) {
            try (var command = provider.createCommand(context,
                    "create table sample(id integer primary key, price numeric, flag integer, data blob, "
                            + "day text, stamp text, notes text)", new SqlParams(), 7)) {
                assertEquals(7, command.statement().getQueryTimeout());
                command.statement().executeUpdate();
            }
            try (var command = provider.createCommand(context,
                    "insert into sample values (:id, :price, :flag, :data, :date, :time, :notes)", values, 7)) {
                assertEquals(1, command.statement().executeUpdate());
            }
            try (var command = provider.createCommand(context,
                    "update sample set id = :id + 1 where id = :id", values, 7)) {
                assertEquals(1, command.statement().executeUpdate());
            }
            context.commit();
            assertThrows(IllegalStateException.class,
                    () -> provider.createCommand(context, "select 1", new SqlParams(), 7));
        }
        try (var context = provider.beginTransactionContext(info)) {
            try (var command = provider.createCommand(context,
                    "delete from sample where id = :id + 1", values, 7)) {
                assertEquals(1, command.statement().executeUpdate());
            }
            context.rollback();
        }
        try (var context = provider.beginTransactionContext(info);
             var command = provider.createCommand(context, "select * from sample", new SqlParams(), 7);
             var rows = command.statement().executeQuery()) {
            assertTrue(rows.next());
            assertEquals(2, rows.getInt("id"));
            assertEquals(price, rows.getBigDecimal("price"));
            assertTrue(rows.getBoolean("flag"));
            assertArrayEquals(bytes, rows.getBytes("data"));
            assertEquals(date, LocalDate.parse(rows.getString("day")));
            assertEquals(time, LocalDateTime.parse(rows.getString("stamp")));
            assertNull(rows.getObject("notes"));
            assertFalse(rows.next());
        }
    }
}
