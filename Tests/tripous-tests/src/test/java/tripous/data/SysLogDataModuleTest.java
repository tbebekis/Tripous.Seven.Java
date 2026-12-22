/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import tripous.AppUser;
import tripous.Sys;
import tripous.UserContext;
import tripous.UserLevel;

import java.nio.file.Path;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/** Exercises the independent system log writer and the administrative reader. */
class SysLogDataModuleTest {
    private static final String stamp = "2026-12-22 13:14:15.123";
    private static final String message = "Long log message ".repeat(600);
    private final String previousTable = DbConfig.sysLogTableName();
    private ModuleDef registered;

    //  ● Fixture
    /** Restores the table mapping and removes the test registration. */
    @AfterEach
    void cleanup() {
        DbConfig.setSysLogTableName(previousTable);
        if (registered != null) {
            DataRegistry.modules().remove(registered);
        }
    }
    /** Supplies a complete record with text exceeding two different schema limits. */
    private static void fill(DataRow row, String id, String time) {
        assertEquals(DataRowState.Detached, row.state());
        row.set("Id", id);
        row.set("LogTime", time);
        row.set("LogYear", 2026);
        row.set("LogMonth", 12);
        row.set("LogDayOfMonth", 22);
        row.set("LogUser", "Admin");
        row.set("LogHost", "Local");
        row.set("LogLevel", "Error");
        row.set("LogSource", "x".repeat(550));
        row.set("LogScope", "Test");
        row.set("LogEventId", "a".repeat(95) + "\uD83D\uDE00");
        row.set("LogMessage", message);
    }
    /** Creates a client filter using the declared condition. */
    private static JsonSelectFilter input(String name, Object value) {
        var filter = new JsonSelectFilter();
        filter.setName(name);
        filter.setValue(value);
        return filter;
    }

    //  ● Registration
    /** A private writer definition must never replace or weaken the registered reader. */
    @Test
    void separatesDefinitions() {
        registered = SystemDefs.registerSysLogModule();
        var writer = SystemDefs.createSysLogModule("Other");
        writer.setSecurityLevel(UserLevel.None);
        assertSame(registered, DataRegistry.modules().get("SysLog"));
        assertNotSame(writer.table(), registered.table());
        assertEquals("Other", writer.connectionName());
        assertEquals(DbConfig.defaultConnectionName(), registered.connectionName());
        assertTrue(registered.isSingleSelect());
        assertEquals(EnumSet.of(UserLevel.Admin), registered.securityLevel());
        assertThrows(SecurityException.class, registered::create);
        assertThrows(IllegalStateException.class, SystemDefs::registerSysLogModule);
        assertTrue(registered.table().getField("LogMessage").isLargeMemo());
        var select = registered.selectList().get("Default");
        assertEquals(List.of("LogTime", "Level", "LogUser", "Source", "Host", "Scope", "Year", "Month", "DayOfMonth"),
                select.filterDefs().stream().map(SqlFilterDef::name).toList());
        assertEquals(ConditionOp.Between, select.filterDefs().get("LogTime").conditionOp());
        assertEquals("LogLevel", select.filterDefs().get("Level").fieldName());
        assertEquals(DataFieldType.Integer, select.filterDefs().get("Year").filterDataType());
        try (var module = new SysLogDataModule()) {
            assertThrows(IllegalStateException.class, () -> module.append(row -> fill(row, "A", stamp)));
            assertThrows(NullPointerException.class, () -> module.append(null));
        }
    }

