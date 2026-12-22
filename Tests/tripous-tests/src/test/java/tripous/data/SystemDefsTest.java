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
import tripous.UserContext;
import tripous.UserLevel;

import java.nio.file.Path;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/** Checks system module registration, editor metadata and local and JSON queries. */
class SystemDefsTest {
    private final DataFieldType previousKey = DbConfig.defaultPrimaryKeyType();
    private final String company = DbConfig.sysCompanyTableName();
    private final String config = DbConfig.sysConfigTableName();
    private final String languages = DbConfig.sysLangTableName();
    private final String series = DbConfig.sysNumberSeriesTableName();
    private final String users = DbConfig.sysAppUserTableName();
    private final LookupDef previousLookup = DataRegistry.lookups().find("ResetPeriod");
    private final List<ModuleDef> registered = new ArrayList<>();
    private final UserContext admin = new UserContext(AppUser.builder().id("Admin")
            .userLevel(EnumSet.of(UserLevel.Admin)).build());

    /** Drops only a table successfully created by this fixture. */
    private static final class TestTable implements AutoCloseable {
        private final SqlStore store;
        private final String name;

        //  ● Construction
        /** Uses the same portable DDL as the system installer. */
        TestTable(SqlStore store, DataTableDef schema) throws SQLException {
            this.store = store;
            name = schema.name();
            store.createTable(schema.getDefText());
        }

        //  ● Cleanup
        /** Removes the table before any tables it references. */
        @Override
        public void close() throws SQLException {
            store.execSql("drop table " + name + (store.serverType() == DbServerType.Oracle ? " purge" : ""));
        }
    }

    //  ● Fixture
    /** Restores the global conventions and removes temporary definitions. */
    @AfterEach
    void cleanup() {
        DbConfig.setDefaultPrimaryKeyType(previousKey);
        DbConfig.setSysCompanyTableName(company);
        DbConfig.setSysConfigTableName(config);
        DbConfig.setSysLangTableName(languages);
        DbConfig.setSysNumberSeriesTableName(series);
        DbConfig.setSysAppUserTableName(users);
        for (var definition : registered) {
            DataRegistry.modules().remove(definition);
        }
        var lookup = DataRegistry.lookups().find("ResetPeriod");
        if (previousLookup == null && lookup != null) {
            DataRegistry.lookups().remove(lookup);
        }
    }
    /** Checks common policies before opening a database connection. */
    private ModuleDef checkModule(ModuleDef definition, String name, String connection) {
        registered.add(definition);
        assertSame(definition, DataRegistry.modules().get(name));
        definition.checkDescriptor();
        assertTrue(definition.isSingleSelect());
        assertEquals(DataModule.class.getName(), definition.className());
        assertEquals(connection, definition.connectionName());
        assertEquals(EnumSet.of(UserLevel.Admin), definition.securityLevel());
        assertThrows(SecurityException.class, definition::create);
        assertEquals(1, definition.selectList().size());
        assertEquals("Default", definition.selectList().get(0).name());
        var id = definition.table().getField("Id");
        assertEquals(DataFieldType.String, id.dataType());
        assertEquals(40, id.maxLength());
        assertFalse(id.isNullable());
        return definition;
    }
    /** Builds a list filter request using the server definition for its type and operator. */
    private static JsonSelectFilter input(String name, Object value) {
        var filter = new JsonSelectFilter();
        filter.setName(name);
        filter.setValue(value);
        return filter;
    }

