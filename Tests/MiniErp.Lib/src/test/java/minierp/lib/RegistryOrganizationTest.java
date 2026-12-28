/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package minierp.lib;

import java.sql.SQLException;
import java.util.List;

import org.junit.jupiter.api.Test;
import tripous.Sys;
import tripous.data.*;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises people, companies and warehouses against the installed sample data. */
class RegistryOrganizationTest extends RegistryVersion1Fixture {
    //  ● List queries
    /** Checks the projection and filters on a joined field. */
    private void checkList(String name, int rows, int columns, int filters, String field) throws SQLException {
        var def = DataRegistry.modules().get(name);
        def.checkDescriptor();
        try (var module = def.create(context)) {
            var select = def.selectList().getFirst();
            assertEquals(rows, module.listSelect(select), name);
            assertEquals(columns, select.columnTypes().size());
            for (String column : select.columnTypes().keySet()) {
                assertNotNull(module.listTable().findColumn(column), column);
            }
            var definitions = module.getListFilterDefinitions(select);
            assertEquals(filters, definitions.size());
            for (var filter : definitions) {
                assertNotNull(module.listTable().findColumn(filter.fieldName()), filter.fieldName());
            }
            var value = module.listTable().rows().getFirst().get(field);
            assertFalse(value.toString().isBlank());
            var selected = new SqlFilterDefs();
            selected.add(definitions.get(field).setValue(value));
            assertTrue(module.listSelect(select, selected) > 0);
            for (var row : module.listTable().rows()) {
                assertEquals(value, row.get(field));
            }
        }
    }
    /** Runs all three list queries with joined filters. */
    @Test
    void lists() throws SQLException {
        checkList("Person", 11, 31, 25, "Language__Code");
        checkList("Company", 1, 21, 17, "Country__Code");
        checkList("Warehouse", 4, 29, 23, "ResponsiblePerson__Code");
    }

    //  ● Persistence
    /** Saves a manually coded person with all four details. */
    @Test
    void person() throws SQLException {
        var def = DataRegistry.modules().get("Person");
        assertEquals(List.of("Tax", "Preferences", "Address", "Appearance", "Notes"), def.table().fieldGroups());
        assertEquals(DbConfig.sysLangTableName(), def.table().getField("LanguageId").lookupSource());
        var store = store();
        try (var module = def.create(context)) {
            module.insert();
            module.currentRow().set("Code", "TEST-PERSON");
            module.currentRow().set("Name", "Sample customer");
            module.getTable("PersonRole").addEmptyRow().set("RoleTypeId",
                    store.stringResult("select Id from PersonRoleType where Code='CUS'"));
            var address = module.getTable("PersonAddress").addEmptyRow();
            address.set("AddressTypeId", AddressType.Billing.value());
            address.set("City", "Athens");
            var contact = module.getTable("PersonContact").addEmptyRow();
            contact.set("Name", "Test contact");
            contact.set("ContactTypeId", store.stringResult("select Id from ContactType"));
            var account = module.getTable("PersonBankAccount").addEmptyRow();
            account.set("Name", "Main");
            account.set("BankId", store.stringResult("select Id from Bank"));
            var id = module.commit(true);
            assertTrue(module.edit(id));
            assertEquals("TEST-PERSON", module.currentRow().get("Code"));
            assertTrue(Sys.toBoolean(module.currentRow().get("IsCompany")));
            for (String name : List.of("PersonRole", "PersonAddress", "PersonContact", "PersonBankAccount")) {
                var tblDetail = module.getTable(name);
                assertEquals(1, tblDetail.rowCount(), name);
                assertEquals(id, tblDetail.rows().getFirst().get("PersonId"), name);
            }
        }
    }
    /** Saves a company with a branch and a bank account under its generated code. */
    @Test
    void company() throws SQLException {
        var store = store();
        try (var module = DataRegistry.modules().get("Company").create(context)) {
            module.insert();
            module.currentRow().set("Name", "Test company");
            module.currentRow().set("TaxNumber", "TEST-002");
            var branch = module.getTable("CompanyBranch").addEmptyRow();
            branch.set("Code", "TEST-BRANCH");
            branch.set("Name", "Office");
            branch.set("CountryId", store.stringResult("select Id from Country"));
            var account = module.getTable("CompanyBankAccount").addEmptyRow();
            account.set("Code", "TEST-ACCOUNT");
            account.set("Name", "Expenses");
            account.set("BankName", "Test bank");
            account.set("Iban", "TEST-IBAN");
            account.set("CurrencyId", store.stringResult("select Id from Currency"));
            var id = module.commit(true);
            assertTrue(module.edit(id));
            assertEquals("000002", module.currentRow().get("Code"));
            var savedBranch = module.getTable("CompanyBranch").rows().getFirst();
            assertEquals(id, savedBranch.get("CompanyId"));
            assertFalse(Sys.toBoolean(savedBranch.get("IsPrimary")));
            var savedAccount = module.getTable("CompanyBankAccount").rows().getFirst();
            assertEquals(id, savedAccount.get("CompanyId"));
            assertTrue(Sys.toBoolean(savedAccount.get("IsActive")));
        }
    }
    /** Checks the default company, employee join, generated code and storage location. */
    @Test
    void warehouse() throws SQLException {
        var def = DataRegistry.modules().get("Warehouse");
        assertEquals("Employee", def.table().getField("ResponsiblePersonId").locator());
        assertEquals(List.of("Address", "Settings", "Appearance", "Notes"), def.table().fieldGroups());
        try (var module = def.create(context)) {
            module.insert();
            var row = module.currentRow();
            assertEquals(SystemSchema.DEFAULT_COMPANY_ID, row.get("CompanyId"));
            assertEquals(WarehouseType.None.value(), row.get("WarehouseTypeId"));
            row.set("Name", "Test warehouse");
            row.set("ResponsiblePersonId", store().stringResult("select ResponsiblePersonId from Warehouse where Code='WH-000001'"));
            var location = module.getTable("WarehouseLocation").addEmptyRow();
            location.set("Name", "First rack");
            location.set("Rack", "R1");
            var id = module.commit(true);
            assertTrue(module.edit(id));
            assertEquals("WH-000005", module.currentRow().get("Code"));
            assertNotNull(module.currentRow().get("ResponsiblePerson__Name"));
            assertTrue(Sys.toBoolean(module.currentRow().get("AffectsAvailability")));
            assertFalse(Sys.toBoolean(module.currentRow().get("AllowNegativeStock")));
            var saved = module.getTable("WarehouseLocation").rows().getFirst();
            assertEquals(id, saved.get("WarehouseId"));
            assertEquals("R1", saved.get("Rack"));
        }
    }
}
