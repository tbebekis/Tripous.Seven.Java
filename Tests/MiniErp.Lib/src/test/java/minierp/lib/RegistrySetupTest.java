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
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.EnumSet;
import java.util.List;

import org.junit.jupiter.api.Test;
import tripous.Sys;
import tripous.data.*;

import static org.junit.jupiter.api.Assertions.*;

/** Verifies the asset, inventory, finance and pricing descriptors through live modules. */
class RegistrySetupTest extends RegistryVersion1Fixture {
    //  ● List queries
    /** Runs each list and filters the result by a projected column, including joined fields. */
    private void checkList(String name, int rows, int filterCount, String field) throws SQLException {
        var def = DataRegistry.modules().get(name);
        def.checkDescriptor();
        var select = def.selectList().getFirst();
        try (var module = def.create(context)) {
            assertEquals(rows, module.listSelect(select), name);
            var tblList = module.listTable();
            for (var column : select.columnTypes().keySet()) {
                assertNotNull(tblList.findColumn(column), column);
            }
            var filters = module.getListFilterDefinitions(select);
            assertEquals(filterCount, filters.size());
            for (var filter : filters) {
                assertNotNull(tblList.findColumn(filter.fieldName()), filter.fieldName());
            }
            var selected = new SqlFilterDefs();
            var value = tblList.rows().getFirst().get(field);
            assertNotNull(value);
            var filter = filters.get(field);
            Object input = filter.filterDataType() == DataFieldType.Date && value instanceof LocalDateTime stamp
                    ? stamp.toLocalDate() : value;
            selected.add(filter.setValue(input));
            assertTrue(module.listSelect(select, selected) > 0);
            for (var row : module.listTable().rows()) {
                assertEquals(value, row.get(field));
            }
        }
    }
    /** Checks registration order and list metadata against the installed sample data. */
    @Test
    void lists() throws SQLException {
        assertEquals(List.of("AssetCategory", "AssetLocation", "AssetDepreciationMethod", "FixedAsset",
                "Carrier", "DiscountCategory", "ExpenseCategory", "ProductBrand", "SalesPerson",
                "SupplierCategory", "StockReason", "CashAccount", "FiscalYear", "PriceList", "ProductDimension"),
                DataRegistry.modules().stream().limit(15).map(ModuleDef::name).toList());
        checkList("FixedAsset", 2, 13, "AssetCategory__Name");
        checkList("StockReason", 4, 7, "StockDirection");
        checkList("CashAccount", 3, 8, "Currency__Code");
        checkList("FiscalYear", 2, 6, "StartDate");
        checkList("PriceList", 24, 15, "Product__Code");
        assertEquals(EnumSet.of(DataColumnType.Currency),
                DataRegistry.modules().get("CashAccount").selectList().getFirst().columnTypes().get("Balance"));
        assertEquals(EnumSet.of(DataColumnType.Currency),
                DataRegistry.modules().get("PriceList").selectList().getFirst().columnTypes().get("UnitPrice"));
    }

