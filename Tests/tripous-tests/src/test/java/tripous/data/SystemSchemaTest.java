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

import java.nio.file.Path;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises system schema registration, installation and recovery. */
class SystemSchemaTest {
    private static final List<String> names = List.of("SYS_NUMBER_SERIES", "SYS_LANG", "SYS_STR_RES",
            "SYS_APP_USER", "SYS_COMPANY", "SYS_CONFIG", "SYS_LOG");

    //  ● Private methods
    /** Creates a private SQLite database with foreign key enforcement enabled. */
    private static DbConnectionInfo sqlite(Path folder) {
        var info = new DbConnectionInfo();
        info.setName("System-" + UUID.randomUUID());
        info.setConnectionString("Database=" + folder.resolve("system.db") + ";foreign_keys=true");
        return info;
    }
    /** Verifies the initial row, settings entry and successful use of string keys for translations. */
    private static void verifyInstallation(DbConnectionInfo info, SqlStore store) throws SQLException {
        var schema = SystemSchema.register(info.name());
        assertSame(schema, SystemSchema.register(info.name().toUpperCase(Locale.ROOT)));
        assertEquals("System", schema.domain());
        assertEquals(1, schema.versions().size());
        schema.execute();
        schema.execute();
        for (String name : names) {
            assertTrue(store.tableExists(name), name);
        }
        assertEquals(1, new DbIni(info).readInteger("Database.Version." + info.name() + ".System", -1));
        assertEquals(0, store.integerResult("SELECT COUNT(*) FROM SYS_APP_USER", -1));
        assertEquals(1, store.integerResult("SELECT COUNT(*) FROM SYS_COMPANY", -1));
        assertEquals(SystemSchema.DEFAULT_COMPANY_ID,
                store.selectResult("SELECT Id FROM SYS_COMPANY WHERE Code = '001' AND Name = 'DEFAULT'"));
        store.execSql("INSERT INTO SYS_LANG (Id, Code, Name) VALUES ('lang-el', 'EL', 'Greek')");
        String id = UUID.randomUUID().toString();
        store.execSql("INSERT INTO SYS_STR_RES (Id, LanguageId, ResKey, ResValue) VALUES (:id, 'lang-el', 'City', 'City')",
                new SqlParams().add("id", id));
        assertEquals(id, store.selectResult("SELECT Id FROM SYS_STR_RES WHERE LanguageId = 'lang-el'"));
        verifyConfigColumns(store);
        verifyLogColumns(store);
        ConfigIntegration.verify(store);
    }
    /** Exercises the shared column names without identifier quoting, including on Firebird. */
    private static void verifyConfigColumns(SqlStore store) throws SQLException {
        store.execSql("INSERT INTO SYS_CONFIG (Id, ScopeId, OwnerKey, Name, ConfigValue, TextValue) "
                + "VALUES ('cfg', 0, 'SYSTEM', 'Language', 'EL', NULL)");
        assertEquals("EL", store.selectResult("SELECT ConfigValue FROM SYS_CONFIG WHERE Id = 'cfg'"));
        store.execSql("UPDATE SYS_CONFIG SET ConfigValue = 'EN' WHERE Id = 'cfg'");
        assertEquals("EN", store.selectResult("SELECT ConfigValue FROM SYS_CONFIG WHERE Id = 'cfg'"));
        String text = "Ελληνικό κείμενο\n".repeat(512);
        store.execSql("UPDATE SYS_CONFIG SET ConfigValue = NULL, TextValue = :content WHERE Id = 'cfg'",
                new SqlParams().add("content", text));
        assertEquals(text, store.stringResult("SELECT TextValue FROM SYS_CONFIG WHERE Id = 'cfg'"));
    }
    /** Exercises every unquoted system log column on each supported database. */
    private static void verifyLogColumns(SqlStore store) throws SQLException {
        String message = "Συμβάν εφαρμογής\n".repeat(512);
        store.execSql("""
                INSERT INTO SYS_LOG (Id, LogYear, LogMonth, LogDayOfMonth, LogTime, LogUser, LogHost,
                                     LogLevel, LogSource, LogScope, LogEventId, LogMessage)
                VALUES ('log', 2025, 12, 15, '2025-12-15 10:00:00.123', 'tester', 'localhost',
                        'Info', 'Customer', 'Save', '42', :message)
                """, new SqlParams().add("message", message));
        var row = store.selectResults("""
                SELECT Id, LogYear, LogMonth, LogDayOfMonth, LogTime, LogUser, LogHost,
                       LogLevel, LogSource, LogScope, LogEventId
                FROM SYS_LOG WHERE Id = 'log'
                """);
        assertNotNull(row);
        assertEquals("log", row.get("Id"));
        assertEquals(2025, ((Number) row.get("LogYear")).intValue());
        assertEquals(12, ((Number) row.get("LogMonth")).intValue());
        assertEquals(15, ((Number) row.get("LogDayOfMonth")).intValue());
        assertEquals("2025-12-15 10:00:00.123", row.get("LogTime"));
        assertEquals("tester", row.get("LogUser"));
        assertEquals("localhost", row.get("LogHost"));
        assertEquals("Info", row.get("LogLevel"));
        assertEquals("Customer", row.get("LogSource"));
        assertEquals("Save", row.get("LogScope"));
        assertEquals("42", row.get("LogEventId"));
        assertEquals(message, store.stringResult("SELECT LogMessage FROM SYS_LOG WHERE Id = 'log'"));
        assertEquals(1, store.execSql("""
                UPDATE SYS_LOG SET LogYear = 2026, LogMonth = 1, LogDayOfMonth = 16,
                    LogTime = '2026-01-16 10:00:00.000', LogHost = 'server', LogSource = 'Orders',
                    LogScope = 'Load', LogEventId = '43', LogMessage = 'Updated' WHERE Id = 'log'
                """));
        assertEquals("Updated", store.stringResult("""
                SELECT LogMessage FROM SYS_LOG WHERE Id = 'log' AND LogYear = 2026 AND LogMonth = 1
                    AND LogDayOfMonth = 16 AND LogTime = '2026-01-16 10:00:00.000' AND LogHost = 'server'
                    AND LogSource = 'Orders' AND LogScope = 'Load' AND LogEventId = '43'
                """));
    }