    //  ● Registration
    /** Checks inferred fields and verifies that registration leaves application lookups untouched. */
    @Test
    void registersDefaults() {
        DbConfig.setDefaultPrimaryKeyType(DataFieldType.Integer);
        String connection = DbConfig.defaultConnectionName();
        var companies = checkModule(SystemDefs.registerCompanyModule(), "SysCompany", connection);
        assertThrows(IllegalStateException.class, SystemDefs::registerCompanyModule);
        assertSame(companies, DataRegistry.modules().get("SysCompany"));
        assertTrue(companies.table().getField("Code").isRequired());
        assertFalse(companies.table().getField("Code").isNullable());
        var settings = checkModule(SystemDefs.registerConfigModule(), "SysConfig", connection);
        assertTrue(settings.table().getField("TextValue").isNullable());
        assertFalse(settings.selectList().get(0).sqlText().contains("TextValue"));
        var language = checkModule(SystemDefs.registerLanguagesModule(), "SysLang", connection);
        var languageTypes = language.selectList().get(0).columnTypes();
        assertEquals(EnumSet.of(DataColumnType.Boolean), languageTypes.get("IsDefault"));
        assertEquals(EnumSet.of(DataColumnType.Boolean), languageTypes.get("IsActive"));
        assertEquals("false", language.table().getField("IsDefault").defaultValue());
        assertEquals("true", language.table().getField("IsActive").defaultValue());
        assertEquals(List.of("Name", "Code", "CultureName", "IsActive", "IsDefault"),
                language.selectList().get(0).filterDefs().stream().map(SqlFilterDef::name).toList());
        var custom = DataRegistry.addLookup("resetPeriod");
        custom.setTableName("CustomPeriods");
        var numbers = checkModule(SystemDefs.registerNumberSeriesModule(), "SysNumberSeries", connection);
        var numberTypes = numbers.selectList().get(0).columnTypes();
        assertEquals(EnumSet.of(DataColumnType.Text), numberTypes.get("ResetPeriod"));
        assertEquals(EnumSet.of(DataColumnType.Boolean), numberTypes.get("IsActive"));
        assertEquals(custom.name(), numbers.table().getField("ResetPeriodId").lookupSource());
        assertSame(custom, DataRegistry.lookups().get("ResetPeriod"));
        assertEquals("CustomPeriods", custom.tableName());
        assertNull(custom.enumTypeName());
        assertEquals(List.of("Name", "Code", "IsActive", "LastResetValue", "NextNumber", "Pattern", "ResetPeriod"),
                numbers.selectList().get(0).filterDefs().stream().map(SqlFilterDef::name).toList());
    }

