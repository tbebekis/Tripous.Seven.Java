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
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.nio.file.Path;
import java.sql.SQLException;
import java.util.Locale;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/** Verifies metadata completion on private module definitions and independent stock queries. */
public class DataModuleSchemaTest {
    private final DbConnectionInfo info = new DbConnectionInfo();
    private final boolean previous = DbConfig.allowUpdatingTableSchema();

    /** Derived descriptor used to exercise runtime copying. */
    public static class CustomDefinition extends ModuleDef {
        //  ● Construction
        /** Allows the descriptor to be copied by its runtime type. */
        public CustomDefinition() {
        }
    }

    //  ● Fixtures
    /** Prepares an isolated connection name and a local default database. */
    @BeforeEach
    void prepare(@TempDir Path directory) {
        info.setName("Module" + UUID.randomUUID());
        info.setConnectionString("Database=" + directory.resolve("module.db"));
        DbConfig.setAllowUpdatingTableSchema(true);
    }
    /** Restores the opt-in policy and releases only this test's registrations. */
    @AfterEach
    void restore() {
        DbConfig.setAllowUpdatingTableSchema(previous);
        Db.connections().remove(info.name());
        DbSchemas.remove(info.name());
    }
    /** Creates a descriptor with an initially empty top table. */
    private ModuleDef definition(String name) {
        var definition = new CustomDefinition();
        definition.setName("TestModule");
        definition.setConnectionName(info.name());
        definition.table().setName(name);
        return definition;
    }

    //  ● SQLite metadata
    /** Completion preserves explicit types and excludes generated columns from writes. */
    @Test
    void completesPrivateDefinition() throws SQLException {
        Db.connections().add(info);
        var store = new SqlStore(info);
        store.execSql("create table Country(Id text primary key, Name varchar(24) not null, Active integer, "
                + "Label text generated always as (upper(Name)) stored)");
        var definition = definition("Country");
        DbConfig.setAllowUpdatingTableSchema(false);
        assertThrows(IllegalStateException.class, definition::create);
        definition.table().addBoolean("Active");
        DbConfig.setAllowUpdatingTableSchema(true);
        try (var module = definition.create()) {
            assertNotSame(definition, module.moduleDef());
            assertInstanceOf(CustomDefinition.class, module.moduleDef());
            assertSame(module.moduleDef(), module.moduleDef().table().moduleDef());
            assertEquals(1, definition.table().fields().size());
            assertTrue(definition.selectList().isEmpty());
            assertEquals(DataFieldType.Boolean, module.moduleDef().table().getField("Active").dataType());
            assertFalse(module.moduleDef().table().getField("Name").isNullable());
            assertEquals(24, module.itemTable().findColumn("Name").maxLength());
            var sql = module.itemTable().sqls();
            assertTrue(sql.selectSql().contains("Label"));
            assertFalse(sql.insertRowSql().contains("Label"));
            assertFalse(sql.updateRowSql().contains("Label"));
        }
    }
    /** A single declaration on either end propagates through a shared intermediate key. */
    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void propagatesIntegerWidths(boolean declareRoot) throws SQLException {
        Db.connections().add(info);
        var store = new SqlStore(info);
        for (String name : new String[]{"Country", "City", "Street"}) {
            store.execSql("create table " + name + "(Id integer primary key, Name text)");
        }
        var definition = definition("Country");
        var city = definition.table().addDetail("City", "Id", "Id");
        var street = city.addDetail("Street", "Id", "Id");
        (declareRoot ? definition.table() : street).addInteger("Id");
        try (var module = definition.create()) {
            for (var tbl : module.tables()) {
                assertEquals(Integer.class, tbl.findColumn("Id").type());
            }
            assertTrue(city.fields().isEmpty());
            assertEquals(declareRoot, definition.table().fields().containsName("Id"));
            assertEquals(!declareRoot, street.fields().containsName("Id"));
        }
        (declareRoot ? street : definition.table()).addInt64("Id");
        assertThrows(IllegalStateException.class, definition::create);
        assertTrue(city.fields().isEmpty());
    }
    /** A missing detail leaves the original tree untouched and permits a retry. */
    @Test
    void retriesAfterMissingMetadata() throws SQLException {
        Db.connections().add(info);
        var store = new SqlStore(info);
        store.execSql("create table Country(Id text primary key, Name text)");
        var definition = definition("Country");
        definition.table().addDetail("City", "Id", "CountryId");
        try (var module = new DataModule()) {
            assertThrows(IllegalStateException.class, () -> module.initialize(definition));
            assertFalse(module.isInitialized());
            assertTrue(definition.table().fields().isEmpty());
            store.execSql("create table City(Id text primary key, CountryId text)");
            module.initialize(definition);
            assertSame(module.itemTable(), module.getTable("City").master());
        }
    }

    //  ● Provider integration
    /** Uses a dedicated writable fixture connection and drops the uniquely named table afterwards. */
    @ParameterizedTest
    @EnumSource(DbServerType.class)
    void completesAndLoadsStocks(DbServerType type) throws SQLException {
        if (type != DbServerType.Sqlite) {
            String key = "TRIPOUS_TEST_" + type.name().toUpperCase(Locale.ROOT) + "_MODULE_CONNECTION_STRING";
            String source = System.getenv(key);
            assumeTrue(source != null && !source.isBlank(), key + " is not configured.");
            info.setDbServerType(type);
            info.setConnectionString(source);
        }
        Db.connections().add(info);
        var store = new SqlStore(info);
        String name = "TPM" + UUID.randomUUID().toString().replace("-", "").substring(0, 12).toUpperCase(Locale.ROOT);
        String text = type == DbServerType.Oracle ? "varchar2(24 char)" : "varchar(24)";
        String number = type == DbServerType.Oracle ? "number(9,0)" : "integer";
        store.execSql("create table " + name + "(Id " + number + " primary key, Caption " + text + " not null)");
        try {
            store.execSql("insert into " + name + "(Id, Caption) values (1, 'Athens')");
            store.execSql("insert into " + name + "(Id, Caption) values (2, 'Rome')");
            var definition = definition(name);
            definition.stocks().add(name, null);
            definition.stocks().add("OneCity", "select Caption from " + name + " where Id=1");
            try (var module = definition.create()) {
                assertTrue(definition.table().fields().isEmpty());
                assertEquals(24, module.itemTable().findColumn("Caption").maxLength());
                assertFalse(module.moduleDef().table().getField("Caption").isNullable());
                assertTrue(module.moduleDef().table().getField("Id").dataType().isInteger());
                assertEquals(0, module.itemTable().rowCount());
                assertEquals(0, module.listTable().rowCount());
                assertNotSame(module.itemTable(), module.stocks().get(name));
                assertEquals(2, module.stocks().get(name).rowCount());
                assertEquals(1, module.stocks().get("OneCity").rowCount());
                assertEquals("Athens", module.stocks().get("OneCity").rows().getFirst().get("Caption"));
            }
        } finally {
            store.execSql("drop table " + name);
        }
    }
}
