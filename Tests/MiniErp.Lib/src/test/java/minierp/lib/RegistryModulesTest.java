/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package minierp.lib;

import java.sql.SQLException;
import java.time.LocalDate;
import java.util.List;

import org.junit.jupiter.api.Test;
import tripous.Sys;
import tripous.data.*;

import static org.junit.jupiter.api.Assertions.*;

/** Verifies the complete version-one registry and its remaining setup and project modules. */
class RegistryModulesTest extends RegistryVersion1Fixture {
    //  ● Definitions
    /** Checks named references throughout the item tree. */
    private void checkReferences(TableDef tbl) {
        for (var field : tbl.fields()) {
            if (field.lookupSource() != null && !field.lookupSource().isBlank()) {
                assertNotNull(DataRegistry.lookups().find(field.lookupSource()), field.lookupSource());
            }
            if (field.locator() != null && !field.locator().isBlank()) {
                assertNotNull(DataRegistry.locators().find(field.locator()), field.locator());
            }
        }
        tbl.details().forEach(this::checkReferences);
    }
    /** Checks every module in the original registration order. */
    @Test
    void versionOne() {
        var names = List.of("AssetCategory", "AssetLocation", "AssetDepreciationMethod", "FixedAsset",
                "Carrier", "DiscountCategory", "ExpenseCategory", "ProductBrand", "SalesPerson",
                "SupplierCategory", "StockReason", "CashAccount", "FiscalYear", "PriceList", "ProductDimension",
                "TaxClause", "TaxRate", "TaxRule", "Country", "Currency", "CustomerCategory", "TaxProductGroup",
                "Category", "UnitOfMeasure", "ProductGroup", "ProductAttributeGroup", "Product", "TaxOffice",
                "TaxBusinessGroup", "PersonRoleType", "ContactType", "Person", "Bank", "Company", "Warehouse",
                "PaymentTerm", "PaymentMethod", "CostCenter", "Project", "PriceListType", "TaxJurisdiction");
        assertEquals(names, DataRegistry.modules().stream().map(ModuleDef::name).toList());
        for (var def : DataRegistry.modules()) {
            def.checkDescriptor();
            checkReferences(def.table());
        }
    }

    //  ● List and item queries
    /** Runs the list, filters it by name and loads the corresponding item. */
    private void checkModule(String name, int rows, int filterCount) throws SQLException {
        var def = DataRegistry.modules().get(name);
        try (var module = def.create(context)) {
            var select = def.selectList().getFirst();
            assertEquals(rows, module.listSelect(select), name);
            var tblList = module.listTable();
            assertEquals(select.columnTypes().size(), tblList.columns().size(), name);
            for (String column : select.columnTypes().keySet()) {
                assertNotNull(tblList.findColumn(column), column);
            }
            var filters = module.getListFilterDefinitions(select);
            assertEquals(filterCount, filters.size(), name);
            for (var filter : filters) {
                assertNotNull(tblList.findColumn(filter.fieldName()), filter.fieldName());
            }
            var row = tblList.rows().getFirst();
            var value = row.get("Name");
            var id = row.get("Id");
            var selected = new SqlFilterDefs();
            selected.add(filters.get("Name").setValue(value));
            assertTrue(module.listSelect(select, selected) > 0, name);
            assertEquals(value, module.listTable().rows().getFirst().get("Name"), name);
            assertTrue(module.edit(id), name);
            assertEquals(value, module.currentRow().get("Name"), name);
        }
    }
    /** Exercises the setup and project modules against the installed sample data. */
    @Test
    void listsAndItems() throws SQLException {
        checkModule("Country", 40, 4);
        checkModule("Currency", 29, 4);
        checkModule("CustomerCategory", 5, 1);
        checkModule("Category", 6, 12);
        checkModule("UnitOfMeasure", 10, 2);
        checkModule("ProductGroup", 3, 4);
        checkModule("ProductAttributeGroup", 5, 3);
        checkModule("PersonRoleType", 5, 2);
        checkModule("ContactType", 4, 2);
        checkModule("Bank", 5, 2);
        checkModule("PaymentTerm", 3, 4);
        checkModule("PaymentMethod", 6, 3);
        checkModule("CostCenter", 5, 10);
        checkModule("Project", 3, 14);
        checkModule("PriceListType", 3, 7);
    }

