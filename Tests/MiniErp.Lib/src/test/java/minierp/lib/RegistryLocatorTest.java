/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package minierp.lib;

import java.math.BigDecimal;
import java.nio.file.Path;
import java.sql.SQLException;
import java.util.EnumSet;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tripous.data.*;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises both locator versions through the public execution API. */
class RegistryLocatorTest {
    private static final String settlement = "PaymentSettlementFinanceMovement";
    private final DbConnectionInfo info = new DbConnectionInfo();
    private SqlStore store;

    //  ● Fixture
    /** Registers the locators against an isolated SQLite installation. */
    @BeforeEach
    void prepare(@TempDir Path directory) throws SQLException {
        info.setName("Loc" + UUID.randomUUID().toString().substring(0, 8));
        info.setDbServerType(DbServerType.Sqlite);
        info.setConnectionString("Database=" + directory.resolve("locator.db"));
        SchemaTest.install(info, false);
        var user = new AppUserAccounts(info).createFirstAdministrator("tester", "First User", UUID.randomUUID() + "Aa1!");
        SampleData.load(info, user.id());
        store = new SqlStore(info);
        Db.connections().add(info);
        new RegistryVersion1().registerLocators();
        new RegistryVersion2().registerLocators();
        DataRegistry.locators().updateReferences();
    }
    /** Releases this test's named connection and definitions. */
    @AfterEach
    void release() {
        DataRegistry.locators().clear();
        Db.connections().remove(info.name());
    }
    /** Carries the named connection and optional local detail row. */
    private LocatorRequest request(String name, DataRow row) {
        var request = new LocatorRequest();
        request.setContext(LocatorContext.fromRow(DataRegistry.locators().get(name), row));
        request.context().params().put("ConnectionName", info.name());
        return request;
    }
    /** Executes a text search against a single field. */
    private int search(String name, String field, String term) throws SQLException {
        var request = request(name, null);
        request.setSearchField(field);
        request.setSearchTerm(term);
        try (var result = Locators.execute(request)) {
            assertNotNull(result.table(), result.message());
            return result.count();
        }
    }

    //  ● Standard locators
    /** Checks registration order, reference permissions and execution of every ordinary query. */
    @Test
    void browse() throws SQLException {
        var definitions = DataRegistry.locators();
        assertEquals(List.of("Supplier", "Employee", "Customer", "Manager", "Carrier", "Product",
                "Trade", "Payment", "StockTrade", "StockCount", "JournalEntry", "FinanceMovement",
                "StockMovement", "Person", "TradeLine", settlement), definitions.stream().map(LocatorDef::name).toList());
        assertEquals("SalesOrder", definitions.get("Trade").form());
        assertEquals("CustomerReceipt", definitions.get("Payment").form());
        assertEquals(List.of("Id", "DocumentCode", "DocumentDate", "Amount", "OpenAmount"),
                definitions.get(settlement).getResultFields());
        for (var definition : definitions) {
            assertEquals("Id", definition.keyField());
            assertEquals(definition.name().equals("StockMovement")
                    ? EnumSet.of(LocatorActions.ShowList, LocatorActions.View) : LocatorActions.all(), definition.allowedActions());
            if (!definition.name().equals(settlement)) {
                try (var result = Locators.execute(request(definition.name(), null))) {
                    assertNotNull(result.table(), definition.name() + " " + result.status());
                }
            }
        }
        assertEquals(1, search("Trade", "Code", "DRAFT-SO-SAMPLE"));
        assertEquals(1, search("TradeLine", "ProductName", "Espresso"));
        assertEquals(1, search("Product", "Barcode", "5200000000011"));
        assertEquals(1, search("Customer", "Code", "CUST-ACME"));
        assertEquals(0, search("Supplier", "Code", "CUST-ACME"));
        store.execSql("update Person set IsActive=0 where Code='CUST-ACME'");
        assertEquals(0, search("Customer", "Code", "CUST-ACME"));
        assertEquals(0, search("Person", "Code", "CUST-ACME"));
        store.execSql("update Product set IsActive=0 where Code='000001'");
        assertEquals(0, search("Product", "Barcode", "5200000000011"));
    }

