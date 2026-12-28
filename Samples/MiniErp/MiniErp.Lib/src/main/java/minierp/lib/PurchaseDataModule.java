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

/** Maintains supplier documents and their purchase prices. */
public abstract class PurchaseDataModule extends TradeDataModule {
    //  ● Pricing
    /** Applies a resolved price without disturbing manual or inherited prices when no price applies. */
    private void setPurchasePrice(DataRow line) throws SQLException {
        var price = resolveCommercialPrice(line, line.get("UnitOfMeasureId"));
        if (price != null && (line.isNull("UnitPrice") || price.compareTo((BigDecimal) line.get("UnitPrice")) != 0)) {
            line.set("UnitPrice", price);
        }
    }
    /** Compares the entered price with the suggestion for the original unit and quantity. */
    private void updateSuggestedPrice(DataRow line, DataTableEvent args) throws SQLException {
        Object oldUnit = line.get("UnitOfMeasureId");
        Object newUnit = oldUnit;
        var oldQuantity = (BigDecimal) line.get("Quantity");
        var newQuantity = oldQuantity;
        for (var change : args.columnChanges()) {
            switch (change.column().name()) {
                case "UnitPrice" -> {
                    return;
                }
                case "UnitOfMeasureId" -> {
                    oldUnit = change.oldValue();
                    newUnit = change.newValue();
                }
                case "Quantity" -> {
                    oldQuantity = (BigDecimal) change.oldValue();
                    newQuantity = (BigDecimal) change.newValue();
                }
            }
        }
        boolean sameQuantity = oldQuantity == null ? newQuantity == null
                : newQuantity != null && oldQuantity.compareTo(newQuantity) == 0;
        if (oldUnit == null || (oldUnit.equals(newUnit) && sameQuantity)) {
            return;
        }
        var suggested = resolveCommercialPrice(line, newUnit, newQuantity == null ? BigDecimal.ZERO : newQuantity);
        var price = (BigDecimal) line.get("UnitPrice");
        if (suggested == null || (price != null && suggested.compareTo(price) == 0)) {
            return;
        }
        if (price != null && price.signum() != 0) {
            var previous = resolveCommercialPrice(line, oldUnit, oldQuantity == null ? BigDecimal.ZERO : oldQuantity);
            if (previous == null || price.compareTo(previous) != 0) {
                return;
            }
        }
        line.set("UnitPrice", suggested);
    }

    //  ● Construction
    /** Creates the base of a purchase document. */
    protected PurchaseDataModule() {
    }

    //  ● Document family
    /** Identifies the purchase family. */
    @Override
    protected final int tradeType() {
        return TradeType.Purchases.value();
    }
    /** Requires a supplier role on the partner. */
    @Override
    protected final String partnerRole() {
        return "SUP";
    }
    /** Returns the partner label for validation messages. */
    @Override
    protected final String partnerTitle() {
        return "supplier";
    }

    //  ● Draft pricing
    /** Updates an automatic price before a direct quantity or unit edit. */
    @Override
    protected void columnChanging(MemTable tbl, DataTableEvent args) throws SQLException {
        super.columnChanging(tbl, args);
        var line = args.row();
        if (!isCommitting() && (state() == DataMode.Insert || state() == DataMode.Edit)
                && "TradeLine".equals(tbl.name()) && args.column() != null
                && ("UnitOfMeasureId".equals(args.column().name()) || "Quantity".equals(args.column().name()))
                && line != null && line.state() != DataRowState.Detached && line.state() != DataRowState.Deleted) {
            updateSuggestedPrice(line, args);
        }
    }
    /** Reprices the affected line or all lines after changes to the purchase context. */
    @Override
    protected void columnChanged(MemTable tbl, DataTableEvent args) throws SQLException {
        super.columnChanged(tbl, args);
        var row = args.row();
        if (isCommitting() || (state() != DataMode.Insert && state() != DataMode.Edit)
                || row == null || row.state() == DataRowState.Detached || row.state() == DataRowState.Deleted) {
            return;
        }
        if (tbl == itemTable() && args.columnChanges().stream().anyMatch(change -> switch (change.column().name()) {
            case "PersonId", "TradeDate", "TradeTypeId", "PriceListTypeId", "CurrencyId" -> true;
            default -> false;
        })) {
            for (var line : getTable("TradeLine").rows()) {
                if (line.state() != DataRowState.Deleted) {
                    setPurchasePrice(line);
                }
            }
        } else if ("TradeLine".equals(tbl.name())) {
            if (args.columnChanges().stream().anyMatch(change -> "ProductId".equals(change.column().name()))) {
                setPurchasePrice(row);
            } else if (args.column() == null) {
                // Atomic edits allow dependent writes only after the row has changed.
                updateSuggestedPrice(row, args);
            }
        }
    }
    /** Supplies a missing or zero price after the product snapshot is available. */
    @Override
    protected void newRowAdded(MemTable tbl, DataTableEvent args) throws SQLException {
        super.newRowAdded(tbl, args);
        var line = args.row();
        if ("TradeLine".equals(tbl.name()) && (state() == DataMode.Insert || state() == DataMode.Edit)
                && !line.isNull("ProductId") && (line.isNull("UnitPrice") || ((BigDecimal) line.get("UnitPrice")).signum() == 0)) {
            setPurchasePrice(line);
        }
    }
}