    //  ● Persistence
    /** Saves a price list type in a new currency and checks its flags and joined list. */
    @Test
    void prices() throws SQLException {
        Object currency;
        try (var module = DataRegistry.modules().get("Currency").create(context)) {
            module.insert();
            module.currentRow().set("Code", "TST");
            module.currentRow().set("Name", "Test currency");
            module.currentRow().set("Symbol", "T");
            currency = module.commit(true);
            assertEquals(2, module.currentRow().get("Decimals"));
        }
        var def = DataRegistry.modules().get("PriceListType");
        try (var module = def.create(context)) {
            module.insert();
            module.currentRow().set("Code", "TEST");
            module.currentRow().set("Name", "Test prices");
            module.currentRow().set("CurrencyId", currency);
            var id = module.commit(true);
            assertTrue(module.edit(id));
            assertTrue(Sys.toBoolean(module.currentRow().get("IsTaxIncluded")));
            assertFalse(Sys.toBoolean(module.currentRow().get("IsDefault")));
            var select = def.selectList().getFirst();
            var selected = new SqlFilterDefs();
            selected.add(module.getListFilterDefinitions(select).get("Currency__Code").setValue("TST"));
            assertEquals(1, module.listSelect(select, selected));
            assertEquals("Test currency", module.listTable().rows().getFirst().get("Currency__Name"));
        }
    }
    /** Saves a child cost center and a numbered project with two distinct person joins. */
    @Test
    void project() throws SQLException {
        var store = store();
        String manager = store.stringResult("select ManagerPersonId from CostCenter where Code='SALES'");
        var date = LocalDate.of(2026, 11, 5);
        Object center;
        String managerName;
        try (var module = DataRegistry.modules().get("CostCenter").create(context)) {
            module.insert();
            var row = module.currentRow();
            row.set("Code", "TEST-CC");
            row.set("Name", "Project office");
            row.set("ParentCostCenterId", store.stringResult("select Id from CostCenter where Code='ADM'"));
            row.set("ManagerPersonId", manager);
            row.set("StartDate", date);
            center = module.commit(true);
            assertTrue(module.edit(center));
            assertEquals(date, module.currentRow().get("StartDate"));
            managerName = (String) module.currentRow().get("ManagerPerson__Name");
            assertNotNull(managerName);
        }
        var def = DataRegistry.modules().get("Project");
        assertEquals("Customer", def.table().getField("CustomerId").locator());
        assertEquals("Manager", def.table().getField("ManagerPersonId").locator());
        try (var module = def.create(context)) {
            module.insert();
            var row = module.currentRow();
            assertEquals(ProjectStatus.None.value(), row.get("ProjectStatusId"));
            row.set("Name", "New installation");
            row.set("ProjectStatusId", ProjectStatus.Suspended.value());
            row.set("CustomerId", store.stringResult("select Id from Person where Code='CUST-ACME'"));
            row.set("ManagerPersonId", manager);
            row.set("CostCenterId", center);
            row.set("StartDate", date);
            var id = module.commit(true);
            assertTrue(module.edit(id));
            assertTrue(module.currentRow().get("Code").toString().matches("[0-9]{4}-0004"));
            assertEquals("CUST-ACME", module.currentRow().get("Customer__Code"));
            assertEquals(manager, module.currentRow().get("ManagerPersonId"));
            assertEquals(managerName, module.currentRow().get("ManagerPerson__Name"));
            var select = def.selectList().getFirst();
            var selected = new SqlFilterDefs();
            selected.add(module.getListFilterDefinitions(select).get("ProjectStatus").setValue("Suspended"));
            assertEquals(1, module.listSelect(select, selected));
            assertEquals("TEST-CC", module.listTable().rows().getFirst().get("CostCenter__Code"));
        }
    }
}