    //  ● Payment settlements
    /** Builds both invoice directions using the sample partner and currency. */
    private void movements() throws SQLException {
        store.execSql("""
                insert into FinanceMovement (Id, TradeTypeId, DocumentTypeId, DocumentCode, PersonId,
                    CurrencyId, MovementDate, DocumentDate, Direction, Amount, SourceModule, SourceTable,
                    SourceId, CreatedAt, CreatedBy)
                select M.Id, M.Kind, T.DocumentTypeId, M.Code, T.PersonId, T.CurrencyId, T.TradeDate,
                    T.TradeDate, M.Direction, 100, 'Invoice', 'Trade', T.Id, T.CreatedAt, T.CreatedBy
                from Trade T cross join (
                    select 'sale' as Id, 1 as Kind, 'SAL-001' as Code, 1 as Direction
                    union all select 'purchase', 2, 'PUR-001', -1
                    union all select 'wrong', 1, 'WRONG', -1
                    union all select 'cancelled', 1, 'CANCELLED', 1
                ) M
                """);
        store.execSql("update FinanceMovement set CancellationMovementId='wrong' where Id='cancelled'");
    }
    /** Creates a payment and a settlement against the sale. */
    private void payment(String id, int status, int cancelled, int amount) throws SQLException {
        var params = new SqlParams().add("Id", id).add("Status", status).add("Cancelled", cancelled).add("Amount", amount);
        store.execSql("""
                insert into Payment (Id, DocumentTypeId, Code, StatusId, IsCancelled, PersonId, CurrencyId,
                    CashAccountId, PaymentDate, Amount, SettledAmount, CreatedAt, CreatedBy)
                select :Id, DocumentTypeId, :Id, :Status, :Cancelled, PersonId, CurrencyId,
                    (select Id from CashAccount limit 1), TradeDate, :Amount, :Amount, CreatedAt, CreatedBy from Trade
                """, params);
        store.execSql("""
                insert into PaymentSettlement (Id, PaymentId, FinanceMovementId, Amount)
                values (:Id, :Id, 'sale', :Amount)
                """, new SqlParams().add("Id", id).add("Amount", amount));
    }
    /** Checks the selected movement and its outstanding balance. */
    private static void checkMovement(LocatorRequest request, String id, String open) throws SQLException {
        try (var result = Locators.execute(request)) {
            assertEquals(LocatorResultStatus.SingleResult, result.status());
            var row = result.table().rows().getFirst();
            assertEquals(id, row.get("Id"));
            assertEquals(0, new BigDecimal(open).compareTo(new BigDecimal(row.get("OpenAmount").toString())));
        }
    }
    /** Restricts browsing to the current payment and retains fully settled key references. */
    @Test
    void settlements() throws SQLException {
        movements();
        payment("posted", 2, 0, 25);
        payment("draft", 1, 0, 10);
        payment("void", 2, -1, 15);
        var byKey = request(settlement, null);
        try (var result = Locators.execute(byKey)) {
            assertEquals(LocatorResultStatus.InvalidRequest, result.status());
            assertEquals("Select the payment partner and currency first.", result.message());
        }
        try (var tblPayment = new MemTable("Payment"); var tblDetail = new MemTable("PaymentSettlement")) {
            tblPayment.addColumn(new DataColumn<>("Id", String.class));
            tblPayment.addColumn(new DataColumn<>("PersonId", String.class));
            tblPayment.addColumn(new DataColumn<>("CurrencyId", String.class));
            tblPayment.addColumn(new DataColumn<>("PartnerTradeTypeId", Integer.class));
            tblDetail.addColumn(new DataColumn<>("PaymentId", String.class));
            tblDetail.setDetailField("PaymentId");
            tblPayment.addDetail(tblDetail);
            var header = tblPayment.addRow("p", null, null, 1);
            tblPayment.setCurrentRow(header);
            var row = tblDetail.addRow("p");
            var browse = request(settlement, row);
            browse.setMultiRow(true);
            header.set("PersonId", store.stringResult("select PersonId from Trade"));
            try (var result = Locators.execute(browse)) {
                assertEquals(LocatorResultStatus.InvalidRequest, result.status());
            }
            header.set("CurrencyId", store.stringResult("select CurrencyId from Trade"));
            checkMovement(browse, "sale", "75");
            assertSame(row, browse.context().params().get("Row"));
            assertFalse(browse.context().params().containsKey("ByKey"));
            browse.setSearchField("DocumentCode");
            browse.setSearchTerm("PUR-001");
            try (var result = Locators.execute(browse)) {
                assertEquals(LocatorResultStatus.NoResult, result.status());
            }
            header.set("PartnerTradeTypeId", 2);
            checkMovement(browse, "purchase", "100");
            browse.setSearchTerm("");
            header.set("PartnerTradeTypeId", 1);
            String currency = (String) header.get("CurrencyId");
            header.set("CurrencyId", "different");
            try (var result = Locators.execute(browse)) {
                assertEquals(LocatorResultStatus.NoResult, result.status());
            }
            header.set("CurrencyId", currency);
            String person = (String) header.get("PersonId");
            header.set("PersonId", "different");
            try (var result = Locators.execute(browse)) {
                assertEquals(LocatorResultStatus.NoResult, result.status());
            }
            header.set("PersonId", person);
            checkMovement(browse, "sale", "75");
            payment("second", 2, 0, 75);
            try (var result = Locators.execute(browse)) {
                assertEquals(LocatorResultStatus.NoResult, result.status());
            }
            byKey.setKeyValue("sale");
            checkMovement(byKey, "sale", "0");
        }
    }
}
