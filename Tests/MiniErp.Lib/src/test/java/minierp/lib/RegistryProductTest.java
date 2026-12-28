/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package minierp.lib;

import java.math.BigDecimal;
import java.sql.SQLException;
import java.util.List;

import org.junit.jupiter.api.Test;
import tripous.data.*;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises product descriptors and commercial units on a populated SQLite database. */
class RegistryProductTest extends RegistryVersion1Fixture {
    //  ● Registration
    /** Creates the specialized module through its registered type. */
    private ProductDataModule createProduct() throws SQLException {
        return assertInstanceOf(ProductDataModule.class, DataRegistry.modules().get("Product").create(context));
    }
    /** Checks the projection, filtering and the complete two-level detail tree. */
    @Test
    void listAndDetails() throws SQLException {
        var def = DataRegistry.modules().get("Product");
        def.checkDescriptor();
        var details = List.of("ProductGroups", "ProductCategory", "ProductUnitOfMeasure", "ProductBarcode",
                "ProductSupplier", "BillOfMaterial", "ProductImage", "ProductAttribute", "ProductWarehouse");
        assertEquals(details, def.table().details().stream().map(TableDef::name).toList());
        try (var module = createProduct()) {
            var select = def.selectList().getFirst();
            assertEquals(8, module.listSelect(select));
            assertEquals(18, select.columnTypes().size());
            for (String column : select.columnTypes().keySet()) {
                assertNotNull(module.listTable().findColumn(column), column);
            }
            var filters = module.getListFilterDefinitions(select);
            assertEquals(13, filters.size());
            var selected = new SqlFilterDefs();
            selected.add(filters.get("Code").setValue("000001"));
            assertEquals(1, module.listSelect(select, selected));
            var row = module.listTable().rows().getFirst();
            assertEquals("Goods", row.get("ProductType"));
            assertEquals("Piece", row.get("PrimaryUnitOfMeasure__Name"));
            assertTrue(module.edit(row.get("Id")));
            for (String name : details) {
                var tblDetail = module.getTable(name);
                assertTrue(tblDetail.rowCount() > 0, name);
                assertEquals(row.get("Id"), tblDetail.rows().getFirst().get("ProductId"), name);
            }
            assertNotNull(module.getTable("ProductSupplier").rows().getFirst().get("Supplier__Name"));
            assertEquals(2, module.getApplicableUnitIds().size());
        }
    }

    //  ● Persistence
    /** Saves a new product with a component belonging to its bill of materials. */
    @Test
    void component() throws SQLException {
        var store = store();
        try (var module = createProduct()) {
            module.insert();
            var product = module.currentRow();
            product.set("Name", "Bundle");
            product.set("ProductTypeId", ProductType.Goods.value());
            product.set("PrimaryUnitOfMeasureId", store.stringResult("select Id from UnitOfMeasure where Code='H87'"));
            var tblBill = module.getTable("BillOfMaterial");
            var bill = tblBill.addEmptyRow();
            bill.set("Name", "Standard");
            bill.set("Quantity", BigDecimal.ONE);
            tblBill.setCurrentRow(bill);
            var line = module.getTable("BillOfMaterialLine").addEmptyRow();
            line.set("ProductId", store.stringResult("select Id from Product where Code='000001'"));
            line.set("Quantity", BigDecimal.TEN);
            var id = module.commit(true);
            assertTrue(module.edit(id));
            assertEquals("000009", module.currentRow().get("Code"));
            var saved = module.getTable("BillOfMaterialLine").rows().getFirst();
            assertEquals(module.getTable("BillOfMaterial").rows().getFirst().get("Id"), saved.get("BillOfMaterialId"));
            assertEquals("000001", saved.get("Product__Code"));
            assertEquals("Coffee Machine", saved.get("Product__Name"));
        }
    }
    /** Validates unsaved changes and rejects removal of a selected alternate unit. */
    @Test
    void commercialUnits() throws SQLException {
        var store = store();
        String id = store.stringResult("select Id from Product where Code='000001'");
        String unit = store.stringResult("select Id from UnitOfMeasure where Code='GRM'");
        try (var module = createProduct()) {
            assertTrue(module.edit(id));
            var product = module.currentRow();
            product.set("SalesUnitOfMeasureId", unit);
            var failure = assertThrows(IllegalStateException.class, () -> module.commit(true));
            assertTrue(failure.getMessage().startsWith("Default Sales Unit:"));
            var alternate = module.getTable("ProductUnitOfMeasure").addEmptyRow();
            alternate.set("UnitId", unit);
            alternate.set("Ratio", BigDecimal.ZERO);
            assertThrows(IllegalStateException.class, () -> module.checkCanCommit(false));
            alternate.set("Ratio", BigDecimal.TEN);
            alternate.set("IsActive", 0);
            assertThrows(IllegalStateException.class, () -> module.checkCanCommit(false));
            alternate.set("IsActive", 1);
            assertTrue(module.getApplicableUnitIds().contains(unit));
            product.set("PurchaseUnitOfMeasureId", unit);
            module.commit(true);
            assertTrue(module.edit(id));
            assertEquals(unit, module.currentRow().get("SalesUnitOfMeasureId"));
            var tblUnits = module.getTable("ProductUnitOfMeasure");
            var saved = tblUnits.rows().stream().filter(row -> unit.equals(row.get("UnitId"))).findFirst().orElseThrow();
            tblUnits.deleteRow(saved);
            module.currentRow().set("SalesUnitOfMeasureId", null);
            failure = assertThrows(IllegalStateException.class, () -> module.commit(false));
            assertTrue(failure.getMessage().startsWith("Default Purchase Unit:"));
            module.currentRow().set("PurchaseUnitOfMeasureId", module.currentRow().get("PrimaryUnitOfMeasureId"));
            module.commit(true);
            assertFalse(module.getApplicableUnitIds().contains(unit));
        }
    }
}