    //  ● Persistence
    /** Saves an asset with all four independent detail tables and the employee join. */
    @Test
    void fixedAsset() throws SQLException {
        var store = store();
        try (var module = DataRegistry.modules().get("FixedAsset").create(context)) {
            module.insert();
            var asset = module.currentRow();
            asset.set("Name", "Test equipment");
            asset.set("AssetCategoryId", store.stringResult("select Id from AssetCategory"));
            asset.set("AssetLocationId", store.stringResult("select Id from AssetLocation"));
            var assignment = module.getTable("AssetAssignment").addEmptyRow();
            assignment.set("PersonId", store.stringResult("select PersonId from AssetAssignment"));
            var maintenance = module.getTable("AssetMaintenance").addEmptyRow();
            var date = LocalDate.of(2026, 12, 20);
            maintenance.set("MaintenanceDate", date);
            maintenance.set("Description", "Service");
            maintenance.set("Cost", new BigDecimal("14.5678"));
            module.getTable("AssetDocument").addEmptyRow().set("Name", "Warranty");
            module.getTable("AssetInsurance").addEmptyRow().set("PolicyNumber", "POL-01");
            var id = module.commit(true);
            assertTrue(module.edit(id));
            assertEquals("AST-000003", module.currentRow().get("Code"));
            for (String name : List.of("AssetAssignment", "AssetMaintenance", "AssetDocument", "AssetInsurance")) {
                var tblDetail = module.getTable(name);
                assertEquals(1, tblDetail.rowCount(), name);
                assertEquals(id, tblDetail.rows().getFirst().get("FixedAssetId"));
            }
            assertNotNull(module.getTable("AssetAssignment").rows().getFirst().get("Person__Name"));
            var saved = module.getTable("AssetMaintenance").rows().getFirst();
            assertEquals(date, saved.get("MaintenanceDate"));
            assertEquals(new BigDecimal("14.5678"), saved.get("Cost"));
            assertTrue(Sys.toBoolean(module.getTable("AssetInsurance").rows().getFirst().get("IsActive")));
        }
    }
    /** Checks manual stock codes, status defaults and generated cash account numbers. */
    @Test
    void stockAndCash() throws SQLException {
        try (var module = DataRegistry.modules().get("StockReason").create(context)) {
            module.insert();
            module.currentRow().set("Name", "Test adjustment");
            module.currentRow().set("Code", "TEST-ADJ");
            module.commit(true);
            assertEquals("TEST-ADJ", module.currentRow().get("Code"));
            assertEquals(0, ((Number) module.currentRow().get("StockDirection")).intValue());
            for (String field : List.of("AffectsCost", "RequiresRemarks", "IsSystem")) {
                assertFalse(Sys.toBoolean(module.currentRow().get(field)));
            }
            assertTrue(Sys.toBoolean(module.currentRow().get("IsActive")));
        }
        try (var module = DataRegistry.modules().get("CashAccount").create(context)) {
            module.insert();
            module.currentRow().set("Name", "Test till");
            module.currentRow().set("CurrencyId", store().stringResult("select Id from Currency where Code='EUR'"));
            module.currentRow().set("Balance", new BigDecimal("23.4567"));
            module.commit(true);
            assertEquals("CASH-000004", module.currentRow().get("Code"));
            assertEquals(new BigDecimal("23.4567"), module.currentRow().get("Balance"));
        }
    }
    /** Reloads a fiscal year after changing the status of one period. */
    @Test
    void fiscalPeriods() throws SQLException {
        try (var module = DataRegistry.modules().get("FiscalYear").create(context)) {
            String id = store().stringResult("select Id from FiscalYear where Code='FY2025'");
            assertTrue(module.edit(id));
            var tblPeriods = module.getTable("FiscalPeriod");
            assertEquals(12, tblPeriods.rowCount());
            var period = tblPeriods.rows().getFirst();
            var key = period.get("Id");
            period.set("IsClosed", 1);
            module.commit(true);
            assertTrue(module.edit(id));
            var saved = tblPeriods.findRow("Id", key);
            assertEquals(id, saved.get("YearId"));
            assertTrue(Sys.toBoolean(saved.get("IsClosed")));
        }
    }
    /** Resolves the customer and product on a new price list entry after a round trip. */
    @Test
    void priceList() throws SQLException {
        var store = store();
        try (var module = DataRegistry.modules().get("PriceList").create(context)) {
            module.insert();
            var row = module.currentRow();
            row.set("PriceListTypeId", store.stringResult("select Id from PriceListType"));
            row.set("CustomerId", store.stringResult("select Id from Person where Code='CUST-ACME'"));
            row.set("ProductId", store.stringResult("select Id from Product where Code='000001'"));
            row.set("UnitOfMeasureId", store.stringResult("select PrimaryUnitOfMeasureId from Product where Code='000001'"));
            row.set("UnitPrice", new BigDecimal("123.4567"));
            var id = module.commit(true);
            assertTrue(module.edit(id));
            assertEquals("CUST-ACME", module.currentRow().get("Customer__Code"));
            assertEquals("000001", module.currentRow().get("Product__Code"));
            assertEquals("5200000000011", module.currentRow().get("Product__Barcode"));
            assertEquals(new BigDecimal("123.4567"), module.currentRow().get("UnitPrice"));
            assertEquals(0, ((BigDecimal) module.currentRow().get("MinQuantity")).signum());
        }
    }
}
