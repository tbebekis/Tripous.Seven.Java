/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package minierp.lib;

import java.nio.file.Path;
import java.sql.SQLException;
import java.util.EnumSet;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tripous.Sys;
import tripous.UserContext;
import tripous.data.*;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises version-one reference definitions through the public module API. */
class RegistryReferenceTest {
    private final DbConnectionInfo info = new DbConnectionInfo();
    private UserContext context;

    //  ● Fixture
    /** Registers the first version against a populated private SQLite database. */
    @BeforeEach
    void prepare(@TempDir Path directory) throws SQLException {
        info.setName("Ref" + UUID.randomUUID().toString().substring(0, 8));
        info.setDbServerType(DbServerType.Sqlite);
        info.setConnectionString("Database=" + directory.resolve("references.db"));
        SchemaTest.install(info, false);
        var user = new AppUserAccounts(info).createFirstAdministrator("tester", "First User", UUID.randomUUID() + "Aa1!");
        context = new UserContext(user);
        SampleData.load(info, user.id());
        Db.connections().add(info);
        var version = new RegistryVersion1();
        version.registerCodeProviders();
        version.registerLookups();
        version.registerLookupSources();
        version.registerLocators();
        version.registerModules();
        DataRegistry.locators().updateReferences();
        DataRegistry.modules().forEach(module -> module.setConnectionName(info.name()));
        DataRegistry.modules().updateReferences();
    }
    /** Removes the registrations made by this fixture. */
    @AfterEach
    void release() {
        DataRegistry.modules().clear();
        DataRegistry.locators().clear();
        DataRegistry.lookups().clear();
        DataRegistry.codeProviders().clear();
        Db.connections().remove(info.name());
    }

    //  ● Definitions
    /** Verifies the different projections and runs each reference list with all its filters. */
    @Test
    void referenceLists() throws SQLException {
        var references = List.of("AssetCategory", "AssetLocation", "AssetDepreciationMethod", "Carrier",
                "DiscountCategory", "ExpenseCategory", "ProductBrand", "SalesPerson", "SupplierCategory", "ProductDimension");
        assertEquals(references, DataRegistry.modules().stream().map(ModuleDef::name).filter(references::contains).toList());
        for (String name : references) {
            var def = DataRegistry.modules().get(name);
            def.checkDescriptor();
            var tbl = def.table();
            assertEquals("Id", tbl.keyField());
            assertEquals(96, tbl.getField("Name").maxLength());
            var select = def.selectList().getFirst();
            boolean code = List.of("Carrier", "ExpenseCategory", "SalesPerson").contains(name);
            boolean active = name.startsWith("Asset") || List.of("Carrier", "SalesPerson", "ProductDimension").contains(name);
            assertEquals(code, tbl.findField("Code") != null);
            assertEquals(active, tbl.findField("IsActive") != null);
            for (var field : tbl.fields()) {
                assertFalse(field.isNullable(), name + "." + field.name());
                var type = field.name().equals("IsActive") ? DataColumnType.Boolean : DataColumnType.Text;
                assertEquals(EnumSet.of(type), select.columnTypes().get(field.name()));
            }
            if (code) {
                var field = tbl.getField("Code");
                assertEquals(40, field.maxLength());
                assertTrue(field.flags().contains(FieldFlags.ReadOnlyEdit));
                assertEquals(name.equals("SalesPerson"), field.flags().contains(FieldFlags.ReadOnlyUI));
            }
            try (var module = def.create(context)) {
                assertTrue(module.listSelect(select) > 0, name);
                var filters = module.getListFilterDefinitions(select);
                assertEquals(tbl.fields().size() - 1, filters.size());
                var first = module.listTable().rows().getFirst();
                for (var filter : filters) {
                    assertEquals(ConditionOp.Equal, filter.conditionOp());
                    var value = first.get(filter.fieldName());
                    filter.setValue(filter.filterDataType() == DataFieldType.Boolean ? Sys.toBoolean(value) : value);
                }
                assertEquals(1, module.listSelect(select, filters), name);
            }
        }
    }

    //  ● Persistence
    /** Generates only automatic codes and preserves them across edits. */
    @Test
    void numbering() throws SQLException {
        try (var module = DataRegistry.modules().get("SalesPerson").create(context)) {
            module.insert();
            module.currentRow().set("Name", "New salesperson");
            var id = module.commit(true);
            assertEquals("0006", module.currentRow().get("Code"));
            assertTrue(Sys.toBoolean(module.currentRow().get("IsActive")));
            module.currentRow().set("Name", "Renamed salesperson");
            module.commit(true);
            assertTrue(module.edit(id));
            assertEquals("0006", module.currentRow().get("Code"));
        }
        try (var module = DataRegistry.modules().get("Carrier").create(context)) {
            module.insert();
            module.currentRow().set("Code", "MANUAL");
            module.currentRow().set("Name", "New carrier");
            module.commit(true);
            assertEquals("MANUAL", module.currentRow().get("Code"));
        }
    }
    /** Persists a new dimension value with its inherited parent key and active default. */
    @Test
    void dimensionValues() throws SQLException {
        try (var module = DataRegistry.modules().get("ProductDimension").create(context)) {
            module.insert();
            module.currentRow().set("Name", "Test length");
            var tblValues = module.getTable("ProductDimensionValue");
            var value = tblValues.newRow();
            value.set("Name", "Long");
            tblValues.addRow(value);
            var id = module.commit(true);
            assertTrue(module.edit(id));
            assertEquals(1, tblValues.rowCount());
            var saved = tblValues.rows().getFirst();
            assertEquals(id, saved.get("ProductDimensionId"));
            assertEquals("Long", saved.get("Name"));
            assertTrue(Sys.toBoolean(saved.get("IsActive")));
        }
    }
}