    //  ● Writing
    /** Checks successful and failed INSERTs with both SQL statement and error handlers enabled. */
    private static void checkAppend(SysLogDataModule module) throws SQLException {
        var info = Sys.logInfoProc();
        var error = Sys.logExceptionProc();
        boolean logging = Db.settings().logSqlStatements();
        var statements = new ArrayList<String>();
        var exceptions = new ArrayList<Throwable>();
        try {
            Db.settings().setLogSqlStatements(true);
            Sys.setLogInfoProc(statements::add);
            Sys.setLogExceptionProc(exceptions::add);
            module.append(row -> fill(row, "A", stamp));
            assertThrows(SQLException.class, () -> module.append(row -> fill(row, "A", stamp)));
            var failure = new IllegalArgumentException("Invalid entry");
            assertSame(failure, assertThrows(IllegalArgumentException.class, () -> module.append(row -> {
                fill(row, "B", stamp);
                throw failure;
            })));
            assertTrue(statements.isEmpty());
            assertTrue(exceptions.isEmpty());
        } finally {
            Sys.setLogInfoProc(info);
            Sys.setLogExceptionProc(error);
            Db.settings().setLogSqlStatements(logging);
        }
        assertEquals(0, module.itemTable().rowCount());
        assertEquals(DataMode.None, module.state());
        assertEquals(1, module.store().int64Result("select count(*) from " + module.itemTable().name(), -1));
    }
    /** SQLite RAISE(FAIL) leaves the inserted row in the transaction until the writer rolls back. */
    private static void checkRollback(SysLogDataModule module) throws SQLException {
        var store = module.store();
        String table = module.itemTable().name();
        store.execSql("create trigger fail_log after insert on " + table
                + " begin select raise(fail, 'After insert'); end");
        try {
            assertThrows(SQLException.class, () -> module.append(row -> fill(row, "C", stamp)));
            assertEquals(0, store.int64Result("select count(*) from " + table + " where Id = 'C'", -1));
        } finally {
            store.execSql("drop trigger fail_log");
        }
    }
    /** Appending a separate entry leaves the current row and its unsaved values intact. */
    private static void checkCurrentItem(SysLogDataModule module) throws SQLException {
        assertTrue(module.edit("A"));
        var row = module.currentRow();
        assertEquals(message, row.get("LogMessage"));
        assertEquals("x".repeat(512), row.get("LogSource"));
        assertEquals("a".repeat(95), row.get("LogEventId"));
        assertThrows(IllegalArgumentException.class, () -> row.set("LogSource", "x".repeat(550)));
        row.set("LogMessage", "Pending");
        var result = module.lastTableSetResult();
        module.append(other -> fill(other, "B", "2026-12-22 13:14:15.124"));
        assertSame(row, module.currentRow());
        assertSame(result, module.lastTableSetResult());
        assertEquals(DataMode.Edit, module.state());
        assertEquals("Pending", row.get("LogMessage"));
        assertTrue(module.hasChanges());
        assertThrows(UnsupportedOperationException.class, () -> module.commit(false));
        module.cancel();
        assertThrows(UnsupportedOperationException.class, module::insert);
        assertThrows(UnsupportedOperationException.class, () -> module.delete("A"));
        assertThrows(UnsupportedOperationException.class, () -> module.jsonDelete("B"));
        assertThrows(UnsupportedOperationException.class, module::listSave);
        assertTrue(module.edit("A"));
        assertEquals(message, module.currentRow().get("LogMessage"));
    }

    //  ● Reading
    /** Checks timestamp order, inclusive string ranges and the mapping of all nine public filter names. */
    private static void checkQueries(SysLogDataModule module) throws SQLException {
        var select = module.moduleDef().selectList().get("Default");
        assertEquals(2, module.listSelect(select));
        assertEquals("B", module.listTable().rows().getFirst().get("Id"));
        assertFalse(module.listTable().containsColumn("LogMessage"));
        var local = new SqlFilterDefs();
        local.add("LogTime").setConditionOp(ConditionOp.Between).setValue(stamp).setValue2(stamp);
        assertEquals(1, module.listSelect(select, local));
        assertEquals("A", module.listTable().rows().getFirst().get("Id"));
        var filters = new JsonSelectFilters();
        var time = input("LogTime", stamp);
        time.setValue2(stamp);
        filters.add(time);
        filters.add(input("Level", "Error"));
        filters.add(input("LogUser", "Admin"));
        filters.add(input("Source", "x".repeat(512)));
        filters.add(input("Host", "Local"));
        filters.add(input("Scope", "Test"));
        filters.add(input("Year", 2026));
        filters.add(input("Month", 12));
        filters.add(input("DayOfMonth", 22));
        var packet = module.jsonSelectList("Default", filters).table();
        assertEquals(1, packet.rows().size());
        assertEquals("A", packet.rows().getFirst().data()[0]);
        filters.getLast().setValue(23);
        assertTrue(module.jsonSelectList("Default", filters).table().rows().isEmpty());
    }
    /** Uses an isolated log table and a separate transaction for every append. */
    @ParameterizedTest
    @EnumSource(DbServerType.class)
    void writesAndReadsLog(DbServerType type, @TempDir Path directory) throws SQLException {
        String suffix = UUID.randomUUID().toString().replace("-", "").substring(0, 12).toUpperCase(Locale.ROOT);
        var info = new DbConnectionInfo();
        info.setName("Log" + suffix);
        info.setDbServerType(type);
        if (type == DbServerType.Sqlite) {
            info.setConnectionString("Database=" + directory.resolve("log.db"));
        } else {
            String key = "TRIPOUS_TEST_" + type.name().toUpperCase(Locale.ROOT) + "_MODULE_CONNECTION_STRING";
            String source = System.getenv(key);
            assumeTrue(source != null && !source.isBlank(), key + " is not configured.");
            info.setConnectionString(source);
        }
        DbConfig.setSysLogTableName("TPL" + suffix);
        Db.connections().add(info);
        try {
            var store = new SqlStore(info);
            var schema = SystemSchemaVersion1.createLogTable();
            store.createTable(schema.getDefText());
            try {
                registered = SystemDefs.registerSysLogModule(info.name());
                var admin = new UserContext(AppUser.builder().userLevel(EnumSet.of(UserLevel.Admin)).build());
                try (var reader = registered.create(admin)) {
                    var module = assertInstanceOf(SysLogDataModule.class, reader);
                    checkAppend(module);
                    if (type == DbServerType.Sqlite) {
                        checkRollback(module);
                    }
                    checkCurrentItem(module);
                    checkQueries(module);
                }
            } finally {
                store.execSql("drop table " + schema.name() + (type == DbServerType.Oracle ? " purge" : ""));
            }
        } finally {
            Db.connections().remove(info.name());
            DbSchemas.remove(info.name());
        }
    }
}
