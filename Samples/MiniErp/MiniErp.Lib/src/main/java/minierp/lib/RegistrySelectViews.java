/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package minierp.lib;

import minierp.common.TradeStatus;
import tripous.TypeStore;
import tripous.data.*;

/** Registers the independent sales and purchase summaries. */
final class RegistrySelectViews {
    //  ● Construction
    /** Prevents construction of this utility class. */
    private RegistrySelectViews() {
    }

    //  ● Registration
    /** Registers the four summaries without replacing existing definitions. */
    static void registerSelectViews() {
        TypeStore.register(InvoiceByMonthView.class);
        registerInvoiceView("SalesByCustomer", "Sales by Customer", "SalesInvoice", false);
        registerInvoiceView("SalesByMonth", "Sales by Month", "SalesInvoice", true);
        registerInvoiceView("PurchasesBySupplier", "Purchases by Supplier", "PurchaseInvoice", false);
        registerInvoiceView("PurchasesByMonth", "Purchases by Month", "PurchaseInvoice", true);
    }
    /** Groups by partner in SQL or passes filtered invoice rows to the monthly view. */
    private static void registerInvoiceView(String name, String title, String module, boolean byMonth) {
        if (DataRegistry.selectViews().find(name) != null) {
            return;
        }
        // Restore the four decimal places of posted amounts after floating-point summation.
        // Give the aggregate numeric affinity when SQLite compares it with a bound decimal.
        String columns = byMonth
                ? "T.TradeDate as InvoiceDate, C.Code as CurrencyCode, T.NetAmount, T.TaxAmount, T.TotalAmount"
                : """
                  P.Code as PartnerCode, P.Name as PartnerName, C.Code as CurrencyCode,
                  count(*) as DocumentCount, round(sum(T.NetAmount), 4) as NetAmount,
                  round(sum(T.TaxAmount), 4) as TaxAmount,
                  cast(round(sum(T.TotalAmount), 4) as decimal(28, 4)) as TotalAmount
                  """;
        String sql = """
                select %s
                from Trade T
                join DocumentType D on D.Id = T.DocumentTypeId
                join Person P on P.Id = T.PersonId
                join Currency C on C.Id = T.CurrencyId
                where D.ModuleName = '%s' and T.TradeStatusId = %d
                  and (T.IsCancelled is null or T.IsCancelled = 0)
                %s
                """.formatted(columns, module, TradeStatus.Posted.value(), byMonth ? "" : "group by P.Code, P.Name, C.Code");
        var view = DataRegistry.addSelectView(name, sql, title, byMonth ? InvoiceByMonthView.class.getName() : null);
        var select = view.select();
        select.addFilter("CurrencyCode", "CurrencyCode", DataFieldType.String, BoolOp.And, ConditionOp.Equal, "Currency");
        if (byMonth) {
            select.addFilter("FromDate", "InvoiceDate", DataFieldType.Date, BoolOp.And, ConditionOp.GreaterOrEqual, "From date");
            select.addFilter("ToDate", "InvoiceDate", DataFieldType.Date, BoolOp.And, ConditionOp.LessOrEqual, "To date");
        } else {
            // Empty SQLite results cannot infer the types of COUNT and rounded sums.
            select.setColumnType("DocumentCount", DataColumnType.Integer)
                    .setColumnType("NetAmount", DataColumnType.Decimal)
                    .setColumnType("TaxAmount", DataColumnType.Decimal)
                    .setColumnType("TotalAmount", DataColumnType.Decimal);
            select.addFilter("PartnerCode", "PartnerCode", DataFieldType.String, BoolOp.And, ConditionOp.Contains, "Code");
            select.addFilter("PartnerName", "PartnerName", DataFieldType.String, BoolOp.And, ConditionOp.Contains, "Name");
            select.addFilter("TotalAmount", "TotalAmount", DataFieldType.Decimal, BoolOp.And, ConditionOp.GreaterOrEqual, "Minimum total");
        }
    }
}
