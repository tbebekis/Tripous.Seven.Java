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
    /** Simulates the product selection callback of commercial families before their registration. */
    abstract static class PricedTrade extends TradeDataModule {
        /** Calls the shared resolver after the product snapshot has been refreshed. */
        @Override
        protected void columnChanged(MemTable tbl, DataTableEvent args) throws SQLException {
            super.columnChanged(tbl, args);
            if ("TradeLine".equals(tbl.name()) && !isCommitting() && args.column() != null
                    && "ProductId".equals(args.column().name())) {
                var line = args.row();
                var price = resolveCommercialPrice(line, line.get("UnitOfMeasureId"));
                if (price != null) {
                    line.set("UnitPrice", price);
                }
            }
        }
    }

    /** Supplies the sales document type for the shared lifecycle tests. */
    public static class TestSalesOrder extends PricedTrade {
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

    /** Supplies the purchase family for the shared lifecycle tests. */
    public abstract static class TestPurchase extends PricedTrade {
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

    /** Exercises the shared posting logic with the purchase invoice type. */
    public static final class TestPurchaseInvoice extends TestPurchase {
        /** Returns the purchase invoice identifier. */
        @Override
        protected String draftDocumentTypeId() throws SQLException {
            return resolveDocumentTypeId("PUR-INV");
        }
        /** Records the quantities invoiced from a delivery note. */
        @Override
        protected void onDocumentPosted(SqlTransactionContext transaction, String code, DataRow documentType) throws SQLException {
            if (!currentRow().isNull("SourceId")) {
                updateSourceQuantities(transaction, "PUR-DN", "InvoicedQuantity");
            }
            super.onDocumentPosted(transaction, code, documentType);
        }
    }

    /** Exercises the shared posting logic with the sales invoice type. */
    public static final class TestSalesInvoice extends TestSalesOrder {
        /** Returns the sales invoice identifier. */
        @Override
        protected String draftDocumentTypeId() throws SQLException {
            return resolveDocumentTypeId("SAL-INV");
        }
        /** Records the quantities invoiced from a delivery note. */
        @Override
        protected void onDocumentPosted(SqlTransactionContext transaction, String code, DataRow documentType) throws SQLException {
            if (!currentRow().isNull("SourceId")) {
                updateSourceQuantities(transaction, "SAL-DN", "InvoicedQuantity");
            }
            super.onDocumentPosted(transaction, code, documentType);
        }
    }

    /** Supplies a reversing sales document for the posting tests. */
    public static final class TestSalesCancellation extends TestSalesOrder {
        /** Returns the cancellation type. */
        @Override
        protected String draftDocumentTypeId() throws SQLException {
            return resolveDocumentTypeId("SAL-CANCEL");
        }
        /** Validates and reverses the invoice before posting the opposite entries. */
        @Override
        protected void onDocumentPosted(SqlTransactionContext transaction, String code, DataRow documentType) throws SQLException {
            cancelSourceInvoice(transaction, documentType);
            super.onDocumentPosted(transaction, code, documentType);
        }
    }

    /** Supplies a reversing purchase document for the posting tests. */
    public static final class TestPurchaseCancellation extends TestPurchase {
        /** Returns the cancellation type. */
        @Override
        protected String draftDocumentTypeId() throws SQLException {
            return resolveDocumentTypeId("PUR-CANCEL");
        }
        /** Validates and reverses the invoice before posting the opposite entries. */
        @Override
        protected void onDocumentPosted(SqlTransactionContext transaction, String code, DataRow documentType) throws SQLException {
            cancelSourceInvoice(transaction, documentType);
            super.onDocumentPosted(transaction, code, documentType);
        }
    }

    /** Exercises the sales stock hook before the production family is registered. */
    public static final class TestSalesDeliveryNote extends TestSalesOrder {
        /** Resolves the installed delivery note type. */
        @Override
        protected String draftDocumentTypeId() throws SQLException {
            return resolveDocumentTypeId("SAL-DN");
        }
        /** Enables warehouse validation for this family. */
        @Override
        boolean isStockDocument() {
            return true;
        }
        /** Posts inventory after the shared posting effects. */
        @Override
        protected void onDocumentPosted(SqlTransactionContext transaction, String code, DataRow documentType) throws SQLException {
            completeSourceOrder(transaction, "SAL-ORD");
            super.onDocumentPosted(transaction, code, documentType);
            postStockMovements(transaction, code, documentType);
        }
    }

    /** Exercises the purchase stock hook before the production family is registered. */
    public static final class TestPurchaseDeliveryNote extends TestPurchase {
        /** Resolves the installed delivery note type. */
        @Override
        protected String draftDocumentTypeId() throws SQLException {
            return resolveDocumentTypeId("PUR-DN");
        }
        /** Enables warehouse validation for this family. */
        @Override
        boolean isStockDocument() {
            return true;
        }
        /** Posts inventory after the shared posting effects. */
        @Override
        protected void onDocumentPosted(SqlTransactionContext transaction, String code, DataRow documentType) throws SQLException {
            completeSourceOrder(transaction, "PUR-ORD");
            super.onDocumentPosted(transaction, code, documentType);
            postStockMovements(transaction, code, documentType);
        }
    }

    //  ● Fixture
    /** Registers test documents from both families before resolving the item trees. */
    @Override
    void registerDescriptors() {
        super.registerDescriptors();
        RegistryTrade.registerTradeDocument("PurchaseDeliveryNote", "Purchase Delivery Notes",
                TestPurchaseDeliveryNote.class, "PUR-DN", true);
        RegistryTrade.registerTradeDocument("SalesDeliveryNote", "Sales Delivery Notes",
                TestSalesDeliveryNote.class, "SAL-DN", false);
        RegistryTrade.registerTradeDocument("PurchaseCancellation", "Purchase Cancellations",
                TestPurchaseCancellation.class, "PUR-CANCEL", true);
        RegistryTrade.registerTradeDocument("SalesCancellation", "Sales Cancellations",
                TestSalesCancellation.class, "SAL-CANCEL", false);
        RegistryTrade.registerTradeDocument("SalesOrder", "Sales Orders", TestSalesOrder.class, "SAL-ORD", false);
        RegistryTrade.registerTradeDocument("SalesInvoice", "Sales Invoices", TestSalesInvoice.class, "SAL-INV", false);
        RegistryTrade.registerTradeDocument("PurchaseInvoice", "Purchase Invoices", TestPurchaseInvoice.class, "PUR-INV", true);
    }
    /** Opens the requested document in the sample company. */
    private TradeDataModule open(String name) throws SQLException {
        var user = new UserContext(context.currentUser(), store().stringResult("select CompanyId from Warehouse where Code='WH-000001'"));
        return assertInstanceOf(TradeDataModule.class, DataRegistry.modules().get(name).create(user));
    }
    /** Compares a value without requiring the same decimal scale. */
    private void amount(DataRow row, String name, String expected) {
        assertEquals(0, new BigDecimal(expected).compareTo(new BigDecimal(row.get(name).toString())), name);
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
            assertEquals(2, module.getTable("TradeTax").rowCount());
            assertEquals(2, module.getTable("TradeLineTax").rowCount());
            amount(module.currentRow(), "TaxAmount", "65.72");
            amount(module.currentRow(), "TotalAmount", "359.72");
            assertEquals(1, tblLines.rows().getFirst().get("DisplayOrder"));
            assertFalse(module.post().isBlank());
            assertEquals(0, store().integerResult("select count(*) from FinanceMovement", -1));
            assertEquals(0, store().integerResult("select count(*) from JournalEntry", -1));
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

    //  ● Commercial units and pricing
    /** Makes the sample box the default for both families and gives it a tax-inclusive price. */
    private String prepareBox() throws SQLException {
        var box = store().selectResults("""
                select U.UnitId, P.Id from Product P join ProductUnitOfMeasure U on U.ProductId=P.Id
                where P.Code='000001' and U.Ratio=12
                """);
        var params = new SqlParams().add("Unit", box.get("UnitId")).add("Product", box.get("Id"));
        store().execSql("""
                update Product set SalesUnitOfMeasureId=:Unit, PurchaseUnitOfMeasureId=:Unit where Id=:Product
                """, params);
        store().execSql("update ProductSupplier set LastCost=2 where ProductId=:Id", new SqlParams().add("Id", box.get("Id")));
        store().execSql("""
                insert into PriceList (Id, ProductId, PriceListTypeId, UnitOfMeasureId, MinQuantity, UnitPrice, IsActive)
                select 'case-price', :Product, Id, :Unit, 1, 124, 1 from PriceListType where Code='RETAIL'
                """, params);
        return (String) box.get("UnitId");
    }
    /** Starts with a saved two-piece line at a manually entered price. */
    private Object savedLine(TradeDataModule module) throws SQLException {
        module.insert();
        var row = module.currentRow();
        boolean sales = module.tradeType() == TradeType.Sales.value();
        row.set("PersonId", sales ? customer() : store().stringResult("select Id from Person where Code='SUP-HELIOS'"));
        if (sales) {
            row.set("PriceListTypeId", store().stringResult("select Id from PriceListType where Code='RETAIL'"));
        }
        var tblLines = module.getTable("TradeLine");
        var line = tblLines.newRow();
        line.set("ProductId", store().stringResult("select Id from Product where Code='000003'"));
        line.set("Quantity", BigDecimal.TWO);
        tblLines.addRow(line);
        assertEquals("Piece", line.get("UnitOfMeasureName"));
        line.set("UnitPrice", new BigDecimal("777"));
        return module.commit(true);
    }
    /** Changes a saved packet directly without firing any local edit callbacks. */
    private JsonDataModule changeProduct(TradeDataModule module, String product) {
        var packet = module.jsonInitialize();
        var line = packet.tables().stream().filter(tbl -> tbl.name().equals("TradeLine")).findFirst().orElseThrow().rows().getFirst();
        line.data()[module.getTable("TradeLine").indexOfColumn("ProductId")] = product;
        line.setState(DataRowState.Modified.value());
        return Json.deserialize(Json.serialize(packet), JsonDataModule.class);
    }
    /** Checks the unit, quantity and price both during editing and after the database round trip. */
    private void checkProduct(TradeDataModule module, boolean machine, boolean sales) {
        var line = module.getTable("TradeLine").rows().getFirst();
        assertEquals(machine ? "Coffee Machine" : "Espresso Beans", line.get("ProductName"));
        assertEquals(machine ? "Box" : "Kilogram", line.get("UnitOfMeasureName"));
        amount(line, "UnitRatio", machine ? "12" : "1");
        amount(line, "PrimaryUnitQuantity", machine ? "24" : "2");
        amount(line, "UnitPrice", machine ? (sales ? "100" : "24") : (sales ? "16.3717" : "11.2"));
    }
    /** CS-0147 covers local edits, calculated packets and direct JSON commits for both families. */
    @Test
    void productChanges() throws SQLException {
        prepareBox();
        String machine = store().stringResult("select Id from Product where Code='000001'");
        String beans = store().stringResult("select Id from Product where Code='000002'");
        for (String name : List.of("SalesOrder", "PurchaseInvoice")) {
            boolean sales = name.equals("SalesOrder");
            for (String path : List.of("local", "calculate", "commit")) {
                try (var module = open(name)) {
                    var id = savedLine(module);
                    for (String product : List.of(machine, beans)) {
                        var line = module.getTable("TradeLine").rows().getFirst();
                        if (path.equals("local")) {
                            line.set("ProductId", product);
                            checkProduct(module, product.equals(machine), sales);
                            module.commit(true);
                        } else {
                            var packet = changeProduct(module, product);
                            try (var server = open(name); var preview = open(name)) {
                                if (path.equals("calculate")) {
                                    packet = preview.jsonCalculate(packet, "TradeLine", "ProductId", line.get("Id").toString());
                                    checkProduct(preview, product.equals(machine), sales);
                                }
                                server.jsonCommit(Json.deserialize(Json.serialize(packet), JsonDataModule.class));
                            }
                            assertTrue(module.edit(id));
                        }
                        checkProduct(module, product.equals(machine), sales);
                    }
                }
            }
        }
    }
    /** Direct commits preserve a changed price and unit, even when the new product has another default. */
    @Test
    void explicitPacketValues() throws SQLException {
        var box = prepareBox();
        try (var client = open("PurchaseInvoice"); var server = open("PurchaseInvoice")) {
            savedLine(client);
            var tblLines = client.getTable("TradeLine");
            var line = tblLines.rows().getFirst();
            line.set("ProductId", store().stringResult("select Id from Product where Code='000002'"));
            client.commit(true);
            var packet = changeProduct(client, store().stringResult("select Id from Product where Code='000001'"));
            var data = packet.tables().stream().filter(tbl -> tbl.name().equals("TradeLine")).findFirst().orElseThrow()
                    .rows().getFirst().data();
            var piece = store().stringResult("select PrimaryUnitOfMeasureId from Product where Code='000001'");
            data[tblLines.indexOfColumn("UnitOfMeasureId")] = piece;
            data[tblLines.indexOfColumn("UnitPrice")] = new BigDecimal("98.75");
            server.jsonCommit(packet);
            var saved = server.getTable("TradeLine").rows().getFirst();
            assertEquals(piece, saved.get("UnitOfMeasureId"));
            assertEquals("Piece", saved.get("UnitOfMeasureName"));
            amount(saved, "UnitPrice", "98.75");
            amount(saved, "UnitRatio", "1");
            saved.set("UnitOfMeasureId", box);
            assertEquals("Box", saved.get("UnitOfMeasureName"));
            amount(saved, "UnitRatio", "12");
            amount(saved, "PrimaryUnitQuantity", "24");
        }
    }
    /** Missing prices clear the previous product's price. An inactive default falls back to the primary unit. */
    @Test
    void missingPrice() throws SQLException {
        prepareBox();
        try (var module = open("SalesOrder")) {
            savedLine(module);
            store().execSql("update ProductUnitOfMeasure set IsActive=0 where Ratio=12");
            store().execSql("update PriceList set IsActive=0");
            var line = module.getTable("TradeLine").rows().getFirst();
            line.set("ProductId", store().stringResult("select Id from Product where Code='000001'"));
            assertEquals("Piece", line.get("UnitOfMeasureName"));
            amount(line, "UnitPrice", "0");
            assertThrows(IllegalStateException.class, () -> module.commit(true));
            line.set("ProductId", null);
            for (String field : List.of("ProductCode", "ProductName", "TaxProductGroupId", "UnitOfMeasureId", "UnitOfMeasureName")) {
                assertTrue(line.isNull(field), field);
            }
            amount(line, "PrimaryUnitQuantity", "0");
        }
    }
    /** Validates the conversion and line inputs, retaining customized names on save. */
    @Test
    void unitValidation() throws SQLException {
        var box = prepareBox();
        try (var module = open("PurchaseInvoice")) {
            savedLine(module);
            var line = module.getTable("TradeLine").rows().getFirst();
            line.set("ProductId", store().stringResult("select Id from Product where Code='000002'"));
            var unit = line.get("UnitOfMeasureId");
            line.set("UnitOfMeasureId", box);
            assertThrows(IllegalStateException.class, () -> module.commit(true));
            line.set("UnitOfMeasureId", unit);
            line.set("Quantity", BigDecimal.ZERO);
            assertThrows(IllegalStateException.class, () -> module.commit(true));
            line.set("Quantity", new BigDecimal("1.23445"));
            line.set("UnitPrice", BigDecimal.ONE.negate());
            assertThrows(IllegalStateException.class, () -> module.commit(true));
            line.set("UnitPrice", BigDecimal.TEN);
            line.set("ProductName", "Custom label");
            module.commit(true);
            line = module.getTable("TradeLine").rows().getFirst();
            amount(line, "PrimaryUnitQuantity", "1.2345");
            assertEquals("Custom label", line.get("ProductName"));
            assertEquals("000002", line.get("ProductCode"));
        }
    }
    /** Transformed lines can restore a missing source snapshot even after the conversion changes. */
    @Test
    void sourceSnapshot() throws SQLException {
        var box = prepareBox();
        try (var source = open("SalesOrder"); var target = open("SalesOrder")) {
            savedLine(source);
            var product = store().stringResult("select Id from Product where Code='000001'");
            source.getTable("TradeLine").rows().getFirst().set("ProductId", product);
            source.commit(true);
            var sourceLine = source.getTable("TradeLine").rows().getFirst();
            savedLine(target);
            var line = target.getTable("TradeLine").rows().getFirst();
            line.set("SourceTradeLineId", sourceLine.get("Id"));
            line.set("ProductId", product);
            line.set("UnitOfMeasureId", null);
            line.set("UnitPrice", new BigDecimal("123"));
            assertNull(target.resolveCommercialPrice(line, box));
            store().execSql("update ProductUnitOfMeasure set Ratio=6 where Ratio=12");
            target.commit(true);
            line = target.getTable("TradeLine").rows().getFirst();
            assertEquals(box, line.get("UnitOfMeasureId"));
            assertEquals("Box", line.get("UnitOfMeasureName"));
            amount(line, "UnitRatio", "12");
            amount(line, "PrimaryUnitQuantity", "24");
            amount(line, "UnitPrice", "123");
            target.commit(true);
            amount(target.getTable("TradeLine").rows().getFirst(), "UnitRatio", "12");
        }
    }

    //  ● Commercial amounts
    /** Attaches a prefilled line before product selection. */
    private DataRow addLine(TradeDataModule module, String quantity, String price) {
        var tblLines = module.getTable("TradeLine");
        var line = tblLines.newRow();
        line.set("Quantity", new BigDecimal(quantity));
        line.set("UnitPrice", new BigDecimal(price));
        tblLines.addRow(line);
        return line;
    }
    /** Applies line discounts before the header discount and adds charges separately. */
    @Test
    void commercialAmounts() throws SQLException {
        try (var module = open("SalesOrder")) {
            module.insert();
            var header = module.currentRow();
            var first = addLine(module, "3", "20");
            first.set("DiscountPercent", BigDecimal.TEN);
            amount(first, "GrossAmount", "60");
            amount(first, "DiscountAmount", "6");
            amount(first, "NetAmount", "54");
            amount(first, "NetUnitPrice", "18");
            var second = addLine(module, "2", "25");
            second.set("DiscountAmount", new BigDecimal("4"));
            amount(second, "DiscountPercent", "8");
            header.set("ChargesAmount", new BigDecimal("2.50"));
            header.set("DiscountAmount", BigDecimal.TEN);
            amount(header, "LinesAmount", "100");
            amount(header, "DiscountPercent", "10");
            amount(header, "NetAmount", "92.5");
            amount(first, "DocumentDiscountAmount", "5.4");
            amount(second, "DocumentDiscountAmount", "4.6");
            amount(first, "NetAmount", "54");
            second.set("Quantity", BigDecimal.ONE);
            amount(second, "DiscountAmount", "2");
            amount(header, "DiscountAmount", "7.7");
            amount(header, "NetAmount", "71.8");
        }
    }
    /** Covers midpoint rounding, zero quantities and the bounds of both discount inputs. */
    @Test
    void discountLimits() throws SQLException {
        try (var module = open("PurchaseInvoice")) {
            module.insert();
            var header = module.currentRow();
            var line = addLine(module, "0.5", "2.0001");
            amount(line, "GrossAmount", "1.0001");
            line.set("DiscountPercent", new BigDecimal("50"));
            amount(line, "DiscountAmount", "0.5001");
            amount(line, "NetUnitPrice", "1");
            line.set("DiscountPercent", new BigDecimal("110"));
            amount(line, "DiscountPercent", "100");
            amount(line, "NetAmount", "0");
            line.set("DiscountAmount", BigDecimal.ONE.negate());
            amount(line, "DiscountPercent", "0");
            header.set("DiscountAmount", BigDecimal.TEN);
            amount(header, "DiscountAmount", "1.0001");
            amount(header, "NetAmount", "0");
            header.set("DiscountPercent", BigDecimal.ONE.negate());
            amount(header, "DiscountPercent", "0");
            amount(line, "DocumentDiscountAmount", "0");
            line.set("Quantity", BigDecimal.ZERO);
            line.set("DiscountAmount", BigDecimal.ONE);
            amount(line, "NetUnitPrice", "0");
            amount(line, "DiscountPercent", "0");
            amount(line, "DiscountAmount", "0");
        }
    }
    /** Assigns residual fractions to the last positive line and redistributes on removal. */
    @Test
    void allocationRemainder() throws SQLException {
        try (var module = open("SalesOrder")) {
            module.insert();
            var header = module.currentRow();
            var first = addLine(module, "1", "1");
            var second = addLine(module, "1", "1");
            var last = addLine(module, "1", "1");
            var credit = addLine(module, "-0.5", "1.0001");
            amount(credit, "GrossAmount", "-0.5001");
            header.set("DiscountAmount", BigDecimal.ONE);
            amount(first, "DocumentDiscountAmount", "0.3333");
            amount(second, "DocumentDiscountAmount", "0.3333");
            amount(last, "DocumentDiscountAmount", "0.3334");
            amount(credit, "DocumentDiscountAmount", "0");
            var tblLines = module.getTable("TradeLine");
            header.set("DiscountPercent", BigDecimal.TEN);
            assertTrue(tblLines.deleteRow(last));
            amount(header, "LinesAmount", "1.4999");
            amount(first, "DocumentDiscountAmount", "0.075");
            amount(second, "DocumentDiscountAmount", "0.075");
            tblLines.clearRows();
            amount(header, "LinesAmount", "0");
            amount(header, "DiscountAmount", "0");
            amount(header, "NetAmount", "0");
        }
    }
    /** A rounded percentage must not replace the exact discount during JSON calculation and save. */
    @Test
    void exactDiscounts() throws SQLException {
        try (var module = open("SalesOrder"); var preview = open("SalesOrder"); var server = open("SalesOrder")) {
            var id = savedLine(module);
            var tblLines = module.getTable("TradeLine");
            var line = tblLines.rows().getFirst();
            var packet = module.jsonInitialize();
            var incoming = packet.tables().stream().filter(tbl -> tbl.name().equals("TradeLine")).findFirst().orElseThrow()
                    .rows().getFirst();
            incoming.data()[tblLines.indexOfColumn("DiscountAmount")] = BigDecimal.ONE;
            incoming.setState(DataRowState.Modified.value());
            preview.jsonCalculate(Json.deserialize(Json.serialize(packet), JsonDataModule.class),
                    "TradeLine", "DiscountAmount", line.get("Id").toString());
            amount(preview.getTable("TradeLine").rows().getFirst(), "DiscountPercent", "0.0644");
            preview.currentRow().set("DiscountAmount", BigDecimal.TWO);
            amount(preview.currentRow(), "LinesAmount", "1553");
            server.jsonCommit(Json.deserialize(Json.serialize(new JsonDataModule(preview)), JsonDataModule.class));
            assertTrue(module.edit(id));
            line = tblLines.rows().getFirst();
            amount(line, "DiscountAmount", "1");
            amount(line, "NetUnitPrice", "776.5");
            amount(line, "DocumentDiscountAmount", "2");
            amount(module.currentRow(), "NetAmount", "1551");
        }
    }

    //  ● Tax snapshots
    /** Calculates discounted bases, keeps each component on its line and combines matching rules. */
    @Test
    void taxBreakdown() throws SQLException {
        try (var module = open("SalesOrder")) {
            module.insert();
            var header = module.currentRow();
            header.set("PersonId", customer());
            var product = store().stringResult("select Id from Product where Code='000003'");
            var first = addLine(module, "1", "100");
            first.set("ProductId", product);
            first.set("UnitPrice", new BigDecimal("100"));
            first.set("DiscountAmount", BigDecimal.TEN);
            var second = addLine(module, "1", "10");
            second.set("ProductId", product);
            second.set("UnitPrice", BigDecimal.TEN);
            header.set("DiscountPercent", BigDecimal.TEN);
            header.set("ChargesAmount", BigDecimal.TWO);
            var tblComponents = module.getTable("TradeLineTax");
            var tblTax = module.getTable("TradeTax");
            assertEquals(0, tblComponents.rowCount());
            assertEquals(0, tblTax.rowCount());
            amount(first, "TaxPercent", "24");
            amount(first, "TaxAmount", "19.44");
            amount(first, "TotalAmount", "100.44");
            amount(second, "TotalAmount", "11.16");
            amount(header, "NetAmount", "92");
            amount(header, "TaxAmount", "21.6");
            amount(header, "TotalAmount", "113.6");
            module.commit(true);
            assertEquals(2, tblComponents.rowCount());
            assertEquals(1, tblTax.rowCount());
            var summary = tblTax.rows().getFirst();
            amount(summary, "TaxableAmount", "90");
            amount(summary, "TaxAmount", "21.6");
            amount(summary, "TotalAmount", "111.6");
            assertNotNull(module.currentRow().get("OriginTaxJurisdictionId"));
            assertNotNull(module.currentRow().get("DestinationTaxJurisdictionId"));
            for (var line : module.getTable("TradeLine").rows()) {
                var components = tblComponents.getChildRows(line);
                assertEquals(1, components.size());
                var component = components.getFirst();
                assertEquals(summary.get("TaxRuleId"), component.get("TaxRuleId"));
                assertTrue(component.isNull("TaxClauseId"));
                assertTrue(component.isNull("TaxClauseText"));
                amount(component, "TaxableAmount", line.get("DisplayOrder").equals(1) ? "81" : "9");
                amount(component, "TaxRatePercent", "24");
            }
            module.currentRow().set("DiscountPercent", new BigDecimal("100"));
            amount(module.currentRow(), "TotalAmount", "2");
            assertEquals(2, tblComponents.rowCount());
            module.commit(true);
            assertEquals(0, tblComponents.rowCount());
            assertEquals(0, tblTax.rowCount());
        }
    }
    /** Preview updates live totals and leaves saved snapshots intact until JSON commit. */
    @Test
    void remoteTaxBreakdown() throws SQLException {
        try (var module = open("PurchaseInvoice"); var preview = open("PurchaseInvoice"); var server = open("PurchaseInvoice")) {
            var id = savedLine(module);
            var tblLines = module.getTable("TradeLine");
            var packet = module.jsonInitialize();
            var incoming = packet.tables().stream().filter(tbl -> tbl.name().equals("TradeLine")).findFirst().orElseThrow()
                    .rows().getFirst();
            incoming.data()[tblLines.indexOfColumn("UnitPrice")] = BigDecimal.TEN;
            incoming.setState(DataRowState.Modified.value());
            var calculated = preview.jsonCalculate(Json.deserialize(Json.serialize(packet), JsonDataModule.class),
                    "TradeLine", "UnitPrice", tblLines.rows().getFirst().get("Id").toString());
            amount(preview.currentRow(), "TotalAmount", "24.8");
            amount(preview.getTable("TradeTax").rows().getFirst(), "TaxableAmount", "1554");
            server.jsonCommit(Json.deserialize(Json.serialize(calculated), JsonDataModule.class));
            assertTrue(module.edit(id));
            amount(module.currentRow(), "TotalAmount", "24.8");
            amount(module.getTable("TradeTax").rows().getFirst(), "TaxAmount", "4.8");
            amount(module.getTable("TradeLineTax").rows().getFirst(), "TaxableAmount", "20");
        }
    }
    /** Preserves previous snapshots on invalid rules and requires a product group even at zero. */
    @Test
    void taxValidation() throws SQLException {
        try (var module = open("SalesOrder")) {
            savedLine(module);
            var line = module.getTable("TradeLine").rows().getFirst();
            var snapshot = module.getTable("TradeLineTax").rows().getFirst();
            store().execSql("update TaxRule set IsActive=0");
            line.set("Quantity", BigDecimal.ONE);
            amount(line, "TaxAmount", "0");
            assertEquals("Line 1: No applicable tax rule was found.",
                    assertThrows(IllegalStateException.class, () -> module.commit(true)).getMessage());
            assertSame(snapshot, module.getTable("TradeLineTax").rows().getFirst());
            store().execSql("update TaxJurisdiction set IsActive=0");
            assertEquals("Line 1: Origin and destination tax jurisdictions are required.",
                    assertThrows(IllegalStateException.class, () -> module.commit(true)).getMessage());
            line.set("DiscountPercent", new BigDecimal("100"));
            line.set("TaxProductGroupId", null);
            assertEquals("Line 1: Tax product group is required.",
                    assertThrows(IllegalStateException.class, () -> module.commit(true)).getMessage());
        }
    }
    /** Copies the selected clause and integer flags even when the rule charges no tax. */
    @Test
    void taxClauses() throws SQLException {
        try (var module = open("SalesOrder")) {
            savedLine(module);
            for (String flag : List.of("IsReverseCharge", "IsExempt")) {
                store().execSql("update TaxRule set IsReverseCharge=0, IsExempt=0");
                store().execSql("update TaxRule set " + flag + "=-1, TaxClauseId=(select Id from TaxClause where Code='EXEMPT')");
                module.currentRow().set("ExternalRef", flag);
                module.commit(true);
                var component = module.getTable("TradeLineTax").rows().getFirst();
                assertEquals(1, component.get(flag));
                assertNotNull(component.get("TaxClauseId"));
                assertEquals("Transaction exempt from indirect tax.", component.get("TaxClauseText"));
                var line = module.getTable("TradeLine").rows().getFirst();
                assertEquals(1, line.get(flag.equals("IsExempt") ? "IsTaxExempt" : flag));
                amount(line, "TaxAmount", "0");
                amount(module.currentRow(), "TotalAmount", "1554");
            }
        }
    }

    //  ● Posting
    /** Reads the current purchase invoice series outside the posting transaction. */
    private int nextInvoiceNumber() throws SQLException {
        return store().integerResult("select NextNumber from " + DbConfig.sysNumberSeriesTableName()
                + " where Code='PurchaseInvoice'", -1);
    }
    /** Checks the journal amounts, account order and original document references. */
    private void checkJournal(Object id, String code, List<String> accounts, List<String> signed) throws SQLException {
        var params = new SqlParams().add("Id", id);
        var entry = store().selectResults("select * from JournalEntry where SourceTable='Trade' and SourceId=:Id", params);
        assertEquals("JE-" + code, entry.get("Code"));
        assertEquals(context.currentUser().id(), entry.get("PostedBy"));
        assertEquals(TradeStatus.Posted.value(), ((Number) entry.get("StatusId")).intValue());
        assertEquals(1, ((Number) entry.get("IsLocked")).intValue());
        assertEquals(0, new BigDecimal(entry.get("TotalDebit").toString()).compareTo(new BigDecimal("1926.96")));
        assertEquals(entry.get("TotalDebit"), entry.get("TotalCredit"));
        try (var tbl = store().select("""
                select A.Code, L.DebitAmount, L.CreditAmount, L.ReferenceNo
                from JournalEntryLine L join Account A on A.Id=L.AccountId
                where L.SourceTable='Trade' and L.SourceId=:Id order by L.DisplayOrder
                """, params)) {
            assertEquals(accounts.size(), tbl.rowCount());
            for (int i = 0; i < tbl.rowCount(); i++) {
                var row = tbl.rows().get(i);
                assertEquals(accounts.get(i), row.get("Code"));
                assertEquals(code, row.get("ReferenceNo"));
                var debit = new BigDecimal(row.get("DebitAmount").toString());
                var credit = new BigDecimal(row.get("CreditAmount").toString());
                assertEquals(0, debit.subtract(credit).compareTo(new BigDecimal(signed.get(i))));
            }
        }
    }
    /** Returns the linked cancellation of a previously posted test invoice. */
    private TradeDataModule cancellation(String family, Object original) throws SQLException {
        try (var invoice = open(family + "Invoice")) {
            assertTrue(invoice.edit(original));
            return invoice.createInvoiceCancellation(family + "Cancellation");
        }
    }
    /** Exercises both directions for each family and the update of an existing partner balance. */
    @Test
    void partnerPosting() throws SQLException {
        for (String family : List.of("Sales", "Purchase")) {
            boolean sales = family.equals("Sales");
            Object original = null;
            for (boolean reverse : List.of(false, true)) {
                String name = family + (reverse ? "Cancellation" : "Invoice");
                try (var module = reverse ? cancellation(family, original) : open(name)) {
                    var id = reverse ? module.commit(true) : savedLine(module);
                    int direction = sales != reverse ? 1 : -1;
                    if (!reverse) {
                        original = id;
                    }
                    var code = module.post();
                    assertEquals(DataMode.None, module.state());
                    var movement = store().selectResults("""
                            select M.*, B.Balance from FinanceMovement M join FinanceBalance B
                                on B.LastMovementId=M.Id and B.PersonId=M.PersonId and B.CurrencyId=M.CurrencyId
                                and B.TradeTypeId=M.TradeTypeId
                            where M.SourceTable='Trade' and M.SourceId=:Id
                            """, new SqlParams().add("Id", id));
                    assertEquals(code, movement.get("DocumentCode"));
                    assertEquals(name, movement.get("SourceModule"));
                    assertEquals(direction, ((Number) movement.get("Direction")).intValue());
                    assertEquals(0, new BigDecimal("1926.96").compareTo(new BigDecimal(movement.get("Amount").toString())));
                    var expected = new BigDecimal(reverse ? "0" : sales ? "1926.96" : "-1926.96");
                    assertEquals(0, expected.compareTo(new BigDecimal(movement.get("Balance").toString())));
                    var partner = sales ? "10-3000" : "20-1000";
                    var net = sales ? "70-1000" : "60-1000";
                    var tax = sales ? "20-2000" : "10-5000";
                    if (direction > 0) {
                        checkJournal(id, code, List.of(partner, net, tax), List.of("1926.96", "-1554", "-372.96"));
                    } else {
                        checkJournal(id, code, List.of(net, tax, partner), List.of("1554", "372.96", "-1926.96"));
                    }
                }
            }
        }
        assertEquals(2, store().integerResult("select count(*) from FinanceBalance", -1));
        assertEquals(2, store().integerResult("""
                select count(*) from FinanceMovement M join FinanceMovement R
                on M.CancellationMovementId=R.Id and R.CancelledMovementId=M.Id
                """, -1));
        assertEquals(2, store().integerResult("""
                select count(*) from JournalEntry J join JournalEntry R
                on J.CancellationDocumentId=R.Id and R.CancelledDocumentId=J.Id
                where J.IsCancelled=1 and J.CancelledAt is not null and J.CancelledBy is not null
                """, -1));
    }
    /** Failure on the final journal line must undo numbering, locking, balances and partial writes. */
    @Test
    void postingRollback() throws SQLException {
        try (var module = open("PurchaseInvoice")) {
            var id = savedLine(module);
            var draftCode = module.currentRow().get("Code");
            int next = nextInvoiceNumber();
            assertTrue(next > 0);
            store().execSql("update Account set IsPosting=0 where Code='20-1000'");
            assertTrue(assertThrows(IllegalStateException.class, module::post).getMessage().contains("20-1000"));
            assertEquals(next, nextInvoiceNumber());
            for (String table : List.of("FinanceMovement", "FinanceBalance", "JournalEntry", "JournalEntryLine")) {
                assertEquals(0, store().integerResult("select count(*) from " + table, -1), table);
            }
            assertTrue(module.edit(id));
            assertEquals(TradeStatus.Draft, module.status());
            assertEquals(draftCode, module.currentRow().get("Code"));
            assertTrue(module.currentRow().isNull("PostedAt"));
            store().execSql("update Account set IsPosting=1 where Code='20-1000'");
            module.post();
            assertEquals(next + 1, nextInvoiceNumber());
        }
    }
    /** The type enables each effect separately and zero tax needs no posting account. */
    @Test
    void postingFlags() throws SQLException {
        try (var module = open("PurchaseInvoice")) {
            store().execSql("update DocumentType set AffectsAccounting=0 where Code='PUR-INV'");
            savedLine(module);
            module.post();
            assertEquals(1, store().integerResult("select count(*) from FinanceMovement", -1));
            assertEquals(0, store().integerResult("select count(*) from JournalEntry", -1));
            store().execSql("update DocumentType set AffectsAccounting=-1, AffectsFinancial=0 where Code='PUR-INV'");
            store().execSql("update TaxRule set IsExempt=1");
            store().execSql("update Account set IsActive=0 where Code='10-5000'");
            savedLine(module);
            module.post();
            assertEquals(1, store().integerResult("select count(*) from FinanceMovement", -1));
            assertEquals(1, store().integerResult("select count(*) from JournalEntry", -1));
            assertEquals(2, store().integerResult("select count(*) from JournalEntryLine", -1));
        }
    }
    /** Rejects empty and zero-valued invoice drafts before any permanent allocation. */
    @Test
    void postingChecks() throws SQLException {
        try (var module = open("PurchaseInvoice")) {
            int next = nextInvoiceNumber();
            module.insert();
            module.currentRow().set("PersonId", store().stringResult("select Id from Person where Code='SUP-HELIOS'"));
            module.commit(true);
            assertEquals("Add at least one line before posting.",
                    assertThrows(IllegalStateException.class, module::post).getMessage());
            savedLine(module);
            module.currentRow().set("DiscountPercent", new BigDecimal("100"));
            module.commit(true);
            assertTrue(assertThrows(IllegalStateException.class, module::post).getMessage().contains("positive amount"));
            assertEquals(next, nextInvoiceNumber());
        }
    }

    //  ● Commercial stock
    /** Starts a delivery note with the specified header warehouse. */
    private void startDelivery(TradeDataModule module, String warehouse) throws SQLException {
        module.insert();
        module.currentRow().set("PersonId", module.tradeType() == TradeType.Sales.value() ? customer()
                : store().stringResult("select Id from Person where Code='SUP-HELIOS'"));
        module.currentRow().set("WarehouseId", warehouse);
    }
    /** Adds a commercial line using the selected product's default unit. */
    private DataRow deliveryLine(TradeDataModule module, String quantity, String price) throws SQLException {
        var line = module.getTable("TradeLine").addNewRow();
        line.set("ProductId", store().stringResult("select Id from Product where Code='000001'"));
        line.set("Quantity", new BigDecimal(quantity));
        line.set("UnitPrice", new BigDecimal(price));
        return line;
    }
    /** Reads the posted movement and the balance that points to it. */
    private DataRow movement(String code) throws SQLException {
        return store().selectResults("""
                select M.*, B.PrimaryQuantity as OnHand, B.TotalCostAmount, B.AverageUnitCost
                from StockMovement M join StockBalance B on B.LastMovementId=M.Id
                    and B.WarehouseId=M.WarehouseId and B.ProductId=M.ProductId
                where M.SourceTable='TradeLine' and M.DocumentCode=:Code
                """, new SqlParams().add("Code", code));
    }
    /** Values receipts net of both discounts and issues at the weighted primary-unit average. */
    @Test
    void commercialValuation() throws SQLException {
        var box = prepareBox();
        String warehouse = store().stringResult("select Id from Warehouse where Code='WH-000001'");
        String other = store().stringResult("select Id from Warehouse where Code='WH-000002'");
        store().execSql("delete from StockBalance where WarehouseId=:Id", new SqlParams().add("Id", warehouse));
        try (var purchase = open("PurchaseDeliveryNote"); var sale = open("SalesDeliveryNote")) {
            startDelivery(purchase, other);
            var line = deliveryLine(purchase, "2", "120");
            line.set("WarehouseId", warehouse);
            line.set("DiscountPercent", BigDecimal.TEN);
            purchase.currentRow().set("DiscountAmount", new BigDecimal("24"));
            purchase.currentRow().set("ChargesAmount", BigDecimal.TEN);
            purchase.commit(true);
            var source = purchase.getTable("TradeLine").rows().getFirst().get("Id");
            var receipt = movement(purchase.post());
            assertEquals(source, receipt.get("SourceId"));
            assertEquals(warehouse, receipt.get("WarehouseId"));
            assertEquals(box, receipt.get("UnitOfMeasureId"));
            amount(receipt, "Quantity", "2");
            amount(receipt, "PrimaryQuantity", "24");
            amount(receipt, "UnitCost", "8");
            amount(receipt, "CostAmount", "192");
            amount(receipt, "OnHand", "24");
            startDelivery(purchase, warehouse);
            deliveryLine(purchase, "1", "168");
            purchase.commit(true);
            assertEquals(warehouse, purchase.getTable("TradeLine").rows().getFirst().get("WarehouseId"));
            receipt = movement(purchase.post());
            amount(receipt, "OnHand", "36");
            amount(receipt, "TotalCostAmount", "360");
            amount(receipt, "AverageUnitCost", "10");
            startDelivery(sale, warehouse);
            deliveryLine(sale, "1", "500");
            sale.commit(true);
            var issue = movement(sale.post());
            amount(issue, "Direction", "-1");
            amount(issue, "CostAmount", "120");
            amount(issue, "OnHand", "24");
            amount(issue, "TotalCostAmount", "240");
            amount(issue, "AverageUnitCost", "10");
        }
    }
    /** Rejects a missing warehouse on save and a warehouse disabled after saving. */
    @Test
    void warehouseValidation() throws SQLException {
        try (var module = open("PurchaseDeliveryNote")) {
            startDelivery(module, null);
            deliveryLine(module, "1", "100");
            assertTrue(assertThrows(IllegalStateException.class, () -> module.commit(true)).getMessage().contains("active warehouse"));
            module.currentRow().set("WarehouseId", store().stringResult("select Id from Warehouse where Code='WH-000001'"));
            module.commit(true);
            store().execSql("update Warehouse set IsActive=0 where Code='WH-000001'");
            assertTrue(assertThrows(IllegalStateException.class, module::post).getMessage().contains("active warehouse"));
        }
    }
    /** Both the document family and the stock settings must allow a movement. */
    @Test
    void stockSettings() throws SQLException {
        try (var module = open("SalesDeliveryNote"); var order = open("SalesOrder")) {
            for (String setting : List.of("AffectsStock=0", "AffectsStock=1, StockDirection=0")) {
                store().execSql("update DocumentType set " + setting + " where Code='SAL-DN'");
                startDelivery(module, null);
                deliveryLine(module, "1", "50");
                module.commit(true);
                module.post();
            }
            store().execSql("update DocumentType set AffectsStock=1, StockDirection=-1 where Code='SAL-ORD'");
            startDelivery(order, null);
            deliveryLine(order, "1", "50");
            order.commit(true);
            order.post();
            assertEquals(0, store().integerResult("select count(*) from StockMovement where SourceTable='TradeLine'", -1));
        }
    }
    /** An insufficient second issue rolls back the first issue, balances and final numbering. */
    @Test
    void commercialStockRollback() throws SQLException {
        String warehouse = store().stringResult("select Id from Warehouse where Code='WH-000001'");
        store().execSql("update Warehouse set AllowNegativeStock=0");
        String sql = "select NextNumber from " + DbConfig.sysNumberSeriesTableName() + " where Code='SalesDeliveryNote'";
        int next = store().integerResult(sql, -1);
        assertTrue(next > 0);
        try (var module = open("SalesDeliveryNote")) {
            startDelivery(module, warehouse);
            deliveryLine(module, "60", "200");
            deliveryLine(module, "50", "200");
            var id = module.commit(true);
            assertTrue(assertThrows(IllegalStateException.class, module::post).getMessage().contains("negative"));
            assertEquals(next, store().integerResult(sql, -1));
            assertEquals(0, store().integerResult("select count(*) from StockMovement where SourceTable='TradeLine'", -1));
            assertTrue(module.edit(id));
            assertEquals(TradeStatus.Draft, module.status());
            module.getTable("TradeLine").rows().getLast().set("Quantity", new BigDecimal("40"));
            module.commit(true);
            var last = movement(module.post());
            amount(last, "OnHand", "0");
            amount(last, "TotalCostAmount", "0");
            amount(last, "AverageUnitCost", "0");
        }
    }

    //  ● Transformations
    /** Posts an order and reopens it without losing its commercial snapshots. */
    private Object postedOrder(TradeDataModule order, String quantity) throws SQLException {
        startDelivery(order, store().stringResult("select Id from Warehouse where Code='WH-000001'"));
        var line = deliveryLine(order, quantity, "100");
        line.set("ProductName", "Original product label");
        line.set("DiscountPercent", BigDecimal.TEN);
        order.currentRow().set("DiscountPercent", BigDecimal.TEN);
        order.currentRow().set("ShippingCity", "Original destination");
        var id = order.commit(true);
        assertFalse(order.canTransformQuantity("ExecutedQuantity"));
        assertThrows(IllegalStateException.class, () -> order.createTransformedDocument("SalesDeliveryNote"));
        order.post();
        assertTrue(order.edit(id));
        assertTrue(order.canTransformQuantity("ExecutedQuantity"));
        return id;
    }
    /** Two saved drafts compete for the same quantity and a new draft reloads the actual remainder. */
    @Test
    void partialFulfilment() throws SQLException {
        try (var order = open("SalesOrder")) {
            var id = postedOrder(order, "5");
            var original = order.getTable("TradeLine").rows().getFirst();
            try (var first = order.createTransformedDocument("SalesDeliveryNote");
                 var stale = order.createTransformedDocument("SalesDeliveryNote")) {
                assertEquals(DataMode.Insert, first.state());
                assertEquals(id, first.currentRow().get("SourceId"));
                assertEquals(order.currentRow().get("Code"), first.currentRow().get("Source__Code"));
                assertEquals("Original destination", first.currentRow().get("ShippingCity"));
                var line = first.getTable("TradeLine").rows().getFirst();
                assertEquals(original.get("Id"), line.get("SourceTradeLineId"));
                assertEquals("Original product label", line.get("ProductName"));
                assertEquals(original.get("UnitOfMeasureId"), line.get("UnitOfMeasureId"));
                amount(line, "Quantity", "5");
                amount(line, "UnitPrice", "100");
                amount(first.currentRow(), "NetAmount", "405");
                line.set("Quantity", BigDecimal.TWO);
                first.commit(true);
                stale.commit(true);
                first.post();
                assertTrue(assertThrows(IllegalStateException.class, stale::post).getMessage().contains("exceeds"));
            }
            try (var last = order.createTransformedDocument("SalesDeliveryNote")) {
                amount(last.getTable("TradeLine").rows().getFirst(), "Quantity", "3");
                last.commit(true);
                last.post();
            }
            assertThrows(IllegalStateException.class, () -> order.createTransformedDocument("SalesDeliveryNote"));
            assertTrue(order.edit(id));
            assertEquals(TradeStatus.Completed, order.status());
            amount(order.getTable("TradeLine").rows().getFirst(), "ExecutedQuantity", "5");
            assertFalse(order.canTransformQuantity("ExecutedQuantity"));
        }
    }
    /** Invoicing exhausts only its own counter and leaves the delivery available for return. */
    @Test
    void deliveryToInvoice() throws SQLException {
        for (String family : List.of("Sales", "Purchase")) {
            try (var delivery = open(family + "DeliveryNote")) {
                startDelivery(delivery, store().stringResult("select Id from Warehouse where Code='WH-000001'"));
                deliveryLine(delivery, "3", "100");
                var id = delivery.commit(true);
                delivery.post();
                assertTrue(delivery.edit(id));
                try (var invoice = delivery.createTransformedDocument(family + "Invoice", "InvoicedQuantity")) {
                    assertEquals(delivery.currentRow().get("PersonId"), invoice.currentRow().get("PersonId"));
                    invoice.commit(true);
                    invoice.post();
                }
                assertThrows(IllegalStateException.class,
                        () -> delivery.createTransformedDocument(family + "Invoice", "InvoicedQuantity"));
                assertTrue(delivery.edit(id));
                assertTrue(delivery.isPosted());
                assertFalse(delivery.canTransformQuantity("InvoicedQuantity"));
                assertTrue(delivery.canTransformQuantity("ReturnedQuantity"));
                var line = delivery.getTable("TradeLine").rows().getFirst();
                assertEquals(0, TradeDataModule.remainingQuantity(line, "InvoicedQuantity", "ReturnedQuantity").signum());
            }
        }
    }
    /** A stock failure after completing the order rolls back both the counter and the status. */
    @Test
    void transformationRollback() throws SQLException {
        store().execSql("update Warehouse set AllowNegativeStock=0");
        try (var order = open("SalesOrder")) {
            var id = postedOrder(order, "101");
            try (var delivery = order.createTransformedDocument("SalesDeliveryNote")) {
                delivery.commit(true);
                assertTrue(assertThrows(IllegalStateException.class, delivery::post).getMessage().contains("negative"));
            }
            assertTrue(order.edit(id));
            assertTrue(order.isPosted());
            amount(order.getTable("TradeLine").rows().getFirst(), "ExecutedQuantity", "0");
        }
    }
    /** Rejects a foreign line and checks the combined quantity of split lines before posting. */
    @Test
    void splitSourceLine() throws SQLException {
        try (var order = open("SalesOrder"); var other = open("SalesOrder")) {
            var id = postedOrder(order, "5");
            postedOrder(other, "5");
            try (var delivery = order.createTransformedDocument("SalesDeliveryNote")) {
                var tblLines = delivery.getTable("TradeLine");
                var first = tblLines.rows().getFirst();
                first.set("Quantity", new BigDecimal("3"));
                var split = deliveryLine(delivery, "3", "100");
                split.set("SourceTradeLineId", first.get("SourceTradeLineId"));
                delivery.commit(true);
                assertTrue(assertThrows(IllegalStateException.class, delivery::post).getMessage().contains("exceeds"));
                split = tblLines.rows().getLast();
                split.set("Quantity", BigDecimal.TWO);
                split.set("SourceTradeLineId", other.getTable("TradeLine").rows().getFirst().get("Id"));
                delivery.commit(true);
                assertTrue(assertThrows(IllegalStateException.class, delivery::post).getMessage().contains("match"));
                assertTrue(order.edit(id));
                amount(order.getTable("TradeLine").rows().getFirst(), "ExecutedQuantity", "0");
                tblLines.rows().getLast().set("SourceTradeLineId", order.getTable("TradeLine").rows().getFirst().get("Id"));
                delivery.commit(true);
                delivery.post();
            }
            assertTrue(order.edit(id));
            assertEquals(TradeStatus.Completed, order.status());
            amount(order.getTable("TradeLine").rows().getFirst(), "ExecutedQuantity", "5");
        }
    }

    //  ● Invoice settlements
    /** Verifies the payment header and its single allocation before saving. */
    private void checkSettlementDraft(TradeDataModule invoice, PaymentDataModule payment, String expected) throws SQLException {
        assertEquals(DataMode.Insert, payment.state());
        var source = invoice.currentRow();
        var row = payment.currentRow();
        String partner = invoice.tradeType() == TradeType.Sales.value() ? "Customer" : "Supplier";
        assertEquals(source.get("PersonId"), row.get("PersonId"));
        assertEquals(source.get(partner + "__Code"), row.get("Person__Code"));
        assertEquals(source.get(partner + "__Name"), row.get("Person__Name"));
        assertEquals(source.get("Code"), row.get("ExternalRef"));
        assertEquals(source.get("CurrencyId"), row.get("CurrencyId"));
        assertEquals(source.get("ExchangeRate"), row.get("ExchangeRate"));
        assertEquals(store().stringResult("select Id from CompanyBankAccount where Code='MAIN-EUR'"),
                row.get("CompanyBankAccountId"));
        amount(row, "Amount", expected);
        amount(row, "SettledAmount", expected);
        amount(row, "UnappliedAmount", "0");
        var tblSettlements = payment.getTable("PaymentSettlement");
        assertEquals(1, tblSettlements.rowCount());
        var line = tblSettlements.rows().getFirst();
        assertEquals(source.get("Code"), line.get("FinanceMovement__DocumentCode"));
        assertEquals(store().selectResult("select Id from FinanceMovement where SourceTable='Trade' and SourceId=:Id",
                null, new SqlParams().add("Id", invoice.id())), line.get("FinanceMovementId"));
        amount(line, "Amount", expected);
    }
    /** Only posted payments consume the balance and reversing a payment makes its allocation available again. */
    @Test
    void invoiceSettlements() throws SQLException {
        for (String family : List.of("Sales", "Purchase")) {
            String name = family.equals("Sales") ? "CustomerReceipt" : "SupplierPayment";
            try (var invoice = open(family + "Invoice")) {
                var id = savedLine(invoice);
                assertFalse(invoice.hasOpenInvoiceAmount());
                assertThrows(IllegalStateException.class, () -> invoice.createInvoicePayment(name));
                invoice.post();
                assertTrue(invoice.edit(id));
                assertTrue(invoice.hasOpenInvoiceAmount());
                try (var first = invoice.createInvoicePayment(name); var stale = invoice.createInvoicePayment(name)) {
                    checkSettlementDraft(invoice, first, "1926.96");
                    first.getTable("PaymentSettlement").rows().getFirst().set("Amount", new BigDecimal("1000"));
                    first.commit(true);
                    stale.commit(true);
                    first.post();
                    assertTrue(assertThrows(IllegalStateException.class, stale::post).getMessage().contains("open amount"));
                }
                assertTrue(invoice.hasOpenInvoiceAmount());
                try (var last = invoice.createInvoicePayment(name)) {
                    checkSettlementDraft(invoice, last, "926.96");
                    var paymentId = last.commit(true);
                    last.post();
                    assertFalse(invoice.hasOpenInvoiceAmount());
                    assertThrows(IllegalStateException.class, () -> invoice.createInvoicePayment(name));
                    assertTrue(last.edit(paymentId));
                    try (var reversal = last.createCancellation()) {
                        reversal.commit(true);
                        reversal.post();
                    }
                }
                assertTrue(invoice.hasOpenInvoiceAmount());
                try (var reopened = invoice.createInvoicePayment(name)) {
                    checkSettlementDraft(invoice, reopened, "926.96");
                }
            }
        }
    }
    /** A locally unchanged invoice may have been cancelled since it was opened. */
    @Test
    void staleInvoiceSettlement() throws SQLException {
        try (var invoice = open("SalesInvoice")) {
            var id = savedLine(invoice);
            invoice.post();
            assertTrue(invoice.edit(id));
            invoice.currentRow().set("ExternalRef", "Unsaved change");
            assertFalse(invoice.hasOpenInvoiceAmount());
            assertThrows(IllegalStateException.class, () -> invoice.createInvoicePayment("CustomerReceipt"));
            invoice.cancel();
            assertTrue(invoice.edit(id));
            assertTrue(invoice.hasOpenInvoiceAmount());
            store().execSql("update Trade set IsCancelled=1 where Id=:Id", new SqlParams().add("Id", id));
            assertFalse(invoice.hasOpenInvoiceAmount());
            assertThrows(IllegalStateException.class, () -> invoice.createInvoicePayment("CustomerReceipt"));
        }
    }
    /** A default euro bank account cannot be used for a dollar invoice. */
    @Test
    void invoiceCurrencyWithoutBank() throws SQLException {
        try (var invoice = open("PurchaseInvoice")) {
            var id = savedLine(invoice);
            var usd = store().stringResult("select Id from Currency where Code='USD'");
            invoice.currentRow().set("CurrencyId", usd);
            invoice.currentRow().set("ExchangeRate", new BigDecimal("1.25"));
            invoice.commit(true);
            invoice.post();
            assertTrue(invoice.edit(id));
            try (var payment = invoice.createInvoicePayment("SupplierPayment")) {
                assertTrue(payment.currentRow().isNull("CompanyBankAccountId"));
                assertEquals(usd, payment.currentRow().get("CurrencyId"));
                amount(payment.currentRow(), "ExchangeRate", "1.25");
                assertEquals(0, store().integerResult("select count(*) from Payment", -1));
            }
        }
    }

    //  ● Invoice cancellation
    /** Tests both creation and late posting after a partial or full payment in either family. */
    @Test
    void settledCancellation() throws SQLException {
        for (String family : List.of("Sales", "Purchase")) {
            boolean sale = family.equals("Sales");
            String target = family + "Cancellation";
            for (boolean partial : List.of(false, true)) {
                try (var invoice = open(family + "Invoice")) {
                    var id = savedLine(invoice);
                    invoice.post();
                    assertTrue(invoice.edit(id));
                    try (var reversal = invoice.createInvoiceCancellation(target);
                         var payment = invoice.createInvoicePayment(sale ? "CustomerReceipt" : "SupplierPayment")) {
                        if (partial) {
                            payment.getTable("PaymentSettlement").rows().getFirst().set("Amount", new BigDecimal("1000"));
                        }
                        var paymentId = payment.commit(true);
                        var reversalId = reversal.commit(true);
                        payment.post();
                        assertFalse(invoice.canCancelInvoice());
                        assertThrows(IllegalStateException.class, () -> invoice.createInvoiceCancellation(target));
                        assertTrue(assertThrows(IllegalStateException.class, reversal::post).getMessage().contains("active payments"));
                        assertTrue(invoice.edit(id));
                        assertTrue(invoice.isPosted());
                        assertTrue(invoice.currentRow().isNull("CancelledByTradeId"));
                        assertTrue(reversal.edit(reversalId));
                        assertEquals(TradeStatus.Draft, reversal.status());
                        var partner = store().selectResults("select Balance from FinanceBalance where PersonId=:Id",
                                new SqlParams().add("Id", invoice.currentRow().get("PersonId")));
                        amount(partner, "Balance", partial ? (sale ? "926.96" : "-926.96") : "0");
                        var bank = store().selectResults("select Balance from FinanceBalance where CompanyBankAccountId is not null");
                        amount(bank, "Balance", partial ? (sale ? "1000" : "-1000") : (sale ? "1926.96" : "-1926.96"));
                        assertTrue(payment.edit(paymentId));
                        try (var undo = payment.createCancellation()) {
                            undo.commit(true);
                            undo.post();
                        }
                        assertTrue(invoice.canCancelInvoice());
                        reversal.post();
                        assertTrue(invoice.edit(id));
                        assertEquals(TradeStatus.Cancelled, invoice.status());
                        assertEquals(reversalId, invoice.currentRow().get("CancelledByTradeId"));
                        assertFalse(invoice.canCancelInvoice());
                        assertEquals(0, store().integerResult("select count(*) from FinanceBalance where Balance<>0", -1));
                    }
                }
            }
        }
    }
    /** An exact discount of one on a base of 1554 cannot be reconstructed from 0.0644 percent. */
    @Test
    void cancellationDiscounts() throws SQLException {
        for (String family : List.of("Sales", "Purchase")) {
            try (var invoice = open(family + "Invoice")) {
                startDelivery(invoice, null);
                var first = deliveryLine(invoice, "1", "1554");
                deliveryLine(invoice, "1", "1");
                first.set("DiscountAmount", BigDecimal.ONE);
                invoice.currentRow().set("DiscountAmount", BigDecimal.ONE);
                invoice.currentRow().set("ChargesAmount", BigDecimal.TEN);
                var id = invoice.commit(true);
                invoice.post();
                assertTrue(invoice.edit(id));
                amount(invoice.currentRow(), "DiscountAmount", "1");
                amount(invoice.getTable("TradeLine").rows().getFirst(), "DiscountAmount", "1");
                try (var reversal = invoice.createInvoiceCancellation(family + "Cancellation")) {
                    var reversalId = reversal.commit(true);
                    amount(reversal.currentRow(), "DiscountAmount", "1");
                    amount(reversal.currentRow(), "ChargesAmount", "10");
                    amount(reversal.getTable("TradeLine").rows().getFirst(), "DiscountAmount", "1");
                    var params = new SqlParams().add("Invoice", id).add("Cancellation", reversalId);
                    var lines = store().selectResult("""
                            select count(*) from TradeLine C join TradeLine I on I.Id=C.SourceTradeLineId
                            join TradeLineTax CT on CT.TradeLineId=C.Id
                            join TradeLineTax IT on IT.TradeLineId=I.Id and IT.TaxRuleId=CT.TaxRuleId
                            where I.TradeId=:Invoice and C.TradeId=:Cancellation and C.DiscountAmount=I.DiscountAmount
                              and C.DocumentDiscountAmount=I.DocumentDiscountAmount and CT.TaxableAmount=IT.TaxableAmount
                              and CT.TaxAmount=IT.TaxAmount and C.TotalAmount=I.TotalAmount
                            """, 0, params);
                    assertEquals(2, ((Number) lines).intValue());
                    var summary = store().selectResult("""
                            select count(*) from TradeTax C join TradeTax I on C.TaxRuleId=I.TaxRuleId
                            where I.TradeId=:Invoice and C.TradeId=:Cancellation and C.TaxableAmount=I.TaxableAmount
                              and C.TaxAmount=I.TaxAmount and C.TotalAmount=I.TotalAmount
                            """, 0, params);
                    assertEquals(1, ((Number) summary).intValue());
                    reversal.post();
                    assertTrue(invoice.edit(id));
                    assertEquals(TradeStatus.Cancelled, invoice.status());
                }
            }
        }
    }
    /** Rejects a changed snapshot or a late credit and restores delivery counters only on success. */
    @Test
    void releaseDelivery() throws SQLException {
        try (var delivery = open("SalesDeliveryNote")) {
            startDelivery(delivery, store().stringResult("select Id from Warehouse where Code='WH-000001'"));
            deliveryLine(delivery, "3", "100");
            var deliveryId = delivery.commit(true);
            delivery.post();
            assertTrue(delivery.edit(deliveryId));
            try (var invoice = delivery.createTransformedDocument("SalesInvoice", "InvoicedQuantity")) {
                var id = invoice.commit(true);
                invoice.post();
                assertTrue(invoice.edit(id));
                try (var reversal = invoice.createInvoiceCancellation("SalesCancellation")) {
                    var line = reversal.getTable("TradeLine").rows().getFirst();
                    var warehouse = line.get("WarehouseId");
                    line.set("WarehouseId", store().stringResult("select Id from Warehouse where Code='WH-000002'"));
                    reversal.commit(true);
                    assertTrue(assertThrows(IllegalStateException.class, reversal::post).getMessage().contains("WarehouseId"));
                    reversal.getTable("TradeLine").rows().getFirst().set("WarehouseId", warehouse);
                    reversal.commit(true);
                    var params = new SqlParams().add("Id", id);
                    store().execSql("update TradeLine set CreditedQuantity=1 where TradeId=:Id", params);
                    assertTrue(assertThrows(IllegalStateException.class, reversal::post).getMessage().contains("credits"));
                    assertTrue(invoice.edit(id));
                    assertFalse(invoice.canCancelInvoice());
                    store().execSql("update TradeLine set CreditedQuantity=0 where TradeId=:Id", params);
                    store().execSql("update Account set IsActive=0 where Code='10-3000'");
                    assertTrue(assertThrows(IllegalStateException.class, reversal::post).getMessage().contains("10-3000"));
                    assertTrue(delivery.edit(deliveryId));
                    amount(delivery.getTable("TradeLine").rows().getFirst(), "InvoicedQuantity", "3");
                    assertTrue(invoice.edit(id));
                    assertTrue(invoice.isPosted());
                    store().execSql("update Account set IsActive=1 where Code='10-3000'");
                    reversal.post();
                    assertTrue(delivery.edit(deliveryId));
                    amount(delivery.getTable("TradeLine").rows().getFirst(), "InvoicedQuantity", "0");
                    assertTrue(delivery.canTransformQuantity("InvoicedQuantity"));
                }
            }
        }
    }
    /** Rejects header changes, duplicate source lines and a second cancellation of the same invoice. */
    @Test
    void fullCancellationRequired() throws SQLException {
        try (var invoice = open("PurchaseInvoice")) {
            startDelivery(invoice, null);
            deliveryLine(invoice, "1", "100");
            deliveryLine(invoice, "1", "100");
            var id = invoice.commit(true);
            invoice.post();
            assertTrue(invoice.edit(id));
            try (var reversal = invoice.createInvoiceCancellation("PurchaseCancellation");
                 var other = invoice.createInvoiceCancellation("PurchaseCancellation")) {
                other.commit(true);
                var city = reversal.currentRow().get("BillingCity");
                reversal.currentRow().set("BillingCity", "Different city");
                reversal.commit(true);
                assertTrue(assertThrows(IllegalStateException.class, reversal::post).getMessage().contains("BillingCity"));
                reversal.currentRow().set("BillingCity", city);
                var tblLines = reversal.getTable("TradeLine");
                var original = tblLines.rows().getLast().get("SourceTradeLineId");
                tblLines.rows().getLast().set("SourceTradeLineId", tblLines.rows().getFirst().get("SourceTradeLineId"));
                reversal.commit(true);
                assertTrue(assertThrows(IllegalStateException.class, reversal::post).getMessage().contains("all invoice lines"));
                tblLines.rows().getLast().set("SourceTradeLineId", original);
                reversal.commit(true);
                reversal.post();
                assertTrue(assertThrows(IllegalStateException.class, other::post).getMessage().contains("uncancelled"));
            }
        }
    }
}
