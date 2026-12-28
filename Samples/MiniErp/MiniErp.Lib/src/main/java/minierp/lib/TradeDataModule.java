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
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.UUID;
import java.util.function.Consumer;

import minierp.common.*;
import tripous.Strings;
import tripous.Sys;
import tripous.TripousRuntimeException;
import tripous.data.*;

/** Provides the shared draft lifecycle for sales and purchase documents. */
public abstract class TradeDataModule extends DocumentDataModule {
    private final Consumer<DataTableEvent> lineListener = this::linesChanged;
    private MemTable tblLines;
    private boolean calculatingAmounts;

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
    /** Gives an explicit line warehouse precedence over the header default. */
    private String warehouseId(DataRow line) {
        return (String) (line.isNull("WarehouseId") ? currentRow().get("WarehouseId") : line.get("WarehouseId"));
    }
    /** Checks quantities and captures the effective warehouse and primary quantity when saving. */
    private void prepareCommercialLines(boolean saving) throws SQLException {
        boolean movesStock = isStockDocument() && store().selectResult("""
                select Id from DocumentType where Id=:Id and AffectsStock<>0 and StockDirection<>0
                """, null, new SqlParams().add("Id", currentRow().get("DocumentTypeId"))) != null;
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
            if (movesStock) {
                String warehouse = warehouseId(line);
                if (store().selectResult("select Id from Warehouse where Id=:Id and IsActive<>0", null,
                        new SqlParams().add("Id", warehouse)) == null) {
                    throw new IllegalStateException("Line " + position + ": Select an active warehouse for the stock movement.");
                }
                if (saving) {
                    line.set("WarehouseId", warehouse);
                }
            }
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

    //  ● Commercial taxes
    /** Requires a product classification even for a fully discounted line. */
    private static void validateTax(DataRow line, TaxResolveArgs args, TaxResult result) {
        String label = "Line " + line.get("DisplayOrder") + ": ";
        if (Strings.isBlank(args.taxProductGroupId())) {
            throw new IllegalStateException(label + "Tax product group is required.");
        }
        if (args.taxableAmount().signum() == 0) {
            return;
        }
        if (Strings.isBlank(result.originTaxJurisdictionId()) || Strings.isBlank(result.destinationTaxJurisdictionId())) {
            throw new IllegalStateException(label + "Origin and destination tax jurisdictions are required.");
        }
        if (result.components().isEmpty()) {
            throw new IllegalStateException(label + "No applicable tax rule was found.");
        }
    }
    /** Stores a component against its actual owner independently of the selected line. */
    private static void addTaxComponent(MemTable tbl, DataRow line, TaxComponent component) {
        var row = tbl.newRow();
        row.set("Id", MemTable.genId());
        row.set("TradeLineId", line.get("Id"));
        row.set("TaxRuleId", component.taxRuleId());
        row.set("TaxRateId", component.taxRateId());
        row.set("TaxJurisdictionId", component.taxJurisdictionId());
        row.set("TaxClauseId", Strings.isBlank(component.taxClauseId()) ? null : component.taxClauseId());
        row.set("SequenceNo", component.sequenceNo());
        row.set("TaxCalculationTypeId", component.taxCalculationType().value());
        row.set("TaxRatePercent", component.taxRatePercent());
        row.set("TaxableAmount", component.taxableAmount());
        row.set("TaxAmount", component.taxAmount());
        row.set("IsExempt", component.isExempt() ? 1 : 0);
        row.set("IsReverseCharge", component.isReverseCharge() ? 1 : 0);
        row.set("TaxClauseText", component.taxClauseText());
        tbl.addRow(row);
    }
    /** Replaces the document summary in first-rule order. */
    private void saveTaxSummary(Iterable<List<TaxComponent>> groups) {
        var tblTax = getTable("TradeTax");
        tblTax.clearRows();
        for (var group : groups) {
            var first = group.getFirst();
            var taxable = roundAmount(group.stream().map(TaxComponent::taxableAmount).reduce(BigDecimal.ZERO, BigDecimal::add));
            var tax = roundAmount(group.stream().map(TaxComponent::taxAmount).reduce(BigDecimal.ZERO, BigDecimal::add));
            var row = tblTax.newRow();
            row.set("TradeId", currentRow().get("Id"));
            row.set("TaxRuleId", first.taxRuleId());
            row.set("TaxRateId", first.taxRateId());
            row.set("TaxRatePercent", first.taxRatePercent());
            row.set("TaxableAmount", taxable);
            row.set("TaxAmount", tax);
            row.set("TotalAmount", taxable.add(tax));
            tblTax.addRow(row);
        }
    }
    /** Rebuilds both snapshot tables only after all commercial lines have passed validation. */
    private void saveTaxBreakdown(LinkedHashMap<DataRow, TaxResult> results) {
        var tblLineTax = getTable("TradeLineTax");
        var groups = new LinkedHashMap<String, List<TaxComponent>>();
        // Suppress automatic inheritance of the selected master's key while adding explicit line keys.
        tblLineTax.beginDataLoad();
        try {
            tblLineTax.clearRows();
            for (var entry : results.entrySet()) {
                for (var component : entry.getValue().components()) {
                    addTaxComponent(tblLineTax, entry.getKey(), component);
                    groups.computeIfAbsent(component.taxRuleId().toUpperCase(Locale.ROOT), key -> new ArrayList<>()).add(component);
                }
            }
        } finally {
            tblLineTax.endDataLoad();
        }
        for (var result : results.values()) {
            if (!Strings.isBlank(result.originTaxJurisdictionId()) && !Strings.isBlank(result.destinationTaxJurisdictionId())) {
                currentRow().set("OriginTaxJurisdictionId", result.originTaxJurisdictionId());
                currentRow().set("DestinationTaxJurisdictionId", result.destinationTaxJurisdictionId());
                break;
            }
        }
        saveTaxSummary(groups.values());
    }
    /** Calculates taxes after both discounts without rebuilding snapshots during preview. */
    private BigDecimal calculateTaxes(List<DataRow> lines, boolean saveTaxes) throws SQLException {
        var args = createTaxContext();
        var resolver = createTaxResolver();
        var results = new LinkedHashMap<DataRow, TaxResult>();
        var total = BigDecimal.ZERO;
        for (var line : lines) {
            args.setTradeLineId((String) line.get("Id"));
            args.setProductId((String) line.get("ProductId"));
            args.setTaxProductGroupId((String) line.get("TaxProductGroupId"));
            args.setTaxableAmount(roundAmount(amount(line, "NetAmount").subtract(amount(line, "DocumentDiscountAmount"))));
            var result = resolver.resolve(args);
            if (saveTaxes) {
                validateTax(line, args, result);
                results.put(line, result);
            }
            setAmount(line, "TaxPercent", result.taxPercent());
            setAmount(line, "TaxAmount", result.taxAmount());
            setAmount(line, "TotalAmount", roundAmount(args.taxableAmount().add(result.taxAmount())));
            line.set("IsTaxExempt", result.isExempt() ? 1 : 0);
            line.set("IsReverseCharge", result.isReverseCharge() ? 1 : 0);
            total = total.add(result.taxAmount());
        }
        if (saveTaxes) {
            saveTaxBreakdown(results);
        }
        return roundAmount(total);
    }

    //  ● Commercial amounts
    /** Treats an incomplete numeric input as zero during editing. */
    private static BigDecimal amount(DataRow row, String field) {
        return row.get(field) instanceof BigDecimal value ? value : BigDecimal.ZERO;
    }
    /** Compares decimal values independently of their scale. */
    private static boolean sameAmount(DataRow row, String field, BigDecimal value) {
        return row.get(field) instanceof BigDecimal stored && stored.compareTo(value) == 0;
    }
    /** Avoids redundant changes and notifications for calculated fields. */
    private static void setAmount(DataRow row, String field, BigDecimal value) {
        if (!sameAmount(row, field, value)) {
            row.set(field, value);
        }
    }
    /** Uses the edited discount field, retaining an exact amount while its base is unchanged. */
    private static BigDecimal calculateDiscount(DataRow row, BigDecimal base, boolean useAmount) {
        var eligible = base.max(BigDecimal.ZERO);
        BigDecimal percent;
        BigDecimal discount;
        if (useAmount) {
            discount = amount(row, "DiscountAmount").max(BigDecimal.ZERO).min(eligible);
            percent = eligible.signum() == 0 ? BigDecimal.ZERO
                    : discount.movePointRight(2).divide(eligible, 4, RoundingMode.HALF_UP);
        } else {
            percent = amount(row, "DiscountPercent").max(BigDecimal.ZERO).min(BigDecimal.valueOf(100));
            discount = roundAmount(eligible.multiply(percent).movePointLeft(2));
        }
        setAmount(row, "DiscountPercent", percent);
        setAmount(row, "DiscountAmount", discount);
        return discount;
    }
    /** Allocates only to positive lines and leaves the rounding remainder on the last eligible line. */
    private static void allocateDocumentDiscount(List<DataRow> lines, BigDecimal discount) {
        var base = BigDecimal.ZERO;
        for (var line : lines) {
            base = base.add(amount(line, "NetAmount").max(BigDecimal.ZERO));
        }
        var eligible = base;
        var remaining = discount;
        for (var line : lines) {
            var net = amount(line, "NetAmount");
            var share = BigDecimal.ZERO;
            if (net.signum() > 0 && remaining.signum() > 0) {
                share = net.compareTo(eligible) == 0 ? remaining
                        : discount.multiply(net).divide(base, 4, RoundingMode.HALF_UP).min(remaining);
                eligible = eligible.subtract(net);
                remaining = remaining.subtract(share);
            }
            setAmount(line, "DocumentDiscountAmount", share);
        }
    }
    /** Recalculates line values, document shares and the net amount including charges. */
    final void recalculateAmounts(DataRow changedRow, String changedField, boolean saveTaxes) throws SQLException {
        var header = currentRow();
        if (calculatingAmounts || header == null) {
            return;
        }
        calculatingAmounts = true;
        try {
            var lines = tblLines.rows();
            boolean discountEdited = "DiscountPercent".equals(changedField) || "DiscountAmount".equals(changedField);
            var subtotal = BigDecimal.ZERO;
            for (var line : lines) {
                var quantity = amount(line, "Quantity");
                var gross = roundAmount(quantity.multiply(amount(line, "UnitPrice")));
                boolean useAmount = line == changedRow && discountEdited ? "DiscountAmount".equals(changedField)
                        : sameAmount(line, "GrossAmount", gross) && !line.isNull("DiscountAmount");
                var net = gross.subtract(calculateDiscount(line, gross, useAmount));
                setAmount(line, "GrossAmount", gross);
                setAmount(line, "NetAmount", net);
                setAmount(line, "NetUnitPrice", quantity.signum() == 0 ? BigDecimal.ZERO
                        : net.divide(quantity, 4, RoundingMode.HALF_UP));
                subtotal = subtotal.add(net);
            }
            subtotal = roundAmount(subtotal);
            boolean useAmount = header == changedRow && discountEdited ? "DiscountAmount".equals(changedField)
                    : sameAmount(header, "LinesAmount", subtotal) && !header.isNull("DiscountAmount");
            var discount = calculateDiscount(header, subtotal, useAmount);
            allocateDocumentDiscount(lines, discount);
            setAmount(header, "LinesAmount", subtotal);
            var net = roundAmount(subtotal.subtract(discount).add(amount(header, "ChargesAmount")));
            setAmount(header, "NetAmount", net);
            var tax = calculateTaxes(lines, saveTaxes);
            setAmount(header, "TaxAmount", tax);
            setAmount(header, "TotalAmount", roundAmount(net.add(tax)));
        } finally {
            calculatingAmounts = false;
        }
    }
    /** Redistributes the discount after draft lines are removed. */
    private void linesChanged(DataTableEvent args) {
        if ((state() == DataMode.Insert || state() == DataMode.Edit)
                && (args.kind() == DataTableEvent.Kind.RowRemoved || args.kind() == DataTableEvent.Kind.RowsCleared)) {
            try {
                recalculateAmounts(null, null, false);
            } catch (SQLException failure) {
                throw new TripousRuntimeException(failure);
            }
        }
    }

    //  ● Stock valuation
    /** Values incoming purchases after both discounts and other movements at the current average cost. */
    private void postStockMovement(SqlTransactionContext transaction, String code, int direction, DataRow line)
            throws SQLException {
        String warehouseId = warehouseId(line);
        var warehouse = lockRow(transaction, "Warehouse", warehouseId);
        if (warehouse == null || !Sys.toBoolean(warehouse.get("IsActive"))) {
            throw new IllegalStateException("The selected stock warehouse is unavailable.");
        }
        var balance = lockStockBalance(transaction, line.get("ProductId"), warehouseId);
        var quantity = amount(line, "PrimaryUnitQuantity");
        if (quantity.signum() <= 0 || line.isNull("UnitOfMeasureId")) {
            throw new IllegalStateException("A valid unit and positive quantity are required for stock movement.");
        }
        BigDecimal unitCost;
        BigDecimal cost;
        if (tradeType() == TradeType.Purchases.value() && direction > 0) {
            cost = roundAmount(amount(line, "NetAmount").subtract(amount(line, "DocumentDiscountAmount")));
            if (cost.signum() < 0) {
                throw new IllegalStateException("Net stock cost cannot be negative.");
            }
            unitCost = cost.divide(quantity, 4, RoundingMode.HALF_UP);
        } else {
            unitCost = balance == null ? BigDecimal.ZERO : new BigDecimal(balance.get("AverageUnitCost").toString());
            cost = roundAmount(quantity.multiply(unitCost));
        }
        applyStockMovement(transaction, code, line, warehouse, balance, direction, quantity, unitCost, cost,
                (LocalDate) currentRow().get("TradeDate"));
    }

    //  ● Financial movements
    /** Locks the partner and updates the balance in the document currency. */
    private void postFinanceMovement(SqlTransactionContext transaction, String code, int direction) throws SQLException {
        var row = currentRow();
        var value = roundAmount(amount(row, "TotalAmount"));
        if (value.signum() <= 0 || (direction != -1 && direction != 1)) {
            throw new IllegalStateException("The financial movement requires a positive amount and a valid direction.");
        }
        var personId = row.get("PersonId");
        if (lockRow(transaction, "Person", personId) == null) {
            throw new IllegalStateException("A business partner is required for the financial movement.");
        }
        String movementId = UUID.randomUUID().toString();
        var date = LocalDate.now();
        var currencyId = row.get("CurrencyId");
        store().execSql(transaction, """
                insert into FinanceMovement
                    (Id, TradeTypeId, DocumentTypeId, DocumentCode, PersonId, CurrencyId, ExchangeRate,
                     MovementDate, DocumentDate, Direction, Amount, SourceModule, SourceTable, SourceId,
                     Remarks, CreatedAt, CreatedBy)
                values
                    (:Id, :TradeTypeId, :DocumentTypeId, :Code, :PersonId, :CurrencyId, :Rate,
                     :Date, :DocumentDate, :Direction, :Amount, :Module, 'Trade', :SourceId,
                     :Remarks, :Now, :User)
                """, new SqlParams().add("Id", movementId).add("TradeTypeId", tradeType())
                .add("DocumentTypeId", row.get("DocumentTypeId")).add("Code", code).add("PersonId", personId)
                .add("CurrencyId", currencyId).add("Rate", row.get("ExchangeRate")).add("Date", date)
                .add("DocumentDate", row.get("TradeDate")).add("Direction", direction).add("Amount", value)
                .add("Module", moduleDef().name()).add("SourceId", id()).add("Remarks", "Generated from " + code)
                .add("Now", LocalDateTime.now(ZoneOffset.UTC)).add("User", currentUserId()));

        if (!row.isNull("CancelsTradeId")) {
            linkFinanceCancellation(transaction, movementId);
        }

        var key = new SqlParams().add("Kind", tradeType()).add("CurrencyId", currencyId).add("PersonId", personId);
        var balanceId = store().selectResult(transaction, """
                select Id from FinanceBalance where TradeTypeId=:Kind and CurrencyId=:CurrencyId and PersonId=:PersonId
                  and CashAccountId is null and CompanyBankAccountId is null
                """, null, key);
        var signed = value.multiply(BigDecimal.valueOf(direction));
        var balance = balanceId == null ? null : lockRow(transaction, "FinanceBalance", balanceId);
        if (balance == null) {
            store().execSql(transaction, """
                    insert into FinanceBalance (Id, TradeTypeId, CurrencyId, PersonId, Balance, LastMovementDate, LastMovementId)
                    values (:Id, :Kind, :CurrencyId, :PersonId, :Balance, :Date, :MovementId)
                    """, key.add("Id", UUID.randomUUID().toString()).add("Balance", signed)
                    .add("Date", date).add("MovementId", movementId));
        } else {
            var previous = new BigDecimal(balance.get("Balance").toString());
            store().execSql(transaction, """
                    update FinanceBalance set Balance=:Balance, LastMovementDate=:Date, LastMovementId=:MovementId
                    where Id=:Id
                    """, new SqlParams().add("Id", balanceId).add("Balance", roundAmount(previous.add(signed)))
                    .add("Date", date).add("MovementId", movementId));
        }
    }
    /** Links both sides of the reversing partner movement. */
    private void linkFinanceCancellation(SqlTransactionContext transaction, String movementId) throws SQLException {
        var original = store().selectResult(transaction,
                "select Id from FinanceMovement where SourceTable='Trade' and SourceId=:SourceId", null,
                new SqlParams().add("SourceId", currentRow().get("CancelsTradeId")));
        if (original == null) {
            throw new IllegalStateException("The invoice financial movement is missing.");
        }
        store().execSql(transaction, "update FinanceMovement set CancelledMovementId=:Original where Id=:Id",
                new SqlParams().add("Original", original).add("Id", movementId));
        store().execSql(transaction, "update FinanceMovement set CancellationMovementId=:Cancellation where Id=:Id",
                new SqlParams().add("Cancellation", movementId).add("Id", original));
    }

    //  ● Accounting
    /** Creates a locked, balanced sales or purchase journal in the posting transaction. */
    private void postJournalEntry(SqlTransactionContext transaction, String code, int direction) throws SQLException {
        var row = currentRow();
        var total = roundAmount(amount(row, "TotalAmount"));
        var net = roundAmount(amount(row, "NetAmount"));
        var tax = roundAmount(amount(row, "TaxAmount"));
        if (total.signum() <= 0 || net.add(tax).compareTo(total) != 0 || (direction != -1 && direction != 1)) {
            throw new IllegalStateException("The trade document does not balance for posting.");
        }
        String entryId = UUID.randomUUID().toString();
        store().execSql(transaction, """
                insert into JournalEntry
                    (Id, Code, EntryDate, StatusId, TotalDebit, TotalCredit, SourceModule, SourceTable, SourceId,
                     DocumentTypeId, DocumentCode, DocumentDate, TradeTypeId, Remarks, IsLocked, CreatedAt, CreatedBy,
                     PostedAt, PostedBy)
                values
                    (:Id, :EntryCode, :EntryDate, :StatusId, :Amount, :Amount, :Module, 'Trade', :SourceId,
                     :DocumentTypeId, :Code, :DocumentDate, :TradeTypeId, :Remarks, 1, :Now, :User, :Now, :User)
                """, new SqlParams().add("Id", entryId).add("EntryCode", "JE-" + code).add("EntryDate", LocalDate.now())
                .add("StatusId", TradeStatus.Posted.value()).add("Amount", total).add("Module", moduleDef().name())
                .add("SourceId", id()).add("DocumentTypeId", row.get("DocumentTypeId")).add("Code", code)
                .add("DocumentDate", row.get("TradeDate")).add("TradeTypeId", tradeType())
                .add("Remarks", "Generated from " + code).add("Now", LocalDateTime.now(ZoneOffset.UTC))
                .add("User", currentUserId()));
        boolean purchase = tradeType() == TradeType.Purchases.value();
        if (purchase && direction == -1) {
            insertJournalLine(transaction, entryId, code, 10, "60-1000", net, BigDecimal.ZERO, "Purchase expense");
            insertJournalLine(transaction, entryId, code, 20, "10-5000", tax, BigDecimal.ZERO, "VAT receivable");
            insertJournalLine(transaction, entryId, code, 30, "20-1000", BigDecimal.ZERO, total, "Supplier payable");
        } else if (purchase) {
            insertJournalLine(transaction, entryId, code, 10, "20-1000", total, BigDecimal.ZERO, "Supplier payable reversal");
            insertJournalLine(transaction, entryId, code, 20, "60-1000", BigDecimal.ZERO, net, "Purchase reversal");
            insertJournalLine(transaction, entryId, code, 30, "10-5000", BigDecimal.ZERO, tax, "VAT receivable reversal");
        } else if (direction == 1) {
            insertJournalLine(transaction, entryId, code, 10, "10-3000", total, BigDecimal.ZERO, "Customer receivable");
            insertJournalLine(transaction, entryId, code, 20, "70-1000", BigDecimal.ZERO, net, "Sales revenue");
            insertJournalLine(transaction, entryId, code, 30, "20-2000", BigDecimal.ZERO, tax, "VAT payable");
        } else {
            insertJournalLine(transaction, entryId, code, 10, "70-1000", net, BigDecimal.ZERO, "Sales reversal");
            insertJournalLine(transaction, entryId, code, 20, "20-2000", tax, BigDecimal.ZERO, "VAT payable reversal");
            insertJournalLine(transaction, entryId, code, 30, "10-3000", BigDecimal.ZERO, total, "Customer receivable reversal");
        }
        if (!row.isNull("CancelsTradeId")) {
            linkJournalCancellation(transaction, entryId);
        }
    }
    /** Links the reversing journal and marks the original entry as cancelled. */
    private void linkJournalCancellation(SqlTransactionContext transaction, String entryId) throws SQLException {
        var original = store().selectResult(transaction,
                "select Id from JournalEntry where SourceTable='Trade' and SourceId=:SourceId", null,
                new SqlParams().add("SourceId", currentRow().get("CancelsTradeId")));
        if (original == null) {
            throw new IllegalStateException("The invoice journal entry is missing.");
        }
        store().execSql(transaction, "update JournalEntry set CancelledDocumentId=:Original where Id=:Id",
                new SqlParams().add("Original", original).add("Id", entryId));
        store().execSql(transaction, """
                update JournalEntry
                set StatusId=:Status, CancellationDocumentId=:Cancellation, IsCancelled=1, CancelledAt=:Now, CancelledBy=:User
                where Id=:Id
                """, new SqlParams().add("Status", TradeStatus.Cancelled.value()).add("Cancellation", entryId)
                .add("Now", LocalDateTime.now(ZoneOffset.UTC)).add("User", currentUserId()).add("Id", original));
    }
    /** Posts a nonzero line to an active posting account. */
    private void insertJournalLine(SqlTransactionContext transaction, String entryId, String code, int displayOrder,
                                   String accountCode, BigDecimal debit, BigDecimal credit, String remarks)
            throws SQLException {
        if (debit.signum() == 0 && credit.signum() == 0) {
            return;
        }
        var accountId = store().selectResult(transaction,
                "select Id from Account where Code=:Code and IsPosting<>0 and IsActive<>0",
                null, new SqlParams().add("Code", accountCode));
        if (accountId == null) {
            throw new IllegalStateException("Active posting account '" + accountCode + "' is required.");
        }
        store().execSql(transaction, """
                insert into JournalEntryLine
                    (Id, JournalEntryId, DisplayOrder, AccountId, DebitAmount, CreditAmount, CurrencyId, ExchangeRate,
                     ReferenceNo, Remarks, SourceModule, SourceTable, SourceId)
                values
                    (:Id, :EntryId, :DisplayOrder, :AccountId, :Debit, :Credit, :CurrencyId, :Rate,
                     :Code, :Remarks, :Module, 'Trade', :SourceId)
                """, new SqlParams().add("Id", UUID.randomUUID().toString()).add("EntryId", entryId)
                .add("DisplayOrder", displayOrder).add("AccountId", accountId).add("Debit", debit).add("Credit", credit)
                .add("CurrencyId", currentRow().get("CurrencyId")).add("Rate", currentRow().get("ExchangeRate"))
                .add("Code", code).add("Remarks", remarks).add("Module", moduleDef().name()).add("SourceId", id()));
    }

    //  ● Transformation snapshots
    /** Copies only selected fields, leaving the target identity and lifecycle intact. */
    private static void copyDocumentFields(DataRow source, DataRow target, String... fields) {
        for (String field : fields) {
            target.set(field, source.get(field));
        }
    }
    /** Copies the original addresses and classifications after the partner selection callbacks. */
    private void copySourceHeader(DataRow target) {
        var source = currentRow();
        copyDocumentFields(source, target, "PersonId", "BranchId", "WarehouseId", "CurrencyId", "ExchangeRate",
                "PriceListTypeId", "PaymentMethodId", "PaymentTermId", "ProjectId", "CostCenterId", "ExternalRef", "Remarks");
        String partner = tradeType() == TradeType.Purchases.value() ? "Supplier" : "Customer";
        copyDocumentFields(source, target, partner + "__Code", partner + "__Name");
        for (String prefix : List.of("Billing", "Shipping")) {
            for (String field : List.of("Name", "AddressLine1", "AddressLine2", "City", "Region", "PostalCode", "CountryId")) {
                target.set(prefix + field, source.get(prefix + field));
            }
        }
        copyDocumentFields(source, target, "TaxBusinessGroupId", "OriginTaxJurisdictionId", "DestinationTaxJurisdictionId");
        target.set("SourceId", source.get("Id"));
        target.set("Source__Code", source.get("Code"));
    }
    /** Creates linked lines in display order using only the available quantities. */
    private void copySourceLines(MemTable tblTarget, String[] usedFields, boolean fullCancellation) {
        var lines = new ArrayList<>(tblLines.rows());
        lines.sort(Comparator.comparingInt(row -> ((Number) row.get("DisplayOrder")).intValue()));
        for (var source : lines) {
            var quantity = remainingQuantity(source, usedFields);
            if (quantity.signum() <= 0) {
                continue;
            }
            var line = tblTarget.newRow();
            copyDocumentFields(source, line, "ProductId", "ProductCode", "ProductName", "TaxProductGroupId",
                    "Description", "UnitOfMeasureId", "UnitOfMeasureName", "UnitRatio", "LineTypeId", "UnitPrice", "DiscountPercent");
            line.set("SourceTradeLineId", source.get("Id"));
            line.set("SourceTradeLine__ProductCode", source.get("ProductCode"));
            line.set("SourceTradeLine__ProductName", source.get("ProductName"));
            line.set("SourceTradeLine__UnitOfMeasureName", source.get("UnitOfMeasureName"));
            line.set("WarehouseId", warehouseId(source));
            line.set("Quantity", quantity);
            if (fullCancellation) {
                // A rounded percentage cannot always reproduce the original discount.
                copyDocumentFields(source, line, "GrossAmount", "DiscountAmount");
            }
            tblTarget.addRow(line);
        }
        if (tblTarget.rowCount() == 0) {
            throw new IllegalStateException("The source document has no remaining quantity to transform.");
        }
    }

    //  ● Invoice movements
    /** Requires a clean, posted invoice before querying the stored movement. */
    private boolean canSettleInvoice() {
        return status() == TradeStatus.Posted && !hasChanges() && !Sys.toBoolean(currentRow().get("IsCancelled"));
    }
    /** Rechecks the invoice and its partner movement against the current database state. */
    private DataRow getFinanceMovement() throws SQLException {
        return store().selectResults("""
                select M.* from FinanceMovement M join Trade T on T.Id=M.SourceId
                where M.SourceTable='Trade' and T.Id=:Id and T.TradeStatusId=:Status
                  and (T.IsCancelled is null or T.IsCancelled=0)
                  and M.PersonId=:PersonId and M.TradeTypeId=:TradeType and M.CancellationMovementId is null
                """, new SqlParams().add("Id", id()).add("Status", TradeStatus.Posted.value())
                .add("PersonId", currentRow().get("PersonId")).add("TradeType", tradeType()));
    }

    //  ● Cancellation checks
    /** Reads decimal values from either a typed draft or a provider result. */
    private static BigDecimal storedAmount(DataRow row, String field) {
        return new BigDecimal(row.get(field).toString());
    }
    /** Uses the same posted, uncancelled settlements as the payment module. */
    private boolean hasActiveSettlement(DataRow movement, SqlTransactionContext transaction) throws SQLException {
        return movement != null && PaymentDataModule.getOpenAmount(store(), movement, transaction, null)
                .compareTo(storedAmount(movement, "Amount")) < 0;
    }
    /** Requires matching text snapshots and exact numeric values independent of decimal scale. */
    private static void checkValues(DataRow source, DataRow target, List<String> textFields, List<String> amountFields) {
        for (String field : textFields) {
            if (!Objects.toString(source.get(field), "").equalsIgnoreCase(Objects.toString(target.get(field), ""))) {
                throw new IllegalStateException("The cancellation must preserve the invoice value for " + field + ".");
            }
        }
        for (String field : amountFields) {
            if (storedAmount(source, field).compareTo(storedAmount(target, field)) != 0) {
                throw new IllegalStateException("The cancellation must preserve the invoice value for " + field + ".");
            }
        }
    }
    /** Checks every invoice line once and releases the aggregated quantity for each delivery line. */
    private void releaseInvoicedQuantities(SqlTransactionContext transaction, DataRow invoice) throws SQLException {
        var invoiceId = invoice.get("Id");
        var count = (Number) store().selectResult(transaction, "select count(*) from TradeLine where TradeId=:Id",
                0, new SqlParams().add("Id", invoiceId));
        var lines = new TreeMap<String, DataRow>();
        var keys = new TreeSet<String>(String.CASE_INSENSITIVE_ORDER);
        for (var line : tblLines.rows()) {
            String key = (String) line.get("SourceTradeLineId");
            if (Strings.isBlank(key) || !keys.add(key)) {
                throw new IllegalStateException("The cancellation must contain all invoice lines.");
            }
            lines.put(key, line);
        }
        if (lines.size() != count.intValue()) {
            throw new IllegalStateException("The cancellation must contain all invoice lines.");
        }
        var quantities = new TreeMap<String, BigDecimal>(String.CASE_INSENSITIVE_ORDER);
        for (var entry : lines.entrySet()) {
            var line = entry.getValue();
            var source = lockRow(transaction, "TradeLine", entry.getKey());
            if (source == null || !Objects.equals(source.get("TradeId"), invoiceId)
                    || storedAmount(source, "CreditedQuantity").signum() > 0) {
                throw new IllegalStateException("The cancellation requires matching invoice lines without posted credits.");
            }
            String warehouse = (String) (source.isNull("WarehouseId") ? invoice.get("WarehouseId") : source.get("WarehouseId"));
            String targetWarehouse = warehouseId(line);
            if (warehouse == null ? targetWarehouse != null : !warehouse.equalsIgnoreCase(targetWarehouse)) {
                throw new IllegalStateException("The cancellation must preserve the invoice value for WarehouseId.");
            }
            checkValues(source, line, List.of("ProductId", "TaxProductGroupId", "UnitOfMeasureId"),
                    List.of("Quantity", "UnitRatio", "UnitPrice", "DiscountPercent", "DiscountAmount", "NetAmount",
                            "DocumentDiscountAmount", "TaxAmount", "TotalAmount"));
            if (source.get("SourceTradeLineId") instanceof String deliveryId) {
                quantities.merge(deliveryId, storedAmount(source, "Quantity"), BigDecimal::add);
            }
        }
        for (String key : quantities.keySet().stream().sorted().toList()) {
            var delivery = lockRow(transaction, "TradeLine", key);
            var quantity = quantities.get(key);
            if (delivery == null || storedAmount(delivery, "InvoicedQuantity").compareTo(quantity) < 0) {
                throw new IllegalStateException("The source delivery note invoiced quantity is inconsistent.");
            }
            store().execSql(transaction, "update TradeLine set InvoicedQuantity=:Quantity where Id=:Id",
                    new SqlParams().add("Quantity", storedAmount(delivery, "InvoicedQuantity").subtract(quantity)).add("Id", key));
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

    //  ● Transformations
    /** Returns the unused source quantity after all specified counters are deducted. */
    protected static BigDecimal remainingQuantity(DataRow line, String... usedFields) {
        var quantity = (BigDecimal) line.get("Quantity");
        for (String field : usedFields) {
            quantity = quantity.subtract((BigDecimal) line.get(field));
        }
        return quantity;
    }
    /** Reports availability in the loaded document without querying the database. */
    protected final boolean canTransformQuantity(String usedField) {
        return status() == TradeStatus.Posted && !hasChanges() && !Sys.toBoolean(currentRow().get("IsCancelled"))
                && tblLines.rows().stream().anyMatch(line -> remainingQuantity(line, usedField).signum() > 0);
    }
    /** Reloads the posted source and returns an unsaved draft owned by the caller. */
    protected final TradeDataModule createTransformedDocument(String targetModuleName, String... sourceQuantityFields)
            throws SQLException {
        return createTransformedDocument(targetModuleName, false, sourceQuantityFields);
    }
    /** Preserves exact discounts when the entire invoice is reversed. */
    private TradeDataModule createTransformedDocument(String targetModuleName, boolean fullCancellation,
                                                       String... sourceQuantityFields) throws SQLException {
        if (status() != TradeStatus.Posted || hasChanges()) {
            throw new IllegalStateException("Select a saved, posted source document.");
        }
        try (var source = (TradeDataModule) moduleDef().create(userContext())) {
            if (!source.edit(id()) || source.status() != TradeStatus.Posted || Sys.toBoolean(source.currentRow().get("IsCancelled"))) {
                throw new IllegalStateException("Only a posted, uncancelled document can be transformed.");
            }
            var target = (TradeDataModule) DataRegistry.modules().get(targetModuleName).create(userContext());
            try {
                target.insert();
                source.copySourceHeader(target.currentRow());
                source.copySourceLines(target.tblLines, sourceQuantityFields.length == 0
                        ? new String[]{"ExecutedQuantity"} : sourceQuantityFields, fullCancellation);
                String discountField = fullCancellation ? "DiscountAmount" : "DiscountPercent";
                target.currentRow().set(discountField, source.currentRow().get(discountField));
                target.recalculateAmounts(target.currentRow(), discountField, false);
                if (fullCancellation) {
                    target.currentRow().set("CancelsTradeId", source.id());
                    target.currentRow().set("CancelsTrade__Code", source.currentRow().get("Code"));
                    target.currentRow().set("ChargesAmount", source.currentRow().get("ChargesAmount"));
                }
                return target;
            } catch (SQLException | RuntimeException | Error error) {
                try {
                    target.close();
                } catch (RuntimeException cleanup) {
                    error.addSuppressed(cleanup);
                }
                throw error;
            }
        }
    }
    /** Locks the source and its lines in key order and checks all splits against the stored quantity. */
    protected final void updateSourceQuantities(SqlTransactionContext transaction, String sourceDocumentCode,
                                                String quantityField) throws SQLException {
        DataTableDef.validateIdentifier(quantityField);
        var sourceId = currentRow().get("SourceId");
        var typeId = store().selectResult(transaction, "select Id from DocumentType where Code=:Code", null,
                new SqlParams().add("Code", sourceDocumentCode));
        var document = lockRow(transaction, "Trade", sourceId);
        if (document == null || !Objects.equals(document.get("DocumentTypeId"), typeId)
                || ((Number) document.get("TradeStatusId")).intValue() != TradeStatus.Posted.value()
                || Sys.toBoolean(document.get("IsCancelled"))) {
            throw new IllegalStateException("Only a posted, uncancelled source document can be transformed.");
        }
        var groups = new TreeMap<String, List<DataRow>>();
        for (var line : tblLines.rows()) {
            String key = (String) line.get("SourceTradeLineId");
            if (Strings.isBlank(key)) {
                throw new IllegalStateException("Document lines must match the source lines.");
            }
            groups.computeIfAbsent(key, ignored -> new ArrayList<>()).add(line);
        }
        for (var group : groups.entrySet()) {
            var source = lockRow(transaction, "TradeLine", group.getKey());
            if (source == null || !Objects.equals(source.get("TradeId"), sourceId)) {
                throw new IllegalStateException("Document lines must match the source lines.");
            }
            var used = new BigDecimal(source.get(quantityField).toString());
            for (var line : group.getValue()) {
                if (!Objects.equals(line.get("ProductId"), source.get("ProductId"))
                        || (!source.isNull("UnitOfMeasureId") && !Objects.equals(line.get("UnitOfMeasureId"), source.get("UnitOfMeasureId")))) {
                    throw new IllegalStateException("Document lines must match the source lines.");
                }
                used = used.add((BigDecimal) line.get("Quantity"));
            }
            if (used.compareTo(new BigDecimal(source.get("Quantity").toString())) > 0) {
                throw new IllegalStateException("Quantity exceeds the remaining quantity on the source line.");
            }
            store().execSql(transaction, "update TradeLine set " + quantityField + "=:Quantity where Id=:Id",
                    new SqlParams().add("Quantity", used).add("Id", group.getKey()));
        }
    }
    /** Completes the source order only after all of its lines have been fulfilled. */
    protected final void completeSourceOrder(SqlTransactionContext transaction, String sourceDocumentCode) throws SQLException {
        if (currentRow().isNull("SourceId")) {
            return;
        }
        updateSourceQuantities(transaction, sourceDocumentCode, "ExecutedQuantity");
        var params = new SqlParams().add("Id", currentRow().get("SourceId"));
        var pending = (Number) store().selectResult(transaction,
                "select count(*) from TradeLine where TradeId=:Id and Quantity>ExecutedQuantity", 0, params);
        if (pending.intValue() == 0) {
            store().execSql(transaction, """
                    update Trade set TradeStatusId=:Status, ModifiedAt=:Now, ModifiedBy=:User where Id=:Id
                    """, params.add("Status", TradeStatus.Completed.value()).add("Now", LocalDateTime.now(ZoneOffset.UTC))
                    .add("User", currentUserId()));
        }
    }

    //  ● Invoice settlements
    /** Reports whether a posted invoice still has an amount available for settlement. */
    protected final boolean hasOpenInvoiceAmount() throws SQLException {
        var movement = canSettleInvoice() ? getFinanceMovement() : null;
        return movement != null && PaymentDataModule.getOpenAmount(store(), movement).signum() > 0;
    }
    /** Creates an unsaved receipt or supplier payment for the outstanding amount, owned by the caller. */
    protected final PaymentDataModule createInvoicePayment(String moduleName) throws SQLException {
        var movement = canSettleInvoice() ? getFinanceMovement() : null;
        var openAmount = movement == null ? BigDecimal.ZERO : PaymentDataModule.getOpenAmount(store(), movement);
        if (openAmount.signum() <= 0) {
            throw new IllegalStateException("The posted invoice has no open amount to settle.");
        }
        var payment = (PaymentDataModule) DataRegistry.modules().get(moduleName).create(userContext());
        try {
            payment.insert();
            var invoice = currentRow();
            var row = payment.currentRow();
            String partner = tradeType() == TradeType.Purchases.value() ? "Supplier" : "Customer";
            row.set("PersonId", invoice.get("PersonId"));
            row.set("Person__Code", invoice.get(partner + "__Code"));
            row.set("Person__Name", invoice.get(partner + "__Name"));
            String currency = (String) invoice.get("CurrencyId");
            row.set("CurrencyId", currency);
            var bank = payment.findDefaultBankAccount(currency);
            row.set("CompanyBankAccountId", bank == null ? null : bank.get("Id"));
            row.set("ExchangeRate", invoice.get("ExchangeRate"));
            row.set("ExternalRef", invoice.get("Code"));
            row.set("Amount", openAmount);
            var tblSettlements = payment.getTable("PaymentSettlement");
            var settlement = tblSettlements.newRow();
            settlement.set("FinanceMovementId", movement.get("Id"));
            settlement.set("FinanceMovement__DocumentCode", movement.get("DocumentCode"));
            settlement.set("Amount", openAmount);
            tblSettlements.addRow(settlement);
            return payment;
        } catch (SQLException | RuntimeException | Error error) {
            try {
                payment.close();
            } catch (RuntimeException cleanup) {
                error.addSuppressed(cleanup);
            }
            throw error;
        }
    }

    //  ● Invoice cancellation
    /** Allows full reversal of a posted invoice without credits or active settlements. */
    protected final boolean canCancelInvoice() throws SQLException {
        return canSettleInvoice() && tblLines.rows().stream().noneMatch(line -> amount(line, "CreditedQuantity").signum() > 0)
                && !hasActiveSettlement(getFinanceMovement(), null);
    }
    /** Creates an unsaved full reversal owned by the caller. */
    protected final TradeDataModule createInvoiceCancellation(String targetModule) throws SQLException {
        if (!canCancelInvoice()) {
            throw new IllegalStateException("Only a posted invoice without credits or active settlements can be cancelled.");
        }
        return createTransformedDocument(targetModule, true, "CreditedQuantity");
    }
    /** Rechecks the locked invoice and reverses its status and delivery quantities in the posting transaction. */
    protected final void cancelSourceInvoice(SqlTransactionContext transaction, DataRow documentType) throws SQLException {
        var row = currentRow();
        var sourceId = row.get("CancelsTradeId");
        if (sourceId == null || !sourceId.equals(row.get("SourceId"))) {
            throw new IllegalStateException("The invoice to cancel is required.");
        }
        var invoice = lockRow(transaction, "Trade", sourceId);
        if (invoice == null || !Objects.equals(invoice.get("DocumentTypeId"), documentType.get("CancellationTargetId"))
                || ((Number) invoice.get("TradeStatusId")).intValue() != TradeStatus.Posted.value()
                || Sys.toBoolean(invoice.get("IsCancelled")) || !invoice.isNull("CancelledByTradeId")) {
            throw new IllegalStateException("Only a posted, uncancelled invoice can be cancelled.");
        }
        checkValues(invoice, row, List.of("PersonId", "CurrencyId", "TaxBusinessGroupId", "OriginTaxJurisdictionId",
                "DestinationTaxJurisdictionId", "BillingName", "BillingAddressLine1", "BillingAddressLine2", "BillingCity",
                "BillingRegion", "BillingPostalCode", "BillingCountryId", "ShippingName", "ShippingAddressLine1",
                "ShippingAddressLine2", "ShippingCity", "ShippingRegion", "ShippingPostalCode", "ShippingCountryId"),
                List.of("ExchangeRate", "LinesAmount", "DiscountPercent", "DiscountAmount", "ChargesAmount",
                        "NetAmount", "TaxAmount", "TotalAmount"));
        // Follow the same partner and movement lock order as payment posting.
        if (lockRow(transaction, "Person", invoice.get("PersonId")) == null) {
            throw new IllegalStateException("The invoice partner does not exist.");
        }
        var movementId = store().selectResult(transaction,
                "select Id from FinanceMovement where SourceTable='Trade' and SourceId=:Id", null,
                new SqlParams().add("Id", sourceId));
        if (movementId != null && hasActiveSettlement(lockRow(transaction, "FinanceMovement", movementId), transaction)) {
            throw new IllegalStateException("Reverse the active payments against this invoice before cancelling it.");
        }
        releaseInvoicedQuantities(transaction, invoice);
        store().execSql(transaction, """
                update Trade set TradeStatusId=:Status, IsCancelled=1, CancelledByTradeId=:CancellationId,
                    CancelledAt=:Now, CancelledBy=:User, ModifiedAt=:Now, ModifiedBy=:User where Id=:Id
                """, new SqlParams().add("Id", sourceId).add("Status", TradeStatus.Cancelled.value())
                .add("CancellationId", id()).add("Now", LocalDateTime.now(ZoneOffset.UTC)).add("User", currentUserId()));
    }

    //  ● Stock posting
    /** Identifies the sales and purchase families that post stock movements. */
    boolean isStockDocument() {
        return false;
    }
    /** Locks warehouses and product balances in a consistent order within the posting transaction. */
    protected final void postStockMovements(SqlTransactionContext transaction, String code, DataRow documentType)
            throws SQLException {
        int direction = ((Number) documentType.get("StockDirection")).intValue();
        if (!Sys.toBoolean(documentType.get("AffectsStock")) || direction == 0) {
            return;
        }
        var lines = new ArrayList<>(tblLines.rows());
        lines.sort(Comparator.comparing(this::warehouseId, String.CASE_INSENSITIVE_ORDER)
                .thenComparing(line -> (String) line.get("ProductId"), String.CASE_INSENSITIVE_ORDER));
        for (var line : lines) {
            postStockMovement(transaction, code, direction, line);
        }
    }

    //  ● Draft lifecycle
    /** Observes removals after the commercial tables are available. */
    @Override
    public void initialize(ModuleDef definition) throws SQLException {
        super.initialize(definition);
        tblLines = getTable("TradeLine");
        tblLines.addTableListener(lineListener);
    }
    /** Releases the line listener before closing the module. */
    @Override
    public void close() {
        if (tblLines != null) {
            tblLines.removeTableListener(lineListener);
            tblLines = null;
        }
        super.close();
    }
    /** Recalculates the restored JSON draft using the requested input field. */
    @Override
    protected void recalculateDraft(DataRow changedRow, String fieldName) throws SQLException {
        recalculateAmounts(changedRow, fieldName, false);
    }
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
        if (tbl == tblLines && (state() == DataMode.Insert || state() == DataMode.Edit) && currentRow() != null) {
            if (!line.isNull("ProductId") && line.isNull("SourceTradeLineId")) {
                refreshCommercialUnit(line, false);
                line.set("TaxProductGroupId", store().selectResult("select TaxProductGroupId from Product where Id=:Id",
                        null, new SqlParams().add("Id", line.get("ProductId"))));
            }
            recalculateAmounts(null, null, false);
        }
    }
    /** Refreshes commercial snapshots, jurisdictions and amounts after draft edits. */
    @Override
    protected void columnChanged(MemTable tbl, DataTableEvent args) throws SQLException {
        super.columnChanged(tbl, args);
        var row = args.row();
        if (calculatingAmounts || (state() != DataMode.Insert && state() != DataMode.Edit)
                || row == null || row.state() == DataRowState.Detached || row.state() == DataRowState.Deleted) {
            return;
        }
        if (tbl == tblLines) {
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
        } else if (tbl != itemTable()) {
            return;
        }
        String input = null;
        for (var change : args.columnChanges()) {
            String field = change.column().name();
            boolean address = field.startsWith("Billing") || field.startsWith("Shipping");
            if (tbl == itemTable()) {
                if (field.equals("PersonId")) {
                    setPartner(row);
                    row.set("DestinationTaxJurisdictionId", null);
                } else if (field.equals("BranchId")) {
                    row.set("OriginTaxJurisdictionId", null);
                } else if (address) {
                    row.set("DestinationTaxJurisdictionId", null);
                }
            }
            boolean affectsAmounts = switch (field) {
                case "DiscountPercent", "DiscountAmount" -> true;
                case "ProductId", "Quantity", "UnitPrice", "TaxProductGroupId" -> tbl == tblLines;
                case "ChargesAmount", "TradeDate", "BranchId", "PersonId", "TaxBusinessGroupId",
                        "OriginTaxJurisdictionId", "DestinationTaxJurisdictionId" -> tbl == itemTable();
                default -> tbl == itemTable() && address;
            };
            if (affectsAmounts && (input == null || field.startsWith("Discount"))) {
                input = field;
            }
        }
        if (input != null) {
            recalculateAmounts(row, input, false);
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
    /** Numbers active draft lines and recalculates amounts before saving. */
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
        recalculateAmounts(null, null, true);
    }
    /** Validates the saved commercial draft before final numbering. */
    @Override
    protected void checkCanPost() throws SQLException {
        super.checkCanPost();
        prepareCommercialLines(false);
        validateDocumentAddresses();
        validateTaxBusinessGroup();
        validateCurrency();
        validateZeroUnitPrices();
        if (tblLines.rowCount() == 0) {
            throw new IllegalStateException("Add at least one line before posting.");
        }
    }
    /** Applies the independent financial and accounting settings of the locked draft's type. */
    @Override
    protected void onDocumentPosted(SqlTransactionContext transaction, String code, DataRow documentType) throws SQLException {
        super.onDocumentPosted(transaction, code, documentType);
        if (Sys.toBoolean(documentType.get("AffectsFinancial"))) {
            postFinanceMovement(transaction, code, ((Number) documentType.get("FinancialDirection")).intValue());
        }
        if (Sys.toBoolean(documentType.get("AffectsAccounting"))) {
            postJournalEntry(transaction, code, ((Number) documentType.get("AccountingDirection")).intValue());
        }
    }
}
