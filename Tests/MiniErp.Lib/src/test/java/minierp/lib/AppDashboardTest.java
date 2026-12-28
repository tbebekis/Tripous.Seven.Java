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

import minierp.common.TradeStatus;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tripous.data.*;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises the dashboard with an isolated default database. */
class AppDashboardTest extends InvoiceViewFixture {
    private final String previousConnection = DbConfig.defaultConnectionName();
    private List<DataTable> tables = List.of();

    //  ● Fixture
    /** Makes the private SQLite database the default for this dashboard. */
    @BeforeEach
    void useDatabase() {
        DbConfig.setDefaultConnectionName(DataRegistry.modules().get("SalesInvoice").connectionName());
    }
    /** Restores the default connection and releases the results owned by the caller. */
    @AfterEach
    void releaseDashboard() {
        DbConfig.setDefaultConnectionName(previousConnection);
        tables.forEach(DataTable::close);
    }
    /** Checks a unique metric by name and currency. */
    private void metric(String name, String currency, String amount) {
        var rows = tables.getLast().selectRows(row -> name.equals(row.get("Metric")) && currency.equals(row.get("Currency")));
        assertEquals(1, rows.size(), name);
        var actual = (BigDecimal) rows.getFirst().get("Amount");
        assertEquals(0, new BigDecimal(amount).compareTo(actual), name + " " + currency + " was " + actual);
    }

    //  ● Dashboard
    /** Empty activity still produces all six metrics and the expected display order. */
    @Test
    void emptyDashboard() throws SQLException {
        store().execSql("delete from StockBalance");
        tables = new AppDashboard().load();
        assertEquals(List.of("InvoiceTotals", "StockValue", "FinanceBalances", "TopCustomers", "TopSuppliers",
                "StockSnapshot", "Metrics"), tables.stream().map(DataTable::name).toList());
        assertThrows(UnsupportedOperationException.class, tables::clear);
        assertTrue(tables.stream().limit(6).allMatch(tbl -> tbl.rows().isEmpty()));
        var tblMetrics = tables.getLast();
        assertEquals(List.of("Sales", "Purchases", "Stock Value", "Receivables", "Payables", "Cash / Bank"),
                tblMetrics.rows().stream().map(row -> row.get("Metric")).toList());
        for (var row : tblMetrics.rows()) {
            assertEquals(DataRowState.Unchanged, row.state());
            metric((String) row.get("Metric"), "", "0");
        }
    }
    /** Separates signed balances, currencies and actual postings from drafts and reversals. */
    @Test
    void postedInvoices() throws SQLException {
        invoice(true, "2026-04-01", "EUR", true, false);
        invoice(true, "2026-04-02", "USD", true, false);
        invoice(true, "2026-04-03", "EUR", true, true);
        invoice(false, "2026-04-04", "EUR", true, false);
        invoice(false, "2026-04-05", "EUR", false, false);
        store().execSql("""
                insert into FinanceBalance (Id, CurrencyId, CashAccountId, Balance)
                select 'cash', C.Id, A.Id, 11.25 from Currency C cross join CashAccount A where C.Code='EUR' limit 1
                """);
        store().execSql("""
                insert into FinanceBalance (Id, CurrencyId, CompanyBankAccountId, Balance)
                select 'bank', C.Id, A.Id, 2.75 from Currency C cross join CompanyBankAccount A where C.Code='EUR' limit 1
                """);
        tables = new AppDashboard().load();
        assertEquals(3, tables.getFirst().rows().size());
        assertEquals(2, tables.get(3).rows().size());
        assertEquals(1, tables.get(4).rows().size());
        metric("Sales", "EUR", "1926.96");
        metric("Sales", "USD", "1926.96");
        metric("Purchases", "EUR", "1926.96");
        metric("Receivables", "EUR", "1926.96");
        metric("Receivables", "USD", "1926.96");
        metric("Payables", "EUR", "-1926.96");
        metric("Cash / Bank", "EUR", "14");
    }
    /** Places eleven partners in each currency and ties two of them at the cutoff. */
    @Test
    void partnerRankings() throws SQLException {
        store().execSql("""
                with recursive N(I) as (values(1) union all select I+1 from N where I<11)
                insert into Person (Id, Code, Name) select printf('P%02d', I), printf('RANK%02d', I), 'Partner ' || I from N
                """);
        store().execSql("""
                insert into Trade (Id, Code, DocumentTypeId, TradeTypeId, TradeStatusId, PersonId, CurrencyId,
                    TradeDate, CreatedAt, CreatedBy, TotalAmount)
                select D.Code || C.Code || P.Code, C.Code || P.Code, D.Id, D.TradeTypeId, :Status, P.Id, C.Id,
                    '2026-04-01', '2026-04-01 10:00:00', :Owner,
                    max(2, cast(substr(P.Code, 5) as integer)) + case when C.Code='USD' then 100 else 0 end
                from DocumentType D cross join Currency C cross join Person P
                where D.Code in ('SAL-INV', 'PUR-INV') and C.Code in ('EUR', 'USD') and P.Code like 'RANK%'
                """, new SqlParams().add("Status", TradeStatus.Posted.value()).add("Owner", context.currentUser().id()));
        tables = new AppDashboard().load();
        for (var tbl : List.of(tables.get(3), tables.get(4))) {
            assertEquals(20, tbl.rows().size());
            for (int offset : List.of(0, 10)) {
                assertEquals(offset == 0 ? "EUR" : "USD", tbl.rows().get(offset).get("CurrencyCode"));
                assertEquals("RANK11", tbl.rows().get(offset).get("PartnerCode"));
                assertEquals("RANK01", tbl.rows().get(offset + 9).get("PartnerCode"));
            }
        }
    }
    /** Limits the stock snapshot without truncating the warehouse total. */
    @Test
    void stockValue() throws SQLException {
        store().execSql("delete from StockBalance");
        store().execSql("""
                with recursive N(I) as (values(1) union all select I+1 from N where I<21)
                insert into Product (Id, Code, Name, ProductTypeId, PrimaryUnitOfMeasureId)
                select 'SKU' || I, 'SKU' || I, 'Stock item ' || I, 1, (select Id from UnitOfMeasure limit 1) from N
                """);
        store().execSql("""
                insert into StockBalance (Id, ProductId, WarehouseId, PrimaryQuantity, TotalCostAmount)
                select P.Id, P.Id, W.Id, 1, cast(substr(P.Id, 4) as integer)
                from Product P cross join Warehouse W where P.Id like 'SKU%' and W.Code='WH-000001'
                """);
        tables = new AppDashboard().load();
        var rows = tables.get(5).rows();
        assertEquals(20, rows.size());
        assertEquals("SKU21", rows.getFirst().get("ProductCode"));
        assertEquals("SKU2", rows.getLast().get("ProductCode"));
        metric("Stock Value", "", "231");
    }
}
