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
import java.util.Map;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tripous.UserContext;
import tripous.data.*;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises invoice views with documents saved and posted through the registry. */
class RegistrySelectViewsTest extends RegistryVersion2Fixture {
    //  ● Fixture
    /** Associates each summary with the private database and checks repeated registration. */
    @BeforeEach
    void registerViews() {
        RegistrySelectViews.registerSelectViews();
        var sales = DataRegistry.selectViews().get("SalesByMonth");
        RegistrySelectViews.registerSelectViews();
        assertSame(sales, DataRegistry.selectViews().get("SalesByMonth"));
        assertEquals(4, DataRegistry.selectViews().size());
        var connection = DataRegistry.modules().get("SalesInvoice").connectionName();
        DataRegistry.selectViews().forEach(view -> view.setConnectionName(connection));
    }
    /** Releases the four test definitions. */
    @AfterEach
    void releaseViews() {
        DataRegistry.selectViews().clear();
    }
    /** Saves two units at a fixed net price and optionally posts or cancels the invoice. */
    private void invoice(boolean sale, String date, String currency, boolean post, boolean cancel) throws SQLException {
        var user = new UserContext(context.currentUser(), store().stringResult("select CompanyId from Warehouse where Code='WH-000001'"));
        var def = DataRegistry.modules().get(sale ? "SalesInvoice" : "PurchaseInvoice");
        try (var module = (TradeDataModule) def.create(user)) {
            module.insert();
            var row = module.currentRow();
            row.set("PersonId", store().selectResult("select Id from Person where Code=:Code", null,
                    new SqlParams().add("Code", sale ? "CUST-ACME" : "SUP-HELIOS")));
            row.set("TradeDate", LocalDate.parse(date));
            row.set("CurrencyId", store().selectResult("select Id from Currency where Code=:Code", null,
                    new SqlParams().add("Code", currency)));
            var line = module.getTable("TradeLine").addNewRow();
            line.set("ProductId", store().stringResult("select Id from Product where Code='000003'"));
            line.set("Quantity", BigDecimal.TWO);
            line.set("UnitPrice", new BigDecimal("777"));
            var id = module.commit(true);
            if (post) {
                module.post();
            }
            if (cancel) {
                assertTrue(module.edit(id));
                try (var reversal = module.createInvoiceCancellation(sale ? "SalesCancellation" : "PurchaseCancellation")) {
                    reversal.commit(true);
                    reversal.post();
                }
            }
        }
    }
    /** Creates the configured view using the test administrator. */
    private SelectView view(String name) {
        return DataRegistry.selectViews().get(name).create(context);
    }
    /** Checks the three independent sums for the sample product taxed at 24 percent. */
    private void totals(DataRow row, String currency, int count) {
        assertEquals(currency, row.get("CurrencyCode"));
        assertEquals(count, ((Number) row.get("DocumentCount")).intValue());
        for (var entry : Map.of("NetAmount", "1554", "TaxAmount", "372.96", "TotalAmount", "1926.96").entrySet()) {
            var expected = new BigDecimal(entry.getValue()).multiply(BigDecimal.valueOf(count));
            assertEquals(0, expected.compareTo(new BigDecimal(row.get(entry.getKey()).toString())), entry.getKey());
        }
    }

    //  ● Summaries
    /** Filters dates before aggregation and keeps months descending and currencies ascending. */
    @Test
    void monthlySales() throws SQLException {
        invoice(true, "2026-01-31", "EUR", true, false);
        invoice(true, "2026-02-01", "USD", true, false);
        invoice(true, "2026-02-01", "EUR", true, false);
        invoice(true, "2026-02-28", "EUR", true, false);
        var sales = assertInstanceOf(InvoiceByMonthView.class, view("SalesByMonth"));
        try (var tbl = sales.execute()) {
            assertEquals(3, tbl.rows().size());
            assertEquals("2026-02", tbl.rows().getFirst().get("YearMonth"));
            totals(tbl.rows().getFirst(), "EUR", 2);
            totals(tbl.rows().get(1), "USD", 1);
            assertEquals("2026-01", tbl.rows().getLast().get("YearMonth"));
            totals(tbl.rows().getLast(), "EUR", 1);
            assertTrue(tbl.rows().stream().allMatch(row -> row.state() == DataRowState.Unchanged));
        }
        try (var tbl = sales.execute(Map.of("FromDate", "2026-02-01", "ToDate", "2026-02-01", "CurrencyCode", "EUR"))) {
            assertEquals(1, tbl.rows().size());
            totals(tbl.rows().getFirst(), "EUR", 1);
        }
        try (var tbl = view("SalesByCustomer").execute(Map.of("TotalAmount", "1926.96"))) {
            assertEquals(2, tbl.rows().size());
        }
        try (var tbl = view("SalesByCustomer").execute(Map.of("TotalAmount", "5780.89"))) {
            assertTrue(tbl.rows().isEmpty());
        }
        try (var tbl = view("SalesByCustomer").execute(Map.of("PartnerCode", "ACME", "PartnerName", "Acme", "TotalAmount", "5780.88"))) {
            assertEquals(1, tbl.rows().size());
            totals(tbl.rows().getFirst(), "EUR", 3);
        }
    }
    /** Excludes drafts, cancelled invoices, reversals and documents from the other family. */
    @Test
    void purchasesAndCancellations() throws SQLException {
        invoice(false, "2026-03-01", "EUR", true, false);
        invoice(false, "2026-03-02", "EUR", false, false);
        invoice(false, "2026-03-03", "EUR", true, true);
        invoice(true, "2026-03-04", "EUR", true, true);
        try (var tbl = view("PurchasesBySupplier").execute(Map.of("CurrencyCode", "EUR", "PartnerCode", "HELIOS"))) {
            assertEquals(1, tbl.rows().size());
            totals(tbl.rows().getFirst(), "EUR", 1);
        }
        try (var tbl = view("PurchasesByMonth").execute()) {
            assertEquals(1, tbl.rows().size());
            assertEquals("2026-03", tbl.rows().getFirst().get("YearMonth"));
            totals(tbl.rows().getFirst(), "EUR", 1);
        }
        try (var tbl = view("SalesByMonth").execute()) {
            assertTrue(tbl.rows().isEmpty());
            assertEquals(6, tbl.columns().size());
        }
    }
}
