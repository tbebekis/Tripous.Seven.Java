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
import java.util.Objects;

import minierp.common.TradeType;
import tripous.Strings;
import tripous.data.*;

/** Provides the shared draft lifecycle for sales and purchase documents. */
public abstract class TradeDataModule extends DocumentDataModule {
    //  ● Commercial settings
    /** Selects the configuration group for this document family. */
    private String commercialSettingsGroup() {
        return tradeType() == TradeType.Purchases.value() ? "Purchases" : "Sales";
    }
    /** Requires a currency present in the document database. */
    private void validateCurrency() throws SQLException {
        var params = new SqlParams().add("Id", currentRow().get("CurrencyId"));
        if (store().selectResult("select Id from Currency where Id=:Id", null, params) == null) {
            throw new IllegalStateException("Select a valid currency for the document.");
        }
    }
    /** Checks the family setting once, on the first zero-priced line. */
    private void validateZeroUnitPrices() throws SQLException {
        int position = 0;
        for (var line : getTable("TradeLine").rows()) {
            position++;
            if (line.get("UnitPrice") instanceof BigDecimal price && price.signum() == 0) {
                String name = tradeType() == TradeType.Purchases.value()
                        ? AppSettings.AllowZeroPurchaseUnitPrice : AppSettings.AllowZeroSalesUnitPrice;
                if (!Boolean.parseBoolean(Strings.trim(Config.getValue(name, userContext(), store())))) {
                    throw new IllegalStateException("Line " + position + ": Unit price must be greater than zero.");
                }
                return;
            }
        }
    }

    //  ● Construction
    /** Creates the base of a commercial document module. */
    protected TradeDataModule() {
    }

    //  ● Document family
    /** Returns the stored trade type shared by the document family. */
    protected abstract int tradeType();
    /** Returns the status field shared by sales and purchase documents. */
    @Override
    protected final String statusFieldName() {
        return "TradeStatusId";
    }

    //  ● Draft lifecycle
    /** Applies the family defaults after the document type and draft status are assigned. */
    @Override
    protected void setDefaultValues() throws SQLException {
        super.setDefaultValues();
        currentRow().set("TradeTypeId", tradeType());
        currentRow().set("TradeDate", LocalDate.now());
        AppSettings.applyCommercialDefaults(commercialSettingsGroup(), currentRow(), userContext(), store());
    }
    /** Requires a trading partner and currency before entering commercial lines. */
    @Override
    public boolean canAddDetailLine(MemTable tblDetail) {
        if (!super.canAddDetailLine(tblDetail)) {
            return false;
        }
        var parent = tblDetail.master().currentRow();
        return !"TradeLine".equals(tblDetail.name()) || (!parent.isNull("PersonId") && !parent.isNull("CurrencyId"));
    }
    /** Applies the configured quantity while a new line is still detached. */
    @Override
    protected void newRowAdding(MemTable tbl, DataTableEvent args) throws SQLException {
        super.newRowAdding(tbl, args);
        if ("TradeLine".equals(tbl.name()) && (state() == DataMode.Insert || state() == DataMode.Edit)) {
            String name = commercialSettingsGroup() + ".DefaultQuantity";
            var quantity = AppSettings.commercialQuantity(Config.getValue(name, userContext(), store()));
            if (quantity != null) {
                args.row().set("Quantity", quantity);
            }
        }
    }
    /** Checks the document date, family, currency and zero-price policy before saving. */
    @Override
    public void checkCanCommit(boolean reselect) throws SQLException {
        super.checkCanCommit(reselect);
        if (currentRow().isNull("TradeDate")) {
            throw new TripousBusinessException("Enter a document date before saving.");
        }
        if (!Objects.equals(currentRow().get("TradeTypeId"), tradeType())) {
            throw new IllegalStateException("The document has the wrong trade type.");
        }
        validateCurrency();
        validateZeroUnitPrices();
    }
    /** Assigns consecutive positions to the remaining draft lines. */
    @Override
    protected void committing(boolean reselect) throws SQLException {
        super.committing(reselect);
        int order = 0;
        for (var line : getTable("TradeLine").rows()) {
            line.set("DisplayOrder", ++order);
        }
    }
    /** Prevents final numbering until commercial posting effects are available. */
    @Override
    protected void checkCanPost() throws SQLException {
        super.checkCanPost();
        throw new UnsupportedOperationException("Commercial document posting is not available yet.");
    }
}
