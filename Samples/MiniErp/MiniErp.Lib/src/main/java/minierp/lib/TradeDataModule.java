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
import java.util.ArrayList;
import java.util.List;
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

    //  ● Trading partners
    /** Requires an active person with the document family's customer or supplier role. */
    private void checkPartner() throws SQLException {
        var params = new SqlParams().add("Id", currentRow().get("PersonId")).add("Role", partnerRole());
        if (store().selectResult("""
                select P.Id from Person P
                join PersonRole R on R.PersonId=P.Id
                join PersonRoleType T on T.Id=R.RoleTypeId
                where P.Id=:Id and P.IsActive<>0 and T.Code=:Role
                """, null, params) == null) {
            throw new IllegalStateException("Select an active " + partnerTitle() + ".");
        }
    }
    /** Copies the selected address within the document column limits or clears an absent address. */
    private static void copyAddress(DataRow row, String prefix, DataRow address) {
        for (String field : List.of("Name", "AddressLine1", "AddressLine2", "City", "Region", "PostalCode", "CountryId")) {
            String name = prefix + field;
            String value = address == null ? null : (String) address.get(field);
            int limit = row.table().findColumn(name).maxLength();
            if (value != null && limit > 0 && value.length() > limit) {
                value = value.substring(0, limit);
            }
            row.set(name, value);
        }
    }
    /** Prefers a dedicated address, then the main address, then the first available address. */
    private void copyPartnerAddresses(DataRow row) throws SQLException {
        try (var tblAddresses = store().select("""
                select Name, AddressLine1, AddressLine2, City, Region, PostalCode, CountryId, AddressTypeId
                from PersonAddress where PersonId=:PersonId
                order by case when IsDefault<>0 then 1 else 0 end desc, Name, Id
                """, new SqlParams().add("PersonId", row.get("PersonId")))) {
            var addresses = tblAddresses.rows();
            DataRow main = null;
            DataRow billing = null;
            DataRow shipping = null;
            for (var address : addresses) {
                int type = ((Number) address.get("AddressTypeId")).intValue();
                if (type == AddressType.Main.value() && main == null) {
                    main = address;
                } else if (type == AddressType.Billing.value() && billing == null) {
                    billing = address;
                } else if (type == AddressType.Shipping.value() && shipping == null) {
                    shipping = address;
                }
            }
            if (main == null && !addresses.isEmpty()) {
                main = addresses.getFirst();
            }
            copyAddress(row, "Billing", billing == null ? main : billing);
            copyAddress(row, "Shipping", shipping == null ? main : shipping);
        }
    }
    /** Refreshes the tax classification and both address snapshots when the partner changes. */
    private void setPartner(DataRow row) throws SQLException {
        row.set("TaxBusinessGroupId", store().selectResult("select TaxBusinessGroupId from Person where Id=:Id",
                null, new SqlParams().add("Id", row.get("PersonId"))));
        copyPartnerAddresses(row);
    }
    /** Collects all missing fields for one address in display order. */
    private void validateAddress(String prefix, List<String> errors) {
        for (String field : List.of("Name", "AddressLine1", "City", "PostalCode", "CountryId")) {
            if (Strings.isBlank((String) currentRow().get(prefix + field))) {
                String label = switch (field) {
                    case "AddressLine1" -> "address line 1";
                    case "PostalCode" -> "postal code";
                    case "CountryId" -> "country";
                    default -> field.toLowerCase(java.util.Locale.ROOT);
                };
                errors.add(prefix + " " + label + " is required.");
            }
        }
    }
    /** Orders, delivery notes and returns also require shipping details. */
    private void validateDocumentAddresses() {
        var errors = new ArrayList<String>();
        validateAddress("Billing", errors);
        switch (moduleDef().name()) {
            case "SalesOrder", "SalesDeliveryNote", "SalesReturn", "PurchaseOrder", "PurchaseDeliveryNote", "PurchaseReturn" ->
                    validateAddress("Shipping", errors);
        }
        if (!errors.isEmpty()) {
            throw new IllegalStateException(String.join(System.lineSeparator(), errors));
        }
    }
    /** Requires a tax classification on the document snapshot. */
    private void validateTaxBusinessGroup() {
        if (Strings.isBlank((String) currentRow().get("TaxBusinessGroupId"))) {
            throw new IllegalStateException("Tax business group is required.");
        }
    }

    //  ● Construction
    /** Creates the base of a commercial document module. */
    protected TradeDataModule() {
    }

    //  ● Document family
    /** Returns the stored trade type shared by the document family. */
    protected abstract int tradeType();
    /** Returns the required partner role code. */
    protected abstract String partnerRole();
    /** Returns the partner name used in validation messages. */
    protected abstract String partnerTitle();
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
    /** Invalidates jurisdiction selections when their source addresses change. */
    @Override
    protected void columnChanged(MemTable tbl, DataTableEvent args) throws SQLException {
        super.columnChanged(tbl, args);
        var row = args.row();
        if (tbl != itemTable() || (state() != DataMode.Insert && state() != DataMode.Edit)
                || row == null || row.state() == DataRowState.Detached || row.state() == DataRowState.Deleted) {
            return;
        }
        for (var change : args.columnChanges()) {
            String field = change.column().name();
            if (field.equals("PersonId")) {
                setPartner(row);
                row.set("DestinationTaxJurisdictionId", null);
            } else if (field.equals("BranchId")) {
                row.set("OriginTaxJurisdictionId", null);
            } else if (field.startsWith("Billing") || field.startsWith("Shipping")) {
                row.set("DestinationTaxJurisdictionId", null);
            }
        }
    }
    /** Checks the document family, addresses, tax group, currency and zero-price policy. */
    @Override
    public void checkCanCommit(boolean reselect) throws SQLException {
        super.checkCanCommit(reselect);
        if (currentRow().isNull("TradeDate")) {
            throw new TripousBusinessException("Enter a document date before saving.");
        }
        if (!Objects.equals(currentRow().get("TradeTypeId"), tradeType())) {
            throw new IllegalStateException("The document has the wrong trade type.");
        }
        validateDocumentAddresses();
        validateTaxBusinessGroup();
        validateCurrency();
        validateZeroUnitPrices();
    }
    /** Assigns consecutive positions to the remaining draft lines. */
    @Override
    protected void committing(boolean reselect) throws SQLException {
        checkPartner();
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
        validateDocumentAddresses();
        validateTaxBusinessGroup();
        throw new UnsupportedOperationException("Commercial document posting is not available yet.");
    }
}
