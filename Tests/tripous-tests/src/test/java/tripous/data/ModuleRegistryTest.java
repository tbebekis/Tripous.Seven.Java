/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

import org.junit.jupiter.api.Test;
import tripous.UserLevel;

import java.util.EnumSet;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Verifies registration and incremental changes to shared module definitions. */
class ModuleRegistryTest {
    //  ● Module registration
    /** Registration allows incomplete tables but requires a unique name. */
    @Test
    void registersByName() {
        assertThrows(IllegalArgumentException.class, () -> DataRegistry.addModule(" "));
        var module = DataRegistry.addModule("TestOrders");
        try {
            assertSame(module, DataRegistry.modules().get("TESTORDERS"));
            assertThrows(IllegalStateException.class, () -> DataRegistry.addModule("testorders"));
            assertEquals("TestOrders", module.table().name());
            var select = module.selectList().get("default");
            assertEquals("select * from TestOrders", select.sqlText());
            assertSame(module, select.owner());
            assertThrows(IllegalStateException.class, module::checkDescriptor);
            module.table().addStringId();
            module.checkDescriptor();
        } finally {
            DataRegistry.modules().remove(module);
        }
    }
    /** Updates target the first SELECT even when DEFAULT is a different entry. */
    @Test
    void updatesInPlace() {
        var module = DataRegistry.addOrUpdateModule("TestInvoices", "Invoices", "app.Invoices", "select 1",
                true, EnumSet.of(UserLevel.User));
        try {
            var key = module.table().addIntegerId();
            var first = module.selectList().getFirst();
            first.setName("Open");
            var filter = first.addFilter("Name");
            var second = module.selectList().add("DEFAULT", "select 2");
            assertSame(module, DataRegistry.addOrUpdateModule("testinvoices", null, null, "select 3"));
            assertEquals("TestInvoices", module.name());
            assertEquals("Invoices", module.titleKey());
            assertEquals("app.Invoices", module.className());
            assertSame(key, module.table().getField("Id"));
            assertSame(filter, module.selectList().getFirst().filterDefs().get("Name"));
            assertEquals("select 3", first.sqlText());
            assertEquals("select 2", second.sqlText());
            assertTrue(module.isSingleSelect());
            assertEquals(EnumSet.of(UserLevel.User), module.securityLevel());
            DataRegistry.addOrUpdateModule(module.name(), "New", "app.New", null, false, EnumSet.of(UserLevel.None));
            assertFalse(module.isSingleSelect());
            assertTrue(module.securityLevel().isEmpty());
            assertEquals("New", module.titleKey());
            assertEquals("app.New", module.className());
            assertEquals("select 3", first.sqlText());
            module.selectList().clear();
            DataRegistry.addOrUpdateModule(module.name());
            assertTrue(module.selectList().isEmpty());
            DataRegistry.addOrUpdateModule(module.name(), null, null, "select 4");
            assertSame(module, module.selectList().get("DEFAULT").owner());
        } finally {
            DataRegistry.modules().remove(module);
        }
    }

    //  ● Lookup list modules
    /** Checks all three lookup schemas against every supported explicit and configured key type. */
    @Test
    void matchesLookupSchemas() {
        var previous = DbConfig.defaultPrimaryKeyType();
        try {
            for (var type : List.of(DataFieldType.String, DataFieldType.Integer, DataFieldType.Int64)) {
                DbConfig.setDefaultPrimaryKeyType(type);
                for (boolean explicit : List.of(false, true)) {
                    var requested = explicit ? type : null;
                    if (explicit) {
                        DbConfig.setDefaultPrimaryKeyType(type == DataFieldType.String
                                ? DataFieldType.Integer : DataFieldType.String);
                    }
                    checkLookup(DataRegistry.addLookupListModule("Country", null, null, requested), type, false, false);
                    checkLookup(DataRegistry.addLookupListModuleWithCode("Country", null, null, requested),
                            type, true, false);
                    checkLookup(DataRegistry.addLookupListModuleWithCodeAndIsActive("Country", null, null, requested),
                            type, true, true);
                }
            }
        } finally {
            DbConfig.setDefaultPrimaryKeyType(previous);
        }
    }
    /** Compares the module to its physical schema and exercises the working table defaults. */
    private static void checkLookup(ModuleDef module, DataFieldType type, boolean code, boolean active) {
        try {
            module.checkDescriptor();
            assertTrue(module.isSingleSelect());
            assertFalse(module.useFilters());
            assertFalse(module.selectList().getFirst().useFilters());
            assertSame(module, module.selectList().getFirst().owner());
            assertEquals(type == DataFieldType.String, module.guidOids());
            var schema = DataTableDef.createLookup("Country", code, active, type);
            var table = module.table();
            assertEquals(schema.fields().size(), table.fields().size());
            for (var col : schema.fields()) {
                var field = table.getField(col.name());
                assertEquals(col.dataType(), field.dataType());
                assertEquals(col.isPrimaryKey() || col.required(), field.isRequired());
                assertEquals(!field.isRequired(), field.isNullable());
                if (field.dataType() == DataFieldType.String) {
                    assertEquals(col.length(), field.maxLength());
                }
            }
            if (active) {
                assertEquals("true", table.getField("IsActive").defaultValue());
                try (var tbl = table.createDescriptorTable()) {
                    assertEquals(1, tbl.newRow().get("IsActive"));
                }
            }
        } finally {
            DataRegistry.modules().remove(module);
        }
    }
    /** Renaming the table rewrites only the unchanged default SQL. */
    @Test
    void preservesCustomLookupFieldsAndSql() {
        var module = DataRegistry.addOrUpdateLookupListModule("Country", "TestPlaces", "Places", DataFieldType.Integer);
        try {
            var name = module.table().getField("Name").setMaxLength(200);
            var select = module.selectList().getFirst();
            assertSame(module, DataRegistry.addOrUpdateLookupListModuleWithCode("City", "testplaces"));
            assertEquals("select * from City", select.sqlText());
            assertEquals("Places", module.titleKey());
            assertSame(name, module.table().getField("Name"));
            assertEquals(200, name.maxLength());
            var code = module.table().getField("Code");
            select.setSqlText("select Id, Name from City");
            DataRegistry.addOrUpdateLookupListModuleWithCodeAndIsActive("Town", "TestPlaces", "Towns");
            assertEquals("select Id, Name from City", select.sqlText());
            assertEquals("Towns", module.titleKey());
            assertSame(code, module.table().getField("Code"));
            assertNotNull(module.table().findField("IsActive"));
            assertThrows(IllegalStateException.class, () -> DataRegistry.addOrUpdateLookupListModule(
                    "Region", "TestPlaces", "Regions", DataFieldType.Int64));
            assertEquals("Town", module.table().name());
            assertEquals("Towns", module.titleKey());
            module.checkDescriptor();
        } finally {
            DataRegistry.modules().remove(module);
        }
    }
    /** Existing custom key names and named queries survive lookup completion. */
    @Test
    void completesCustomLookup() {
        var module = DataRegistry.addModule("TestCustom");
        try {
            var key = module.table().addInt64Id("TownKey");
            var query = module.selectList().getFirst();
            query.setName("Custom");
            DataRegistry.addOrUpdateLookupListModule("Town", module.name());
            assertSame(key, module.table().getField("TownKey"));
            assertNull(module.table().findField("Id"));
            assertEquals(1, module.selectList().size());
            assertEquals("select * from TestCustom", query.sqlText());
            assertTrue(query.useFilters());
            module.checkDescriptor();
        } finally {
            DataRegistry.modules().remove(module);
        }
    }
}
