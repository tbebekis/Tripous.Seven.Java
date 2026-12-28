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

import minierp.common.TradeType;
import tripous.data.*;

/** Maintains customer documents and their sales prices. */
public abstract class SalesDataModule extends TradeDataModule {
    private boolean addingPriceLine;

    //  ● Pricing
    /** Applies a resolved price without disturbing manual or inherited prices when no price applies. */
    private void applySalesPrice(DataRow line) throws SQLException {
        var price = resolveCommercialPrice(line, line.get("UnitOfMeasureId"));
        if (price != null && (line.isNull("UnitPrice") || price.compareTo((BigDecimal) line.get("UnitPrice")) != 0)) {
            line.set("UnitPrice", price);
        }
    }

    //  ● Construction
    /** Creates the base of a sales document. */
    protected SalesDataModule() {
    }

    //  ● Document family
    /** Identifies the sales family. */
    @Override
    protected final int tradeType() {
        return TradeType.Sales.value();
    }
    /** Requires a customer role on the partner. */
    @Override
    protected final String partnerRole() {
        return "CUS";
    }
    /** Returns the partner label for validation messages. */
    @Override
    protected final String partnerTitle() {
        return "customer";
    }

    //  ● Draft pricing
    /** Reprices the affected line or all lines after changes to the sales context. */
    @Override
    protected void columnChanged(MemTable tbl, DataTableEvent args) throws SQLException {
        super.columnChanged(tbl, args);
        var row = args.row();
        if (addingPriceLine || isCommitting() || (state() != DataMode.Insert && state() != DataMode.Edit)
                || row == null || row.state() == DataRowState.Detached || row.state() == DataRowState.Deleted) {
            return;
        }
        if (tbl == itemTable() && args.columnChanges().stream().anyMatch(change -> switch (change.column().name()) {
            case "PersonId", "TradeDate", "TradeTypeId", "PriceListTypeId", "CurrencyId" -> true;
            default -> false;
        })) {
            for (var line : getTable("TradeLine").rows()) {
                applySalesPrice(line);
            }
        } else if ("TradeLine".equals(tbl.name()) && args.columnChanges().stream().anyMatch(change -> switch (change.column().name()) {
            case "ProductId", "UnitOfMeasureId", "Quantity", "TaxProductGroupId" -> true;
            default -> false;
        })) {
            applySalesPrice(row);
        }
    }
    /** Resolves a missing or zero price only after the new line has its unit and tax group. */
    @Override
    protected void newRowAdded(MemTable tbl, DataTableEvent args) throws SQLException {
        if (!"TradeLine".equals(tbl.name()) || (state() != DataMode.Insert && state() != DataMode.Edit)) {
            super.newRowAdded(tbl, args);
            return;
        }
        addingPriceLine = true;
        try {
            super.newRowAdded(tbl, args);
        } finally {
            addingPriceLine = false;
        }
        var price = (BigDecimal) args.row().get("UnitPrice");
        if (price == null || price.signum() == 0) {
            applySalesPrice(args.row());
        }
    }
}
