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
import tripous.AppUser;
import tripous.UserContext;
import tripous.UserLevel;
import tripous.data.logging.DbLogListener;
import tripous.logging.FileLogListener;
import tripous.logging.LogEntry;
import tripous.logging.LogLevel;
import tripous.logging.LogRecord;
import tripous.logging.Logger;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.EnumSet;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/** Exercises database and file delivery through the shared logger worker. */
class DbLogListenerTest {
    //  ● Fixture
    /** Registers an isolated database connection for the selected provider. */
    private static DbConnectionInfo connection(DbServerType type, Path directory) {
        var info = new DbConnectionInfo();
        info.setName("DatabaseLog" + UUID.randomUUID());
        info.setDbServerType(type);
        if (type == DbServerType.Sqlite) {
            info.setConnectionString("Database=" + directory.resolve("log.db"));
        } else {
            String key = "TRIPOUS_TEST_" + type.name().toUpperCase(Locale.ROOT) + "_MODULE_CONNECTION_STRING";
            String source = System.getenv(key);
            assumeTrue(source != null && !source.isBlank(), key + " is not configured.");
            info.setConnectionString(source);
        }
        Db.connections().add(info);
        return info;
    }
    /** Verifies all stored fields through the administrative reader. */
    private static void checkEntry(DataModule reader, LogEntry entry) throws SQLException {
        assertTrue(reader.edit(entry.id()));
        var row = reader.currentRow();
        var date = LocalDate.parse(entry.date());
        assertEquals(entry.id(), row.get("Id"));
        assertEquals(date.getYear(), row.get("LogYear"));
        assertEquals(date.getMonthValue(), row.get("LogMonth"));
        assertEquals(date.getDayOfMonth(), row.get("LogDayOfMonth"));
        assertEquals(entry.timeStampText(), row.get("LogTime"));
        assertEquals(entry.user(), row.get("LogUser"));
        assertEquals(entry.host(), row.get("LogHost"));
        assertEquals(entry.levelText(), row.get("LogLevel"));
        assertEquals("x".repeat(511), row.get("LogSource"));
        assertEquals(entry.scopeId(), row.get("LogScope"));
        assertEquals(entry.eventId(), row.get("LogEventId"));
        String message = (String) row.get("LogMessage");
        assertEquals(new LogRecord(entry).messageFull(), message);
        assertTrue(message.contains("Πελάτης"));
        assertTrue(message.contains("42"));
        assertTrue(message.contains("Test exception"));
    }
    /** A duplicate key must not interrupt file delivery or the next database write. */
    private static void checkDelivery(DbLogListener listener, Path folder, LogEntry first, LogEntry second)
            throws Exception {
        Logger.log(first);
        Logger.flush();
        listener.register();
        listener.register();
        try {
            var files = new FileLogListener(folder, "Events.log");
            try {
                Logger.log(first);
                Logger.log(first);
                Logger.log(second);
            } finally {
                files.unregister();
            }
        } finally {
            listener.unregister();
            Logger.flush();
        }
        Logger.info("After unregistration");
        Logger.flush();
        try (var paths = Files.list(folder)) {
            var logs = paths.toList();
            assertEquals(1, logs.size());
            var lines = Files.readAllLines(logs.getFirst());
            assertEquals(2, lines.stream().filter(line -> line.startsWith(first.id())).count());
            assertEquals(1, lines.stream().filter(line -> line.startsWith(second.id())).count());
        }
    }

    //  ● Registration
    /** The default listener needs neither a registered reader nor an admin user. */
    @Test
    void usesDefaultConnection(@TempDir Path directory) throws SQLException {
        var info = connection(DbServerType.Sqlite, directory);
        String previousConnection = DbConfig.defaultConnectionName();
        String previousTable = DbConfig.sysLogTableName();
        var previousReader = DataRegistry.modules().find("SysLog");
        try {
            DbConfig.setDefaultConnectionName(info.name());
            DbConfig.setSysLogTableName("DefaultLog");
            var store = new SqlStore(info);
            store.createTable(SystemSchemaVersion1.createLogTable().getDefText());
            var listener = new DbLogListener();
            try {
                Logger.info("Before registration");
                Logger.flush();
                assertEquals(0, store.int64Result("select count(*) from DefaultLog", -1));
                var entry = new LogEntry("Test", "", "", LogLevel.Info, null, "Default");
                listener.processLog(entry);
                assertEquals(entry.id(), store.stringResult("select Id from DefaultLog"));
                assertSame(previousReader, DataRegistry.modules().find("SysLog"));
            } finally {
                listener.unregister();
            }
        } finally {
            DbConfig.setDefaultConnectionName(previousConnection);
            DbConfig.setSysLogTableName(previousTable);
            Db.connections().remove(info.name());
            DbSchemas.remove(info.name());
        }
    }

    //  ● Provider integration
    /** Runs the writer against a private system table and verifies protected reader access. */
    @ParameterizedTest
    @EnumSource(DbServerType.class)
    void deliversEntries(DbServerType type, @TempDir Path directory) throws Exception {
        var info = connection(type, directory);
        String previousTable = DbConfig.sysLogTableName();
        String table = "TPD" + UUID.randomUUID().toString().replace("-", "").substring(0, 12).toUpperCase(Locale.ROOT);
        try {
            DbConfig.setSysLogTableName(table);
            var store = new SqlStore(info);
            store.createTable(SystemSchemaVersion1.createLogTable().getDefText());
            try {
                var definition = SystemDefs.registerSysLogModule(info.name());
                try {
                    var listener = new DbLogListener(info.name());
                    var first = new LogEntry("x".repeat(511) + "\uD83D\uDE00", "Import", "Event-7", LogLevel.Error,
                            new IllegalStateException("Test exception"), "Πελάτης " + "abc".repeat(3200),
                            Map.of("Code", 42));
                    first.setUser("Operator");
                    var second = new LogEntry("Service", "Job", "Event-8", LogLevel.Info, null, "Next entry");
                    second.setUser(null);
                    checkDelivery(listener, directory.resolve("files"), first, second);
                    assertEquals(2, store.int64Result("select count(*) from " + table, -1));
                    assertThrows(SQLException.class, () -> listener.processLog(first));
                    assertSame(definition, DataRegistry.modules().get("SysLog"));
                    assertThrows(SecurityException.class, definition::create);
                    var admin = new UserContext(AppUser.builder().userLevel(EnumSet.of(UserLevel.Admin)).build());
                    try (var reader = definition.create(admin)) {
                        checkEntry(reader, first);
                        assertTrue(reader.edit(second.id()));
                        assertEquals(type == DbServerType.Oracle ? null : "", reader.currentRow().get("LogUser"));
                        assertEquals(new LogRecord(second).messageFull(), reader.currentRow().get("LogMessage"));
                    }
                } finally {
                    DataRegistry.modules().remove(definition);
                }
            } finally {
                store.execSql("drop table " + table + (type == DbServerType.Oracle ? " purge" : ""));
            }
        } finally {
            DbConfig.setSysLogTableName(previousTable);
            Db.connections().remove(info.name());
            DbSchemas.remove(info.name());
        }
    }
}
