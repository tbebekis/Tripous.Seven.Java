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
import java.util.Map;

import org.junit.jupiter.api.Test;
import tripous.data.*;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises invoice views with documents saved and posted through the registry. */
class RegistrySelectViewsTest extends InvoiceViewFixture {
    //  ● Fixture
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
