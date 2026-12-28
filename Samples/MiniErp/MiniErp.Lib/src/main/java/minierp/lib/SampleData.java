/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package minierp.lib;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import minierp.common.TaxResolveArgs;
import minierp.common.TradeStatus;
import minierp.common.TradeType;
import tripous.Json;
import tripous.Strings;
import tripous.data.*;

/** Installs the versioned TinyERP data and a draft sales order in one transaction. */
public final class SampleData {
    private static final String versionEntry = "MiniErp.SampleData.Version";
    private static final int latestVersion = 2;
    private final SqlStore store;
    private final SqlTransactionContext transaction;
    private final Map<String, String> ids = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);

    //  ● Database operations
    /** Finds the identity of an existing row by its business key, or null if absent. */
    private String findId(String table, String key, String value) throws SQLException {
        DataTableDef.validateIdentifier(table);
        DataTableDef.validateIdentifier(key);
        return store.stringResult(transaction, "select Id from " + table + " where " + key + " = :Value",
                null, new SqlParams().add("Value", value));
    }
    /** Builds a parameterized insert for validated identifiers. */
    private static String insertSql(String table, List<String> columns) {
        String values = columns.stream().map(name -> ":" + name).collect(Collectors.joining(", "));
        return "insert into " + table + " (" + String.join(", ", columns) + ") values (" + values + ")";
    }
    /** Adds a draft record and returns its generated identifier. */
    private String add(String table, SqlParams fields) throws SQLException {
        DataTableDef.validateIdentifier(table);
        String id = UUID.randomUUID().toString();
        fields.add("Id", id);
        var columns = fields.items().stream().map(SqlParam::name).toList();
        columns.forEach(DataTableDef::validateIdentifier);
        store.execSql(transaction, insertSql(table, columns), fields);
        return id;
    }

    //  ● TinyERP resources
    /** Reads the packaged definitions in their original dependency order. */
    private static Map<?, ?>[] definitions(int version) {
        String resource = "SampleData/TinyErp.Version" + version + ".json";
        try (var stream = SampleData.class.getResourceAsStream(resource)) {
            if (stream == null) {
                throw new IllegalStateException("Missing sample data resource " + resource);
            }
            return Json.deserialize(new String(stream.readAllBytes(), StandardCharsets.UTF_8), Map[].class);
        } catch (IOException failure) {
            throw new UncheckedIOException("Cannot read " + resource, failure);
        }
    }
    /** Restores original identity mappings even when resuming an earlier installation. */
    private void loadTinyErpData(int installed, String userId) throws SQLException {
        ids.put("$SampleUser", userId);
        for (int version = 1; version <= latestVersion; version++) {
            for (var definition : definitions(version)) {
                loadTinyErpTable(definition, version > installed);
            }
        }
    }
    /** Maps schema-generated series IDs and advances counters without reusing numbers. */
    private void loadSeries(String table, List<?> row, boolean install) throws SQLException {
        String code = (String) row.get(1);
        String id = findId(table, "Code", code);
        if (Strings.isBlank(id)) {
            throw new IllegalStateException("Missing sample data number series " + code);
        }
        ids.put((String) row.getFirst(), id);
        if (install) {
            store.execSql(transaction, "update " + table + " set NextNumber = :Next where Code = :Code and NextNumber < :Next",
                    new SqlParams().add("Next", row.get(2)).add("Code", code));
        }
    }
    /** Converts fixture dates to the matching JDBC date or timestamp and maps seeded IDs. */
    private Object fieldValue(String column, Object value, Set<String> dates) {
        if (value instanceof String text) {
            if (dates.contains(column)) {
                var date = LocalDateTime.parse(text.replace(' ', 'T'));
                return column.equals("CreatedAt") || column.equals("ModifiedAt") ? date : date.toLocalDate();
            }
            return ids.getOrDefault(text, text);
        }
        if (value == null || value instanceof Number) {
            return value;
        }
        throw new IllegalStateException("Unsupported sample value in " + column);
    }
    /** Updates matching schema rows by identity and inserts all remaining rows. */
    private void loadTinyErpTable(Map<?, ?> definition, boolean install) throws SQLException {
        String source = (String) definition.get("Table");
        String table = switch (source) {
            case "SYS_LANG" -> DbConfig.sysLangTableName();
            case "SYS_STR_RES" -> DbConfig.sysStrResTableName();
            case "SYS_NUMBER_SERIES" -> DbConfig.sysNumberSeriesTableName();
            default -> source;
        };
        var columns = ((List<?>) definition.get("Columns")).stream().map(String.class::cast).toList();
        DataTableDef.validateIdentifier(table);
        columns.forEach(DataTableDef::validateIdentifier);
        var dates = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        if (definition.get("DateColumns") instanceof List<?> names) {
            names.forEach(name -> dates.add((String) name));
        }
        String key = switch (source) {
            case "Company", "DocumentType", "PersonRoleType", "SYS_LANG" -> "Code";
            case "ContactType" -> "Name";
            default -> null;
        };
        String insert = insertSql(table, columns);
        String assignments = columns.stream().filter(name -> !name.equals("Id"))
                .map(name -> name + " = :" + name).collect(Collectors.joining(", "));
        String update = "update " + table + " set " + assignments + " where Id = :Id";
        for (Object item : (List<?>) definition.get("Rows")) {
            var row = (List<?>) item;
            if (source.equals("SYS_NUMBER_SERIES")) {
                loadSeries(table, row, install);
                continue;
            }
            String existing = key == null ? null : findId(table, key, (String) row.get(columns.indexOf(key)));
            if (!Strings.isBlank(existing)) {
                ids.put((String) row.get(columns.indexOf("Id")), existing);
            }
            if (install) {
                var params = new SqlParams();
                for (int i = 0; i < columns.size(); i++) {
                    String column = columns.get(i);
                    params.add(column, fieldValue(column, row.get(i), dates));
                }
                store.execSql(transaction, Strings.isBlank(existing) ? insert : update, params);
            }
        }
    }

    //  ● Draft order
    /** Inserts an example domestic sale with standard and reduced tax groups. */
    private void loadDraftOrder(String userId) throws SQLException {
        var date = LocalDate.now();
        String country = findId("Country", "Code", "GR");
        String jurisdiction = findId("TaxJurisdiction", "Code", "GR");
        String group = findId("TaxBusinessGroup", "Code", "REGISTERED");
        var net = BigDecimal.valueOf(294);
        String order = add("Trade", new SqlParams()
                .add("DocumentTypeId", SalesOrderDataModule.documentTypeId).add("Code", "DRAFT-SO-SAMPLE-001")
                .add("TradeTypeId", TradeType.Sales.value()).add("TradeStatusId", TradeStatus.Draft.value())
                .add("TradeDate", date).add("PersonId", findId("Person", "Code", "CUST-ACME"))
                .add("CurrencyId", findId("Currency", "Code", "EUR"))
                .add("BranchId", findId("CompanyBranch", "Code", "MAIN"))
                .add("BillingName", "Billing Address").add("BillingAddressLine1", "10 Ermou Street")
                .add("BillingCity", "Athens").add("BillingPostalCode", "10563").add("BillingCountryId", country)
                .add("ShippingName", "Shipping Address").add("ShippingAddressLine1", "20 Iera Odos")
                .add("ShippingCity", "Athens").add("ShippingPostalCode", "10435").add("ShippingCountryId", country)
                .add("TaxBusinessGroupId", group)
                .add("OriginTaxJurisdictionId", jurisdiction).add("DestinationTaxJurisdictionId", jurisdiction)
                .add("WarehouseId", findId("Warehouse", "Code", "WH-000001"))
                .add("PaymentTermId", findId("PaymentTerm", "Code", "NET30"))
                .add("LinesAmount", net).add("NetAmount", net)
                .add("CreatedAt", LocalDateTime.now(ZoneOffset.UTC)).add("CreatedBy", userId));
        var context = new TaxResolveArgs();
        context.setTradeDate(date.atStartOfDay());
        context.setTradeType(TradeType.Sales);
        context.setTaxBusinessGroupId(group);
        context.setOriginTaxJurisdictionId(jurisdiction);
        context.setDestinationTaxJurisdictionId(jurisdiction);
        var tax = addOrderLine(order, 1, "000001", "Coffee Machine", BigDecimal.ONE, BigDecimal.valueOf(250), "STANDARD", context);
        tax = tax.add(addOrderLine(order, 2, "000002", "Espresso Beans", BigDecimal.TWO, BigDecimal.valueOf(22), "REDUCED", context));
        store.execSql(transaction, "update Trade set TaxAmount = :Tax, TotalAmount = :Total where Id = :Id",
                new SqlParams().add("Tax", tax).add("Total", net.add(tax)).add("Id", order));
    }
    /** Resolves the line taxes inside the installation transaction and saves both tax snapshots. */
    private BigDecimal addOrderLine(String order, int position, String code, String name, BigDecimal quantity,
                                    BigDecimal price, String group, TaxResolveArgs context) throws SQLException {
        var amount = quantity.multiply(price);
        context.setTaxProductGroupId(findId("TaxProductGroup", "Code", group));
        context.setTaxableAmount(amount);
        var tax = new TaxResolver(store, transaction).resolve(context);
        String product = findId("Product", "Code", code);
        var unit = store.selectResults(transaction, """
                select U.Id, U.Name from Product P join UnitOfMeasure U on U.Id = P.PrimaryUnitOfMeasureId
                where P.Id = :Id
                """, new SqlParams().add("Id", product));
        if (unit == null) {
            throw new IllegalStateException("Missing primary unit for sample product " + code);
        }
        String line = add("TradeLine", new SqlParams()
                .add("TradeId", order).add("DisplayOrder", position).add("ProductId", product)
                .add("UnitOfMeasureId", unit.get("Id")).add("UnitOfMeasureName", unit.get("Name"))
                .add("PrimaryUnitQuantity", quantity).add("ProductCode", code).add("ProductName", name)
                .add("Quantity", quantity).add("UnitPrice", price).add("TaxProductGroupId", context.taxProductGroupId())
                .add("TaxPercent", tax.taxPercent()).add("TaxAmount", tax.taxAmount())
                .add("GrossAmount", amount).add("NetAmount", amount).add("NetUnitPrice", price)
                .add("TotalAmount", amount.add(tax.taxAmount())));
        for (var component : tax.components()) {
            add("TradeLineTax", new SqlParams().add("TradeLineId", line)
                    .add("TaxRuleId", component.taxRuleId()).add("TaxRateId", component.taxRateId())
                    .add("TaxJurisdictionId", component.taxJurisdictionId()).add("SequenceNo", component.sequenceNo())
                    .add("TaxCalculationTypeId", component.taxCalculationType().value())
                    .add("TaxRatePercent", component.taxRatePercent()).add("TaxableAmount", component.taxableAmount())
                    .add("TaxAmount", component.taxAmount()));
            add("TradeTax", new SqlParams().add("TradeId", order)
                    .add("TaxRuleId", component.taxRuleId()).add("TaxRateId", component.taxRateId())
                    .add("TaxRatePercent", component.taxRatePercent()).add("TaxableAmount", component.taxableAmount())
                    .add("TaxAmount", component.taxAmount())
                    .add("TotalAmount", component.taxableAmount().add(component.taxAmount())));
        }
        return tax.taxAmount();
    }

    //  ● Construction
    /** Keeps all data changes in the transaction that records the installed version. */
    private SampleData(SqlStore store, SqlTransactionContext transaction) {
        this.store = store;
        this.transaction = transaction;
    }

    //  ● Installation
    /** Returns whether the database still needs demonstration data. */
    public static boolean isPending(DbConnectionInfo connection) throws SQLException {
        return getPendingVersions(connection).length > 0;
    }
    /** Returns pending versions in installation order. */
    public static int[] getPendingVersions(DbConnectionInfo connection) throws SQLException {
        int installed = Math.clamp(new DbIni(connection).readInteger(versionEntry, 0), 0, latestVersion);
        return IntStream.rangeClosed(installed + 1, latestVersion).toArray();
    }
    /** Installs all pending versions and the draft, using the supplied user for audit fields. */
    public static void load(DbConnectionInfo connection, String userId) throws SQLException {
        if (Strings.isBlank(userId)) {
            throw new IllegalArgumentException("A sample data user ID is required.");
        }
        var ini = new DbIni(connection);
        var store = new SqlStore(connection);
        store.execSql(transaction -> new SampleData(store, transaction).install(ini, userId));
    }
    /** Installs pending sample versions in an existing schema without completing the caller's transaction. */
    public static void load(DbConnectionInfo connection, SqlTransactionContext transaction, String userId) throws SQLException {
        Objects.requireNonNull(transaction, "transaction");
        if (Strings.isBlank(userId)) {
            throw new IllegalArgumentException("A sample data user ID is required.");
        }
        var store = new SqlStore(connection);
        new SampleData(store, transaction).install(DbIni.forExistingTable(store), userId);
    }
    /** Reads and advances the version marker alongside the sample rows and audited draft. */
    private void install(DbIni ini, String userId) throws SQLException {
        int installed = ini.readInteger(transaction, versionEntry, 0);
        if (installed >= latestVersion) {
            return;
        }
        loadTinyErpData(installed, userId);
        if (installed < 2) {
            loadDraftOrder(userId);
        }
        ini.writeInteger(transaction, versionEntry, latestVersion);
    }
}