    //  ● Server integration
    /** Installs in a disposable database only after checking that all target names are unused. */
    static void verifyServer(DbConnectionInfo source, SqlStore store) throws SQLException {
        var tables = new ArrayList<>(names);
        tables.add("SYS_INI");
        for (String table : tables) {
            assertFalse(store.tableExists(table), table);
        }
        var info = new DbConnectionInfo();
        info.setName("System-" + UUID.randomUUID());
        info.setDbServerType(source.dbServerType());
        info.setConnectionString(source.connectionString());
        var previous = DbConfig.defaultPrimaryKeyType();
        Db.connections().add(info);
        try {
            DbConfig.setDefaultPrimaryKeyType(DataFieldType.Int64);
            verifyInstallation(info, store);
        } finally {
            DbConfig.setDefaultPrimaryKeyType(previous);
            Schemas.list().remove(Schemas.find("System", info.name()));
            Db.connections().remove(info.name());
            String purge = source.dbServerType() == DbServerType.Oracle ? " PURGE" : "";
            for (String name : tables.reversed()) {
                if (store.tableExists(name)) {
                    store.execSql("DROP TABLE " + name + purge);
                }
            }
        }
    }

    //  ● Registration
    /** Keeps the system log column order, names, types, lengths and required fields stable. */
    @Test
    void definesPortableLogColumns() {
        var fields = SystemSchemaVersion1.createLogTable().fields();
        assertEquals(List.of("Id", "LogYear", "LogMonth", "LogDayOfMonth", "LogTime", "LogUser",
                "LogHost", "LogLevel", "LogSource", "LogScope", "LogEventId", "LogMessage"),
                fields.stream().map(DataFieldDef::name).toList());
        assertTrue(fields.getFirst().isPrimaryKey());
        assertEquals(List.of("LogYear", "LogMonth", "LogDayOfMonth", "LogTime", "LogLevel"),
                fields.stream().filter(DataFieldDef::required).map(DataFieldDef::name).toList());
        assertEquals(List.of(40, 23, 96, 96, 96, 512, 512, 96), fields.stream()
                .filter(field -> field.dataType() == DataFieldType.String).map(DataFieldDef::length).toList());
        for (var field : fields.subList(1, 4)) {
            assertEquals(DataFieldType.Integer, field.dataType());
        }
        assertEquals(DataFieldType.TextBlob, fields.getLast().dataType());
    }
    /** All system keys are fixed while application keys still follow the default. */
    @Test
    void fixesSystemKeyTypesOnly() {
        var previous = DbConfig.defaultPrimaryKeyType();
        try {
            var applicationKey = new DataTableDef().addId();
            for (var type : List.of(DataFieldType.String, DataFieldType.Integer, DataFieldType.Int64)) {
                DbConfig.setDefaultPrimaryKeyType(type);
                var schema = SystemSchema.register("Test-" + UUID.randomUUID());
                try {
                    var version = schema.find(1);
                    assertEquals(names, version.tables().stream().map(SchemaItem::name).toList());
                    assertEquals(1, version.statementsAfter().size());
                    for (var item : version.tables()) {
                        assertTrue(item.sqlText().contains("\n    Id @NVARCHAR(40) @NOT_NULL PRIMARY KEY,"), item.name());
                    }
                    assertEquals(type, applicationKey.dataType());
                    assertEquals(DataFieldType.String, SystemSchemaVersion1.createLanguageTable()
                            .fields().getFirst().jsonDataType());
                } finally {
                    Schemas.list().remove(schema);
                }
            }
        } finally {
            DbConfig.setDefaultPrimaryKeyType(previous);
        }
    }
    /** References and seed SQL use the configured names at registration time. */
    @Test
    void usesConfiguredNames() {
        String oldAppUser = DbConfig.sysAppUserTableName();
        String oldCompany = DbConfig.sysCompanyTableName();
        String oldConfig = DbConfig.sysConfigTableName();
        String oldLog = DbConfig.sysLogTableName();
        String oldNumberSeries = DbConfig.sysNumberSeriesTableName();
        String oldLang = DbConfig.sysLangTableName();
        String oldStrRes = DbConfig.sysStrResTableName();
        var version = new Schema();
        try {
            DbConfig.setSysAppUserTableName("AppAppUser");
            DbConfig.setSysCompanyTableName("AppCompany");
            DbConfig.setSysConfigTableName("AppConfig");
            DbConfig.setSysLogTableName("AppLog");
            DbConfig.setSysNumberSeriesTableName("AppNumberSeries");
            DbConfig.setSysLangTableName("AppLang");
            DbConfig.setSysStrResTableName("AppStrRes");
            new SystemSchemaVersion1().register(version);
        } finally {
            DbConfig.setSysAppUserTableName(oldAppUser);
            DbConfig.setSysCompanyTableName(oldCompany);
            DbConfig.setSysConfigTableName(oldConfig);
            DbConfig.setSysLogTableName(oldLog);
            DbConfig.setSysNumberSeriesTableName(oldNumberSeries);
            DbConfig.setSysLangTableName(oldLang);
            DbConfig.setSysStrResTableName(oldStrRes);
        }
        var items = version.find(1).tables();
        assertEquals(List.of("AppNumberSeries", "AppLang", "AppStrRes", "AppAppUser", "AppCompany",
                "AppConfig", "AppLog"), items.stream().map(SchemaItem::name).toList());
        assertTrue(items.get(2).sqlText().contains("REFERENCES AppLang (Id)"));
        assertTrue(items.get(5).sqlText().contains("REFERENCES AppAppUser (Id)"));
        assertTrue(version.find(1).statementsAfter().getFirst().contains("INSERT INTO AppCompany"));
    }

