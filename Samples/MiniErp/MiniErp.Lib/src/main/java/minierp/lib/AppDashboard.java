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
import java.util.ArrayList;
import java.util.List;

import minierp.common.TradeStatus;
import minierp.common.TradeType;
import tripous.data.*;

/** Loads the Mini ERP dashboard summaries from the default database. */
public final class AppDashboard extends DashboardBase {
    //  ● Queries
    /** Keeps each result in display order and available for cleanup if a later query fails. */
    private static DataTable addTable(SqlStore store, List<DataTable> tables, String name, String sql) throws SQLException {
        var tbl = store.select(sql);
        tables.add(tbl);
        tbl.setName(name);
        return tbl;
    }
    /** Ranks trading partners separately within each currency, breaking ties by code. */
    private static void addRankedTable(SqlStore store, List<DataTable> tables, String name, String viewName, int limit)
            throws SQLException {
        String sql = DataRegistry.selectViews().get(viewName).select().sqlText();
        addTable(store, tables, name, """
                select Ranked.PartnerCode, Ranked.PartnerName, Ranked.CurrencyCode, Ranked.DocumentCount, Ranked.TotalAmount
                from (
                    select X.*, row_number() over (
                        partition by X.CurrencyCode order by X.TotalAmount desc, X.PartnerCode
                    ) as RankNumber
                    from (%s) X
                ) Ranked
                where Ranked.RankNumber <= %d
                order by Ranked.CurrencyCode, Ranked.RankNumber
                """.formatted(sql, limit));
    }

    //  ● Metrics
    /** Adds one amount per currency or a single zero when there is no activity. */
    private static void addMetric(DataTable tblMetrics, String name, List<DataRow> rows, String amountField) {
        if (rows.isEmpty()) {
            tblMetrics.addRow(name, "", BigDecimal.ZERO);
        }
        for (var row : rows) {
            tblMetrics.addRow(name, row.get("CurrencyCode"), new BigDecimal(row.get(amountField).toString()));
        }
    }
    /** Separates partner balances from cash and bank balances before grouping by currency. */
    private static void addFinanceMetrics(SqlStore store, DataTable tblMetrics) throws SQLException {
        try (var tblFinance = store.select("""
                select X.Metric, X.CurrencyCode, round(sum(X.Balance), 4) as Balance
                from (
                    select case
                        when B.PersonId is not null and B.TradeTypeId = %d then 'Receivables'
                        when B.PersonId is not null and B.TradeTypeId = %d then 'Payables'
                        when B.PersonId is null and (B.CashAccountId is not null or B.CompanyBankAccountId is not null)
                            then 'Cash / Bank'
                        end as Metric, C.Code as CurrencyCode, B.Balance
                    from FinanceBalance B join Currency C on C.Id = B.CurrencyId
                ) X
                where X.Metric is not null
                group by X.Metric, X.CurrencyCode
                order by X.CurrencyCode
                """.formatted(TradeType.Sales.value(), TradeType.Purchases.value()))) {
            for (String name : List.of("Receivables", "Payables", "Cash / Bank")) {
                addMetric(tblMetrics, name, tblFinance.selectRows("Metric", name), "Balance");
            }
        }
    }

    //  ● Construction
    /** Creates a dashboard for the current host. */
    public AppDashboard() {
    }

    //  ● Dashboard data
    /** Returns the seven dashboard tables in display order. The caller closes the tables. */
    @Override
    public List<DataTable> load() throws SQLException {
        var store = SqlStores.createDefaultSqlStore();
        var tables = new ArrayList<DataTable>();
        try {
            var tblInvoices = addTable(store, tables, "InvoiceTotals", """
                    select D.ModuleName as DocumentType, C.Code as CurrencyCode,
                        count(*) as DocumentCount, round(sum(T.TotalAmount), 4) as TotalAmount
                    from Trade T
                    join DocumentType D on D.Id = T.DocumentTypeId
                    join Currency C on C.Id = T.CurrencyId
                    where D.ModuleName in ('SalesInvoice', 'PurchaseInvoice')
                        and T.TradeStatusId = %d and (T.IsCancelled is null or T.IsCancelled = 0)
                    group by D.ModuleName, C.Code
                    order by D.ModuleName, C.Code
                    """.formatted(TradeStatus.Posted.value()));
            var tblStock = addTable(store, tables, "StockValue", """
                    select W.Code as WarehouseCode, W.Name as WarehouseName,
                        round(sum(B.TotalCostAmount), 4) as StockValue
                    from StockBalance B
                    join Warehouse W on W.Id = B.WarehouseId
                    group by W.Code, W.Name
                    order by W.Code
                    """);
            addTable(store, tables, "FinanceBalances", """
                    select B.TradeTypeId, C.Code as CurrencyCode, round(sum(B.Balance), 4) as Balance
                    from FinanceBalance B
                    join Currency C on C.Id = B.CurrencyId
                    group by B.TradeTypeId, C.Code
                    order by B.TradeTypeId, C.Code
                    """);
            addRankedTable(store, tables, "TopCustomers", "SalesByCustomer", 10);
            addRankedTable(store, tables, "TopSuppliers", "PurchasesBySupplier", 10);
            var provider = Db.getDefaultConnectionInfo().getSqlProvider();
            addTable(store, tables, "StockSnapshot", provider.applyRowLimit("""
                    select P.Code as ProductCode, P.Name as ProductName, W.Code as WarehouseCode,
                        W.Name as WarehouseName, B.PrimaryQuantity, B.TotalCostAmount
                    from StockBalance B
                    join Product P on P.Id = B.ProductId
                    join Warehouse W on W.Id = B.WarehouseId
                    order by B.TotalCostAmount desc, P.Code, W.Code
                    """, 20));

            var tblMetrics = new DataTable();
            tables.add(tblMetrics);
            tblMetrics.setName("Metrics");
            tblMetrics.addColumn(new DataColumn<>("Metric", String.class));
            tblMetrics.addColumn(new DataColumn<>("Currency", String.class));
            tblMetrics.addColumn(new DataColumn<>("Amount", BigDecimal.class));
            addMetric(tblMetrics, "Sales", tblInvoices.selectRows("DocumentType", "SalesInvoice"), "TotalAmount");
            addMetric(tblMetrics, "Purchases", tblInvoices.selectRows("DocumentType", "PurchaseInvoice"), "TotalAmount");
            var stockValue = tblStock.rows().stream().map(row -> new BigDecimal(row.get("StockValue").toString()))
                    .reduce(BigDecimal.ZERO, BigDecimal::add);
            tblMetrics.addRow("Stock Value", "", stockValue);
            addFinanceMetrics(store, tblMetrics);
            tblMetrics.acceptChanges();
            return List.copyOf(tables);
        } catch (SQLException | RuntimeException | Error failure) {
            for (var tbl : tables) {
                try {
                    tbl.close();
                } catch (RuntimeException closeFailure) {
                    failure.addSuppressed(closeFailure);
                }
            }
            throw failure;
        }
    }
}
