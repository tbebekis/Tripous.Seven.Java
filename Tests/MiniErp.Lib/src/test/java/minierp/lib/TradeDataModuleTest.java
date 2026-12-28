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
import java.util.List;

import minierp.common.TradeStatus;
import minierp.common.TradeType;
import org.junit.jupiter.api.Test;
import tripous.Json;
import tripous.UserContext;
import tripous.data.*;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises shared commercial descriptors without registering unfinished production documents. */
class TradeDataModuleTest extends RegistryVersion2Fixture {
    /** Supplies the sales document type for the shared lifecycle tests. */
    public static final class TestSalesOrder extends TradeDataModule {
        /** Returns the sales order type. */
        @Override
        protected String draftDocumentTypeId() throws SQLException {
            return resolveDocumentTypeId("SAL-ORD");
        }
        /** Identifies sales documents. */
        @Override
        protected int tradeType() {
            return TradeType.Sales.value();
        }
        /** Returns the required partner role. */
        @Override
        protected String partnerRole() {
            return "CUS";
        }
        /** Returns the partner label for validation. */
        @Override
        protected String partnerTitle() {
            return "customer";
        }
    }

    /** Supplies the purchase document type for the shared lifecycle tests. */
    public static final class TestPurchaseInvoice extends TradeDataModule {
        /** Returns the purchase invoice type. */
        @Override
        protected String draftDocumentTypeId() throws SQLException {
            return resolveDocumentTypeId("PUR-INV");
        }
        /** Identifies purchase documents. */
        @Override
        protected int tradeType() {
            return TradeType.Purchases.value();
        }
        /** Returns the required partner role. */
        @Override
        protected String partnerRole() {
            return "SUP";
        }
        /** Returns the partner label for validation. */
        @Override
        protected String partnerTitle() {
            return "supplier";
        }
    }

    //  ● Fixture
    /** Registers one document from each family before resolving the item trees. */
    @Override
    void registerDescriptors() {
        super.registerDescriptors();
        RegistryTrade.registerTradeDocument("SalesOrder", "Sales Orders", TestSalesOrder.class, "SAL-ORD", false);
        RegistryTrade.registerTradeDocument("PurchaseInvoice", "Purchase Invoices", TestPurchaseInvoice.class, "PUR-INV", true);
    }
    /** Opens the requested document in the sample company. */
    private TradeDataModule open(String name) throws SQLException {
        var user = new UserContext(context.currentUser(), store().stringResult("select CompanyId from Warehouse where Code='WH-000001'"));
        return assertInstanceOf(TradeDataModule.class, DataRegistry.modules().get(name).create(user));
    }
    /** Compares a value without requiring the same decimal scale. */
    private void amount(DataRow row, String name, String expected) {
        assertEquals(0, new BigDecimal(expected).compareTo((BigDecimal) row.get(name)), name);
    }