    //  ● SQLite
    /** Replaying an unrecorded version leaves the existing company and its edited name intact. */
    @Test
    void preservesSeedAndEnforcesConstraints(@TempDir Path folder) throws SQLException {
        var info = sqlite(folder);
        var store = new SqlStore(info);
        Db.connections().add(info);
        try {
            verifyInstallation(info, store);
            store.execSql("UPDATE SYS_COMPANY SET Name = 'Edited'");
            new DbIni(info).writeInteger("Database.Version." + info.name() + ".System", 0);
            SystemSchema.register(info.name()).execute();
            assertEquals(1, store.integerResult("SELECT COUNT(*) FROM SYS_COMPANY", -1));
            assertEquals("Edited", store.selectResult("SELECT Name FROM SYS_COMPANY"));
            store.execSql("INSERT INTO SYS_NUMBER_SERIES (Id, Code, Name, Pattern) VALUES ('a','A','Alpha','{XXXX}')");
            assertEquals(1, store.integerResult("SELECT COUNT(*) FROM SYS_NUMBER_SERIES WHERE ResetPeriodId = 0 "
                    + "AND NextNumber = 1 AND IsActive = 1", -1));
            assertEquals(1, store.integerResult("SELECT COUNT(*) FROM SYS_LANG WHERE IsDefault = 0 AND IsActive = 1", -1));
            store.execSql("INSERT INTO SYS_CONFIG (Id, ScopeId, OwnerKey, Name) VALUES ('a',0,'SYSTEM','Test')");
            for (String sql : List.of(
                    "INSERT INTO SYS_CONFIG (Id, ScopeId, OwnerKey, Name) VALUES ('b',0,'SYSTEM','Test')",
                    "INSERT INTO SYS_CONFIG (Id, ScopeId, OwnerKey, Name, ModifiedBy) VALUES ('c',0,'X','Y','missing')",
                    "INSERT INTO SYS_STR_RES VALUES ('b','lang-el','City','Other')",
                    "INSERT INTO SYS_STR_RES VALUES ('c','missing','City','Other')",
                    "INSERT INTO SYS_NUMBER_SERIES (Id, Code, Name, Pattern) VALUES ('b','A','Beta','{XXXX}')")) {
                assertEquals(19, assertThrows(SQLException.class, () -> store.execSql(sql)).getErrorCode());
            }
        } finally {
            Schemas.list().remove(Schemas.find("System", info.name()));
            Db.connections().remove(info.name());
        }
    }
}
