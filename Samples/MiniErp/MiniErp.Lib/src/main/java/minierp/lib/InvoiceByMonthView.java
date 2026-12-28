/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package minierp.lib;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.util.Comparator;
import java.util.List;
import java.util.TreeMap;

import tripous.data.*;

/** Groups filtered invoices by calendar month and currency. */
public final class InvoiceByMonthView extends SelectView {
    /** Identifies a single currency within a calendar month. */
    private record Key(YearMonth month, String currency) {
    }

    //  ● Construction
    /** Creates a monthly view for a registered definition. */
    public InvoiceByMonthView() {
    }

    //  ● Results
    /** Accepts a date or a timestamp returned for a database date column. */
    private static YearMonth month(Object value) {
        return switch (value) {
            case LocalDate date -> YearMonth.from(date);
            case LocalDateTime time -> YearMonth.from(time);
            default -> YearMonth.from(LocalDate.parse(value.toString()));
        };
    }
    /** Calculates totals without relying on provider-specific date functions. */
    @Override
    protected DataTable prepareResult(DataTable tblSource) {
        var tblResult = new DataTable();
        tblResult.addColumn(new DataColumn<>("YearMonth", String.class));
        tblResult.addColumn(new DataColumn<>("CurrencyCode", String.class));
        tblResult.addColumn(new DataColumn<>("DocumentCount", Integer.class));
        tblResult.addColumn(new DataColumn<>("NetAmount", BigDecimal.class));
        tblResult.addColumn(new DataColumn<>("TaxAmount", BigDecimal.class));
        tblResult.addColumn(new DataColumn<>("TotalAmount", BigDecimal.class));
        var groups = new TreeMap<Key, DataRow>(Comparator.comparing(Key::month).reversed().thenComparing(Key::currency));
        for (var row : tblSource.rows()) {
            var key = new Key(month(row.get("InvoiceDate")), (String) row.get("CurrencyCode"));
            var total = groups.computeIfAbsent(key, k -> tblResult.newRow(k.month().toString(), k.currency(), 0,
                    BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO));
            total.set("DocumentCount", (Integer) total.get("DocumentCount") + 1);
            for (String field : List.of("NetAmount", "TaxAmount", "TotalAmount")) {
                var value = new BigDecimal(row.get(field).toString());
                total.set(field, ((BigDecimal) total.get(field)).add(value));
            }
        }
        groups.values().forEach(tblResult::addRow);
        tblResult.acceptChanges();
        return tblResult;
    }
}
