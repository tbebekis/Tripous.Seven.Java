/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package minierp.lib;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Objects;

import minierp.common.*;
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

    //  ● Products and commercial units
    /** Rounds commercial amounts to four decimal places, away from zero at a midpoint. */
    protected static BigDecimal roundAmount(BigDecimal value) {
        return value.setScale(4, RoundingMode.HALF_UP);
    }
    /** Copies the current product details while preserving a customized line name on save. */
    private void setProductSnapshot(DataRow line, boolean replaceName) throws SQLException {
        var product = store().selectResults("""
                select Code, Name, TaxProductGroupId from Product where Id=:Id and IsActive<>0
                """, new SqlParams().add("Id", line.get("ProductId")));
        if (product == null) {
            throw new IllegalStateException("Select an active product for each new or changed order line.");
        }
        line.set("ProductCode", product.get("Code"));
        if (replaceName || line.isNull("ProductName")) {
            line.set("ProductName", product.get("Name"));
        }
        line.set("TaxProductGroupId", product.get("TaxProductGroupId"));
    }
    /** Resolves an explicit unit, the active family default or the product's primary unit. */
    protected DataRow loadCommercialUnit(DataRow line, Object unitId) throws SQLException {
        String field = tradeType() == TradeType.Purchases.value() ? "PurchaseUnitOfMeasureId" : "SalesUnitOfMeasureId";
        return store().selectResults("""
                select U.Id, U.Name, P.PrimaryUnitOfMeasureId, PU.Ratio
                from Product P
                left join ProductUnitOfMeasure D on D.ProductId=P.Id and D.UnitId=P.%s
                    and D.IsActive<>0 and D.Ratio>0
                join UnitOfMeasure U on U.Id=coalesce(:Unit, D.UnitId, P.PrimaryUnitOfMeasureId)
                left join ProductUnitOfMeasure PU on PU.ProductId=P.Id and PU.UnitId=U.Id
                where P.Id=:Product
                """.formatted(field), new SqlParams().add("Product", line.get("ProductId")).add("Unit", unitId));
    }
    /** Returns the number of primary units per commercial unit, or zero for an unavailable conversion. */
    protected static BigDecimal getCommercialUnitRatio(DataRow unit) {
        if (unit == null) {
            return BigDecimal.ZERO;
        }
        if (unit.get("Id").equals(unit.get("PrimaryUnitOfMeasureId"))) {
            return BigDecimal.ONE;
        }
        return unit.isNull("Ratio") ? BigDecimal.ZERO : new BigDecimal(unit.get("Ratio").toString());
    }
    /** Resets carried-over prices and units on product changes and keeps source document snapshots. */
    private void refreshCommercialUnit(DataRow line, boolean productChanged) throws SQLException {
        if (isCommitting() || !line.isNull("SourceTradeLineId")) {
            return;
        }
        if (productChanged && !line.isNull("UnitOfMeasureId")) {
            line.set("UnitPrice", BigDecimal.ZERO);
        }
        Object requested = productChanged ? null : line.get("UnitOfMeasureId");
        var unit = line.isNull("ProductId") ? null : loadCommercialUnit(line, requested);
        if (requested == null) {
            line.set("UnitOfMeasureId", unit == null ? null : unit.get("Id"));
        }
        line.set("UnitOfMeasureName", unit == null ? null : unit.get("Name"));
        var ratio = unit == null ? BigDecimal.ONE : getCommercialUnitRatio(unit);
        line.set("UnitRatio", ratio);
        var quantity = line.isNull("Quantity") ? BigDecimal.ZERO : (BigDecimal) line.get("Quantity");
        line.set("PrimaryUnitQuantity", unit == null ? BigDecimal.ZERO : roundAmount(quantity.multiply(ratio)));
    }
    /** Validates independent units and restores missing conversion details from transformed lines. */
    private BigDecimal resolveCommercialUnit(DataRow line, int position, boolean saving) throws SQLException {
        if (!line.isNull("SourceTradeLineId")) {
            if (saving && line.isNull("UnitOfMeasureId")) {
                var source = store().selectResults("""
                        select UnitOfMeasureId, UnitOfMeasureName, UnitRatio from TradeLine where Id=:Id
                        """, new SqlParams().add("Id", line.get("SourceTradeLineId")));
                if (source != null) {
                    line.set("UnitOfMeasureId", source.get("UnitOfMeasureId"));
                    line.set("UnitOfMeasureName", source.get("UnitOfMeasureName"));
                    line.set("UnitRatio", source.isNull("UnitRatio") ? null : new BigDecimal(source.get("UnitRatio").toString()));
                }
            }
            var ratio = (BigDecimal) line.get("UnitRatio");
            if (line.isNull("UnitOfMeasureId") || ratio == null || ratio.signum() <= 0) {
                throw new IllegalStateException("Line " + position + ": Select an applicable unit of measure from the source line with a positive conversion ratio.");
            }
            return ratio;
        }
        var unit = loadCommercialUnit(line, line.get("UnitOfMeasureId"));
        var ratio = getCommercialUnitRatio(unit);
        if ((!saving && line.isNull("UnitOfMeasureId")) || ratio.signum() <= 0) {
            throw new IllegalStateException("Line " + position + ": Select an applicable unit of measure.");
        }
        if (saving) {
            line.set("UnitOfMeasureId", unit.get("Id"));
            line.set("UnitOfMeasureName", unit.get("Name"));
            line.set("UnitRatio", ratio);
        }
        return ratio;
    }
    /** Checks commercial quantities and stores the primary quantity at the resolved ratio. */
    private void prepareCommercialLines(boolean saving) throws SQLException {
        int position = 0;
        for (var line : getTable("TradeLine").rows()) {
            position++;
            var quantity = (BigDecimal) line.get("Quantity");
            var price = (BigDecimal) line.get("UnitPrice");
            if (quantity == null || quantity.signum() <= 0 || price == null || price.signum() < 0) {
                throw new IllegalStateException("Line " + position + ": A positive quantity and a nonnegative unit price are required.");
            }
            if (Strings.isBlank((String) line.get("ProductId"))) {
                throw new IllegalStateException("Line " + position + ": Select a product.");
            }
            var ratio = resolveCommercialUnit(line, position, saving);
            if (saving) {
                line.set("PrimaryUnitQuantity", roundAmount(quantity.multiply(ratio)));
            }
        }
    }

    //  ● Price resolution
    /** Creates the configured tax resolver for the current trade family. */
    private ITaxResolver createTaxResolver() throws SQLException {
        return AppSettings.createResolver(commercialSettingsGroup() + ".TaxResolverClassName", ITaxResolver.class, userContext(), store());
    }
    /** Resolves the tax context from the branch and the shipping or billing snapshot. */
    private TaxResolveArgs createTaxContext() throws SQLException {
        var row = currentRow();
        var branch = store().selectResults("select CountryId, PostalCode from CompanyBranch where Id=:Id",
                new SqlParams().add("Id", row.get("BranchId")));
        var origin = new PersonAddress();
        if (branch != null) {
            origin.setCountryId((String) branch.get("CountryId"));
            origin.setPostalCode((String) branch.get("PostalCode"));
        }
        String prefix = row.isNull("ShippingCountryId") ? "Billing" : "Shipping";
        var destination = new PersonAddress();
        destination.setCountryId((String) row.get(prefix + "CountryId"));
        destination.setRegion((String) row.get(prefix + "Region"));
        destination.setPostalCode((String) row.get(prefix + "PostalCode"));
        var args = new TaxResolveArgs();
        args.setTradeId((String) row.get("Id"));
        args.setDocumentTypeId((String) row.get("DocumentTypeId"));
        args.setTradeType(TradeType.fromValue(tradeType()));
        args.setTradeDate(tradeDate().atStartOfDay());
        args.setPersonId((String) row.get("PersonId"));
        args.setTaxBusinessGroupId((String) row.get("TaxBusinessGroupId"));
        args.setOriginTaxJurisdictionId((String) row.get("OriginTaxJurisdictionId"));
        args.setDestinationTaxJurisdictionId((String) row.get("DestinationTaxJurisdictionId"));
        args.setOriginAddress(origin);
        args.setDestinationAddress(destination);
        return args;
    }
    /** Uses today when a draft has no trade date yet. */
    private LocalDate tradeDate() {
        return currentRow().isNull("TradeDate") ? LocalDate.now() : (LocalDate) currentRow().get("TradeDate");
    }
    /** Removes included tax using the selected product and current document addresses. */
    protected BigDecimal getTaxExclusiveUnitPrice(DataRow line, BigDecimal price) throws SQLException {
        if (price.signum() == 0) {
            return BigDecimal.ZERO;
        }
        var args = createTaxContext();
        args.setTradeLineId((String) line.get("Id"));
        args.setProductId((String) line.get("ProductId"));
        args.setTaxProductGroupId((String) line.get("TaxProductGroupId"));
        args.setTaxableAmount(price);
        var percent = createTaxResolver().resolve(args).taxPercent();
        return percent.signum() == 0 ? price : price.divide(BigDecimal.ONE.add(percent.movePointLeft(2)), 4, RoundingMode.HALF_UP);
    }
    /** Resolves the price at the current quantity. */
    protected BigDecimal resolveCommercialPrice(DataRow line, Object unitId) throws SQLException {
        return resolveCommercialPrice(line, unitId, null);
    }
    /** Resolves a proposed quantity or unit while leaving transformed prices untouched. */
    protected BigDecimal resolveCommercialPrice(DataRow line, Object unitId, BigDecimal quantity) throws SQLException {
        var row = currentRow();
        if (row == null || !line.isNull("SourceTradeLineId") || line.isNull("ProductId")) {
            return null;
        }
        var unit = loadCommercialUnit(line, unitId);
        var args = new PriceResolveArgs();
        args.setTradeType(TradeType.fromValue(tradeType()));
        args.setPriceListTypeId((String) row.get("PriceListTypeId"));
        args.setCurrencyId((String) row.get("CurrencyId"));
        args.setPersonId((String) row.get("PersonId"));
        args.setProductId((String) line.get("ProductId"));
        args.setUnitOfMeasureId((String) (unit == null ? unitId : unit.get("Id")));
        args.setUnitRatio(getCommercialUnitRatio(unit));
        args.setQuantity(quantity != null ? quantity : line.isNull("Quantity") ? BigDecimal.ZERO : (BigDecimal) line.get("Quantity"));
        args.setTradeDate(tradeDate().atStartOfDay());
        var resolver = AppSettings.createResolver(commercialSettingsGroup() + ".PriceResolverClassName",
                IPriceResolver.class, userContext(), store());
        var result = resolver.resolve(args);
        if (!result.isFound()) {
            return null;
        }
        return result.isTaxIncluded() ? getTaxExclusiveUnitPrice(line, result.unitPrice()) : roundAmount(result.unitPrice());
    }
    /** Restored modified rows can carry the submitted product in both versions. */
    private static boolean productChanged(DataRow line) {
        return line.state() == DataRowState.Added
                || !Objects.equals(line.get("ProductId"), line.getOriginal(line.table().findColumn("ProductId")));
    }
    /** Recovers direct JSON product edits without replacing explicitly changed units or prices. */
    private void prepareRestoredProductChanges() throws SQLException {
        var lines = getTable("TradeLine").rows().stream()
                .filter(line -> line.state() == DataRowState.Modified && line.isNull("SourceTradeLineId") && !productChanged(line))
                .toList();
        if (lines.isEmpty()) {
            return;
        }
        try (var tblStored = store().select("""
                select Id, ProductId, ProductCode, UnitOfMeasureId, UnitPrice from TradeLine where TradeId=:Id
                """, new SqlParams().add("Id", id()))) {
            var stored = new HashMap<Object, DataRow>();
            for (var row : tblStored.rows()) {
                stored.put(row.get("Id"), row);
            }
            for (var line : lines) {
                var previous = stored.get(line.get("Id"));
                if (previous == null || Objects.equals(line.get("ProductId"), previous.get("ProductId"))
                        || !Objects.equals(line.get("ProductCode"), previous.get("ProductCode"))) {
                    continue;
                }
                var price = (BigDecimal) line.get("UnitPrice");
                boolean manual = price != null && price.compareTo(new BigDecimal(previous.get("UnitPrice").toString())) != 0;
                if (line.isNull("UnitOfMeasureId") || Objects.equals(line.get("UnitOfMeasureId"), previous.get("UnitOfMeasureId"))) {
                    refreshCommercialUnit(line, true);
                }
                setProductSnapshot(line, true);
                var resolved = manual ? price : resolveCommercialPrice(line, line.get("UnitOfMeasureId"));
                line.set("UnitPrice", resolved == null ? BigDecimal.ZERO : resolved);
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
    /** Initializes a prefilled independent line without overwriting an explicit unit. */
    @Override
    protected void newRowAdded(MemTable tbl, DataTableEvent args) throws SQLException {
        super.newRowAdded(tbl, args);
        var line = args.row();
        if ("TradeLine".equals(tbl.name()) && (state() == DataMode.Insert || state() == DataMode.Edit)
                && !line.isNull("ProductId") && line.isNull("SourceTradeLineId")) {
            refreshCommercialUnit(line, false);
            line.set("TaxProductGroupId", store().selectResult("select TaxProductGroupId from Product where Id=:Id",
                    null, new SqlParams().add("Id", line.get("ProductId"))));
        }
    }
    /** Refreshes product snapshots and invalidates jurisdictions after address changes. */
    @Override
    protected void columnChanged(MemTable tbl, DataTableEvent args) throws SQLException {
        super.columnChanged(tbl, args);
        var row = args.row();
        if ((state() != DataMode.Insert && state() != DataMode.Edit)
                || row == null || row.state() == DataRowState.Detached || row.state() == DataRowState.Deleted) {
            return;
        }
        if (tbl == getTable("TradeLine")) {
            if (args.columnChanges().stream().anyMatch(change -> change.column().name().equals("ProductId"))) {
                refreshCommercialUnit(row, true);
                if (row.isNull("ProductId")) {
                    row.set("ProductCode", null);
                    row.set("ProductName", null);
                    row.set("TaxProductGroupId", null);
                } else {
                    setProductSnapshot(row, true);
                }
            } else if (!row.isNull("UnitOfMeasureId") && args.columnChanges().stream()
                    .anyMatch(change -> change.column().name().equals("UnitOfMeasureId"))) {
                refreshCommercialUnit(row, false);
            }
            return;
        }
        if (tbl != itemTable()) {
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
        prepareRestoredProductChanges();
        validateZeroUnitPrices();
    }
    /** Assigns consecutive positions to the remaining draft lines. */
    @Override
    protected void committing(boolean reselect) throws SQLException {
        checkPartner();
        super.committing(reselect);
        prepareCommercialLines(true);
        int order = 0;
        for (var line : getTable("TradeLine").rows()) {
            if (line.isNull("SourceTradeLineId") && productChanged(line)) {
                setProductSnapshot(line, false);
            }
            line.set("DisplayOrder", ++order);
        }
    }
    /** Prevents final numbering until commercial posting effects are available. */
    @Override
    protected void checkCanPost() throws SQLException {
        super.checkCanPost();
        prepareCommercialLines(false);
        validateDocumentAddresses();
        validateTaxBusinessGroup();
        throw new UnsupportedOperationException("Commercial document posting is not available yet.");
    }
}