    //  ● Module operations
    /** Verifies company ordering and the difference between the configuration list and item. */
    private void checkCompanyAndConfig(SqlStore store, String connection) throws SQLException {
        var companies = checkModule(SystemDefs.registerCompanyModule(connection), "SysCompany", connection);
        try (var module = companies.create(admin)) {
            for (String code : List.of("B", "A")) {
                module.insert();
                module.currentRow().set("Code", code);
                module.currentRow().set("Name", "Company " + code);
                assertInstanceOf(String.class, module.commit(false));
            }
            assertEquals(2, module.listSelect(companies.selectList().get(0)));
            assertEquals("A", module.listTable().rows().getFirst().get("Code"));
        }
        var settings = checkModule(SystemDefs.registerConfigModule(connection), "SysConfig", connection);
        store.execSql("insert into " + settings.table().name()
                + " (Id, ScopeId, OwnerKey, Name, TextValue) values ('C1', 1, 'Owner', 'Test', 'Long text')");
        try (var module = settings.create(admin)) {
            assertEquals(1, module.listSelect(settings.selectList().get(0)));
            assertFalse(module.listTable().containsColumn("TextValue"));
            assertTrue(module.edit("C1"));
            assertEquals("Long text", module.currentRow().get("TextValue"));
        }
    }
    /** Checks Boolean defaults, edit flags in the packet and combined language filters. */
    private void checkLanguages(String connection) throws SQLException {
        var languages = checkModule(SystemDefs.registerLanguagesModule(connection), "SysLang", connection);
        try (var module = languages.create(admin)) {
            module.insert();
            assertEquals(0, module.currentRow().get("IsDefault"));
            assertEquals(1, module.currentRow().get("IsActive"));
            module.currentRow().set("Code", "FR");
            module.currentRow().set("Name", "French");
            module.currentRow().set("CultureName", "fr-FR");
            String id = (String) module.commit(true);
            var packet = module.jsonEdit(id);
            var colCode = packet.tables().getFirst().columns().stream()
                    .filter(col -> col.name().equalsIgnoreCase("Code")).findFirst().orElseThrow();
            var flags = FieldFlags.fromMask(colCode.flags());
            assertTrue(flags.contains(FieldFlags.ReadOnlyEdit));
            assertFalse(flags.contains(FieldFlags.ReadOnlyUI));
            var filters = new JsonSelectFilters();
            filters.add(input("CultureName", "fr-FR"));
            filters.add(input("IsActive", true));
            var result = module.jsonSelectList("Default", filters).table();
            assertEquals(1, result.rows().size());
            assertTrue(Arrays.asList(result.rows().getFirst().data()).contains("FR"));
            filters.getLast().setValue(false);
            assertTrue(module.jsonSelectList("Default", filters).table().rows().isEmpty());
        }
    }
    /** Checks the stored integer, editor lookup and projected enum name against the same period. */
    private void checkNumberSeries(String connection) throws SQLException {
        var numbers = checkModule(SystemDefs.registerNumberSeriesModule(connection), "SysNumberSeries", connection);
        var field = numbers.table().getField("ResetPeriodId");
        var lookup = DataRegistry.lookups().get(field.lookupSource()).create();
        for (var period : ResetPeriod.values()) {
            assertEquals(period.name(), lookup.findItem(period.value()).toString());
        }
        try (var module = numbers.create(admin)) {
            module.insert();
            assertEquals(0, module.currentRow().get("ResetPeriodId"));
            assertEquals(1, module.currentRow().get("NextNumber"));
            assertEquals(1, module.currentRow().get("IsActive"));
            module.currentRow().set("Code", "M");
            module.currentRow().set("Name", "Monthly");
            module.currentRow().set("Pattern", "{YYYY}-{MM}-{XXXX}");
            module.currentRow().set("ResetPeriodId", ResetPeriod.Month.value());
            module.commit(true);
            var select = numbers.selectList().get(0);
            var filters = new SqlFilterDefs();
            var period = filters.add("ResetPeriod");
            period.setValue("Week");
            assertEquals(0, module.listSelect(select, filters));
            period.setValue("Month");
            assertEquals(1, module.listSelect(select, filters));
            assertEquals("Month", module.listTable().rows().getFirst().get("ResetPeriod"));
            assertFalse(module.listTable().containsColumn("ResetPeriodId"));
            var remote = new JsonSelectFilters();
            remote.add(input("ResetPeriod", "Month"));
            var result = module.jsonSelectList("Default", remote).table();
            assertEquals(1, result.rows().size());
            assertTrue(Arrays.asList(result.rows().getFirst().data()).contains("Month"));
        }
    }
    /** Runs all four modules on isolated system tables with a numeric application key convention. */
    @ParameterizedTest
    @EnumSource(DbServerType.class)
    void runsSystemModules(DbServerType type, @TempDir Path directory) throws SQLException {
        String suffix = UUID.randomUUID().toString().replace("-", "").substring(0, 10).toUpperCase(Locale.ROOT);
        var info = new DbConnectionInfo();
        info.setName("SystemDefs" + suffix);
        info.setDbServerType(type);
        if (type == DbServerType.Sqlite) {
            info.setConnectionString("Database=" + directory.resolve("system.db"));
        } else {
            String key = "TRIPOUS_TEST_" + type.name().toUpperCase(Locale.ROOT) + "_MODULE_CONNECTION_STRING";
            String source = System.getenv(key);
            assumeTrue(source != null && !source.isBlank(), key + " is not configured.");
            info.setConnectionString(source);
        }
        DbConfig.setDefaultPrimaryKeyType(DataFieldType.Int64);
        DbConfig.setSysCompanyTableName("TPC" + suffix);
        DbConfig.setSysConfigTableName("TPF" + suffix);
        DbConfig.setSysLangTableName("TPL" + suffix);
        DbConfig.setSysNumberSeriesTableName("TPN" + suffix);
        DbConfig.setSysAppUserTableName("TPU" + suffix);
        Db.connections().add(info);
        var store = new SqlStore(info);
        try (var appUsers = new TestTable(store, SystemSchemaVersion1.createAppUserTable());
                var companies = new TestTable(store, SystemSchemaVersion1.createCompanyTable());
                var settings = new TestTable(store, SystemSchemaVersion1.createConfigTable(DbConfig.sysAppUserTableName()));
                var languages = new TestTable(store, SystemSchemaVersion1.createLanguageTable());
                var series = new TestTable(store, SystemSchemaVersion1.createNumberSeriesTable())) {
            checkCompanyAndConfig(store, info.name());
            checkLanguages(info.name());
            checkNumberSeries(info.name());
        } finally {
            Db.connections().remove(info.name());
            DbSchemas.remove(info.name());
        }
    }
}