    //  ● Descriptors and defaults
    /** Verifies list isolation and the two levels of tax details. */
    @Test
    void descriptors() throws SQLException {
        for (String name : List.of("SalesOrder", "PurchaseInvoice")) {
            boolean order = name.equals("SalesOrder");
            var def = DataRegistry.modules().get(name);
            var tbl = def.table();
            assertEquals(order ? "Customer" : "Supplier", tbl.getField("PersonId").locator());
            assertEquals("DRAFT-" + name, def.codeProvider());
            var tblLines = tbl.details().get("TradeLine");
            assertTrue(tblLines.getField("ExecutedQuantity").flags().contains(order ? FieldFlags.ReadOnlyUI : FieldFlags.Hidden));
            assertFalse(tbl.details().get("TradeTax").isUiVisible());
            assertFalse(tblLines.details().get("TradeLineTax").isUiVisible());
            try (var module = open(name)) {
                var select = def.selectList().getFirst();
                String code = order ? "SAL-ORD" : "PUR-INV";
                var type = store().stringResult("select Id from DocumentType where Code='" + code + "'");
                int expected = store().integerResult("select count(*) from Trade where DocumentTypeId='" + type + "'", -1);
                assertEquals(expected, module.listSelect(select));
                assertEquals(97, select.columnTypes().size());
                assertEquals(7, module.getListFilterDefinitions(select).size());
                for (var row : module.listTable().rows()) {
                    assertEquals(type, row.get("DocumentTypeId"));
                }
                assertSame(module.itemTable(), module.getTable("TradeTax").master());
                assertSame(module.getTable("TradeLine"), module.getTable("TradeLineTax").master());
            }
        }
    }
    /** Applies per-family settings and requires both partner and currency before line entry. */
    @Test
    void defaults() throws SQLException {
        Config.setValue("Sales.DefaultQuantity", "2.75", ConfigScope.System, context, store());
        Config.setValue("Purchases.DefaultQuantity", "1,200.5", ConfigScope.System, context, store());
        for (String name : List.of("SalesOrder", "PurchaseInvoice")) {
            boolean sales = name.equals("SalesOrder");
            try (var module = open(name)) {
                module.insert();
                var row = module.currentRow();
                assertEquals(TradeStatus.Draft, module.status());
                assertEquals((sales ? TradeType.Sales : TradeType.Purchases).value(), row.get("TradeTypeId"));
                assertEquals(LocalDate.now(), row.get("TradeDate"));
                assertNotNull(row.get("BranchId"));
                assertEquals(store().stringResult("select Id from Currency where Code='EUR'"), row.get("CurrencyId"));
                assertEquals(store().stringResult("select Id from PriceListType where Code='WHOLESALE'"), row.get("PriceListTypeId"));
                var tblLines = module.getTable("TradeLine");
                assertFalse(module.canAddDetailLine(tblLines));
                row.set("PersonId", store().stringResult("select PersonId from Trade"));
                assertTrue(module.canAddDetailLine(tblLines));
                var line = tblLines.addNewRow();
                assertEquals(row.get("Id"), line.get("TradeId"));
                amount(line, "Quantity", sales ? "2.75" : "1200.5");
                row.set("CurrencyId", null);
                assertFalse(module.canAddDetailLine(tblLines));
            }
        }
    }
    /** Checks the family, currency and zero-price rules independently of the later calculations. */
    @Test
    void validation() throws SQLException {
        try (var module = open("SalesOrder")) {
            module.insert();
            var row = module.currentRow();
            row.set("PersonId", store().stringResult("select PersonId from Trade"));
            row.set("TradeTypeId", TradeType.Purchases.value());
            assertThrows(IllegalStateException.class, () -> module.checkCanCommit(true));
            row.set("TradeTypeId", TradeType.Sales.value());
            var currency = row.get("CurrencyId");
            row.set("CurrencyId", "unknown");
            assertThrows(IllegalStateException.class, () -> module.checkCanCommit(true));
            row.set("CurrencyId", currency);
            var line = module.getTable("TradeLine").addNewRow();
            line.set("ProductId", store().stringResult("select Id from Product where Code='000001'"));
            line.set("UnitPrice", BigDecimal.ZERO);
            Config.setValue(AppSettings.AllowZeroPurchaseUnitPrice, "true", ConfigScope.System, context, store());
            assertThrows(IllegalStateException.class, () -> module.checkCanCommit(true));
            Config.setValue(AppSettings.AllowZeroSalesUnitPrice, "true", ConfigScope.System, context, store());
            module.checkCanCommit(true);
        }
    }
    /** Reopens the sample draft, preserving stored quantities and assigning consecutive line positions. */
    @Test
    void existingDraft() throws SQLException {
        try (var module = open("SalesOrder"); var purchase = open("PurchaseInvoice")) {
            var id = store().stringResult("""
                    select T.Id from Trade T join DocumentType D on D.Id=T.DocumentTypeId
                    where D.Code='SAL-ORD' and T.TradeStatusId=1
                    """);
            assertNotNull(id);
            assertFalse(purchase.edit(id));
            Config.setValue("Sales.DefaultQuantity", "77", ConfigScope.System, context, store());
            assertTrue(module.edit(id));
            var tblLines = module.getTable("TradeLine");
            var line = tblLines.rows().getFirst();
            var original = line.get("Quantity");
            assertNotEquals(0, ((BigDecimal) original).compareTo(new BigDecimal("77")));
            line.set("DisplayOrder", 90);
            module.currentRow().set("ExternalRef", "Updated draft");
            module.commit(true);
            assertFalse(module.hasChanges());
            assertEquals(original, tblLines.rows().getFirst().get("Quantity"));
            assertEquals(1, tblLines.rows().getFirst().get("DisplayOrder"));
            assertThrows(UnsupportedOperationException.class, module::post);
        }
    }
    /** Verifies draft numbering, cancellation of local edits and deletion before posting. */
    @Test
    void newDraft() throws SQLException {
        try (var module = open("PurchaseInvoice")) {
            module.insert();
            module.currentRow().set("PersonId", store().stringResult("select SupplierId from ProductSupplier"));
            module.currentRow().set("ExternalRef", "Saved");
            var id = module.commit(true);
            assertTrue(module.currentRow().get("Code").toString().startsWith("DRAFT-PINV-"));
            assertEquals(TradeStatus.Draft, module.status());
            module.currentRow().set("ExternalRef", "Discard");
            module.cancel();
            assertTrue(module.edit(id));
            assertEquals("Saved", module.currentRow().get("ExternalRef"));
            module.delete(id);
            assertFalse(module.edit(id));
        }
    }

    //  ● Trading partners
    /** Selects a customer with distinct billing and shipping addresses. */
    private String customer() throws SQLException {
        return store().stringResult("select Id from Person where Code='CUST-ACME'");
    }
    /** Verifies classification, separate addresses and jurisdiction invalidation. */
    @Test
    void partnerChanges() throws SQLException {
        try (var module = open("SalesOrder")) {
            module.insert();
            var row = module.currentRow();
            var jurisdiction = store().stringResult("select Id from TaxJurisdiction where Code='GR'");
            row.set("OriginTaxJurisdictionId", jurisdiction);
            row.set("DestinationTaxJurisdictionId", jurisdiction);
            row.set("PersonId", customer());
            assertEquals(store().stringResult("select TaxBusinessGroupId from Person where Code='CUST-ACME'"),
                    row.get("TaxBusinessGroupId"));
            assertEquals("10 Ermou Street", row.get("BillingAddressLine1"));
            assertEquals("20 Iera Odos", row.get("ShippingAddressLine1"));
            assertTrue(row.isNull("DestinationTaxJurisdictionId"));
            assertEquals(jurisdiction, row.get("OriginTaxJurisdictionId"));
            row.set("DestinationTaxJurisdictionId", jurisdiction);
            row.set("BranchId", null);
            assertTrue(row.isNull("OriginTaxJurisdictionId"));
            assertEquals(jurisdiction, row.get("DestinationTaxJurisdictionId"));
            row.set("ShippingRegion", "Attica");
            assertTrue(row.isNull("DestinationTaxJurisdictionId"));
            row.set("PersonId", store().stringResult("select Id from Person where Code='CUST-NORTH'"));
            assertEquals("Marousi", row.get("ShippingCity"));
            assertTrue(row.isNull("ShippingRegion"));
            row.set("PersonId", null);
            for (String name : List.of("TaxBusinessGroupId", "BillingName", "BillingCity", "ShippingName", "ShippingCountryId")) {
                assertTrue(row.isNull(name), name);
            }
        }
    }
    /** Prefers a main address over an unrelated default, then falls back to the default or clears both. */
    @Test
    void addressFallback() throws SQLException {
        var params = new SqlParams().add("Id", customer()).add("City", "A".repeat(90)).add("Postal", "1".repeat(30));
        store().execSql("""
                update PersonAddress set AddressTypeId=1, IsDefault=0, City=:City, PostalCode=:Postal
                where PersonId=:Id and AddressTypeId=2
                """, params);
        var key = new SqlParams().add("Id", customer());
        store().execSql("update PersonAddress set AddressTypeId=4, IsDefault=2 where PersonId=:Id and AddressTypeId=3", key);
        try (var module = open("SalesOrder")) {
            module.insert();
            var row = module.currentRow();
            row.set("PersonId", customer());
            assertEquals("A".repeat(64), row.get("BillingCity"));
            assertEquals("1".repeat(20), row.get("ShippingPostalCode"));
            assertEquals("10 Ermou Street", row.get("ShippingAddressLine1"));
            store().execSql("update PersonAddress set AddressTypeId=4 where PersonId=:Id", key);
            row.set("PersonId", null);
            row.set("PersonId", customer());
            assertEquals("20 Iera Odos", row.get("BillingAddressLine1"));
            store().execSql("delete from PersonAddress where PersonId=:Id", key);
            row.set("PersonId", store().stringResult("select Id from Person where Code='CUST-NORTH'"));
            row.set("PersonId", customer());
            assertTrue(row.isNull("BillingName"));
            assertTrue(row.isNull("ShippingName"));
        }
    }
    /** Collects all missing fields on orders and allows billing alone on invoices. */
    @Test
    void requiredAddresses() throws SQLException {
        try (var order = open("SalesOrder"); var invoice = open("PurchaseInvoice")) {
            order.insert();
            var row = order.currentRow();
            row.set("PersonId", customer());
            row.set("BillingCity", "\u00a0");
            row.set("ShippingCountryId", null);
            var error = assertThrows(IllegalStateException.class, () -> order.checkCanCommit(true));
            assertEquals("Billing city is required." + System.lineSeparator() + "Shipping country is required.", error.getMessage());
            invoice.insert();
            invoice.currentRow().set("PersonId", store().stringResult("select SupplierId from ProductSupplier"));
            invoice.currentRow().set("ShippingName", null);
            invoice.checkCanCommit(true);
            invoice.currentRow().set("TaxBusinessGroupId", null);
            var tax = assertThrows(IllegalStateException.class, () -> invoice.checkCanCommit(true));
            assertEquals("Tax business group is required.", tax.getMessage());
        }
    }
    /** Rechecks active status and role at save even if the partner was valid when selected. */
    @Test
    void partnerRoles() throws SQLException {
        try (var order = open("SalesOrder"); var invoice = open("PurchaseInvoice")) {
            order.insert();
            invoice.insert();
            invoice.currentRow().set("PersonId", customer());
            order.currentRow().set("PersonId", store().stringResult("select SupplierId from ProductSupplier"));
            assertEquals("Select an active supplier.", assertThrows(IllegalStateException.class, () -> invoice.commit(true)).getMessage());
            assertEquals("Select an active customer.", assertThrows(IllegalStateException.class, () -> order.commit(true)).getMessage());
            order.currentRow().set("PersonId", customer());
            store().execSql("update Person set IsActive=0 where Code='CUST-ACME'");
            assertEquals("Select an active customer.", assertThrows(IllegalStateException.class, () -> order.commit(true)).getMessage());
        }
    }
    /** A remote partner edit refreshes addresses, while saving retains a manually edited snapshot. */
    @Test
    void remotePartner() throws SQLException {
        try (var client = open("SalesOrder"); var calculator = open("SalesOrder"); var server = open("SalesOrder")) {
            client.insert();
            client.currentRow().set("PersonId", customer());
            client.currentRow().set("BillingCity", "Old city");
            var packet = Json.deserialize(Json.serialize(new JsonDataModule(client)), JsonDataModule.class);
            calculator.jsonCalculate(packet, "Trade", "PersonId", null);
            assertEquals("Athens", calculator.currentRow().get("BillingCity"));
            calculator.currentRow().set("BillingCity", "Customer site");
            server.jsonCommit(Json.deserialize(Json.serialize(new JsonDataModule(calculator)), JsonDataModule.class));
            assertEquals("Customer site", server.currentRow().get("BillingCity"));
            assertEquals("20 Iera Odos", server.currentRow().get("ShippingAddressLine1"));
        }
    }
}
