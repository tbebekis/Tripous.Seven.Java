/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package minierp.lib;

import java.lang.reflect.Constructor;
import java.lang.reflect.Modifier;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

import minierp.common.IPriceResolver;
import minierp.common.ITaxResolver;
import tripous.TypeStore;
import tripous.Json;
import tripous.Strings;
import tripous.UserContext;
import tripous.data.*;

/** Exposes only the settings and scopes available to the authenticated user. */
public final class AppSettings {
    public static final String Theme = "Ui.Theme";
    public static final String OpenDashboardOnStartup = "Ui.OpenDashboardOnStartup";
    public static final String DefaultSalesPriceListType = "Sales.DefaultPriceListType";
    public static final String AllowZeroSalesUnitPrice = "Sales.AllowZeroUnitPrice";
    public static final String AllowZeroPurchaseUnitPrice = "Purchases.AllowZeroUnitPrice";
    public static final String DefaultFinancePaymentMethod = "Finance.DefaultPaymentMethod";
    public static final String DefaultFinanceBankAccount = "Finance.DefaultCompanyBankAccount";
    private static final Pattern quantityPattern = Pattern.compile(
            "\\s*+(\\+)?([0-9][0-9,]*+(?:\\.[0-9]*)?|\\.[0-9]+)\\s*+(\\+)?\\s*+\\x00*");
    private static final List<String> groups = List.of("Sales", "Purchases");
    private static final List<String> themes = List.of("Default", "Light", "Dark", "Slate", "Forest", "Coffee");

    //  ● Commercial defaults
    /** Defines the shared selector, document field and preferred code for each default. */
    private enum Selector {
        Warehouse("Warehouse", ""),
        CompanyBranch("Branch", ""),
        Currency("Currency", "EUR"),
        CostCenter("Cost Center", ""),
        PaymentMethod("Payment Method", "42"),
        PaymentTerm("Payment Term", "NET30"),
        PriceListType("Price List Type", "WHOLESALE"),
        TaxBusinessGroup("Tax Business Group", "REGISTERED");

        final String title;
        final String preferredCode;

        /** Stores the label and fallback code. */
        Selector(String title, String preferredCode) {
            this.title = title;
            this.preferredCode = preferredCode;
        }
        /** Currency has no active flag. */
        String filter() {
            return this == Currency ? "1=1" : "IsActive<>0";
        }
    }

    /** Registers a system-wide setting. */
    private static ConfigPropertyDef setting(String name, String group, String title, ConfigValueKind kind, String value) {
        var def = DataRegistry.addConfigProperty(name);
        def.setTitleKey(title);
        def.setGroupName(group).setKind(kind).setScopes(EnumSet.of(ConfigScope.System)).setDefaultValue(value);
        return def;
    }
    /** Registers a selector shared by the commercial families. */
    private static void lookup(String name, String table, String filter) {
        DataRegistry.addLookup(name).setSqlText("select Id, Name from " + table + " where " + filter + " order by Code")
                .setValueField("Id").setDisplayField("Name");
    }
    /** Registers a lookup whose empty key selects the automatic fallback. */
    private static void defaultLookup(String group, String suffix, String title, String lookup) {
        setting(group + ".Default" + suffix, group, "Default " + title, ConfigValueKind.Lookup, "").setTypeName(lookup);
    }
    /** Recognizes only registered commercial and finance selectors. */
    private static boolean optionalLookup(ConfigPropertyDef def) {
        if (def.kind() != ConfigValueKind.Lookup) {
            return false;
        }
        String name = def.name();
        if (DefaultFinancePaymentMethod.equals(name) || DefaultFinanceBankAccount.equals(name)) {
            return true;
        }
        for (String group : groups) {
            String prefix = group + ".Default";
            if (name.equals(prefix + "OriginTaxJurisdiction") || name.equals(prefix + "DestinationTaxJurisdiction")) {
                return true;
            }
            for (var field : Selector.values()) {
                if (name.equals(prefix + field.name())) {
                    return true;
                }
            }
        }
        return false;
    }
    /** Parses a positive invariant quantity for both settings validation and new lines. */
    static BigDecimal commercialQuantity(String value) {
        if (value == null) {
            return null;
        }
        // Invariant NumberStyles.Number permits one sign at either end. Only positive values qualify.
        var match = quantityPattern.matcher(value);
        if (!match.matches() || (match.group(1) != null && match.group(3) != null)) {
            return null;
        }
        var quantity = new BigDecimal(match.group(2).replace(",", ""));
        // System.Decimal stores a 96-bit coefficient and a scale from 0 to 28.
        int integerDigits = quantity.precision() - quantity.scale();
        int scale = Math.min(quantity.scale(), Math.min(28, 29 - integerDigits));
        for (; scale >= 0; scale--) {
            // Always round the original value to avoid double rounding near the coefficient limit.
            var rounded = quantity.setScale(scale, RoundingMode.HALF_EVEN);
            if (rounded.unscaledValue().bitLength() <= 96) {
                return rounded.signum() > 0 ? rounded : null;
            }
        }
        return null;
    }
    /** Applies configured selections followed by the preferred sample codes and stable code order. */
    static void applyCommercialDefaults(String group, DataRow row, UserContext context, SqlStore store) throws SQLException {
        for (var field : Selector.values()) {
            String configured = Config.getValue(group + ".Default" + field.name(), context, store);
            var params = new SqlParams().add("ConfiguredId", configured);
            String filter = field.filter();
            String preferred = "Code=:PreferredCode";
            String column = field.name() + "Id";
            if (field == Selector.CompanyBranch) {
                preferred = "IsPrimary<>0";
                filter += " and CompanyId=:CompanyId and (Id=:ConfiguredId or IsPrimary<>0)";
                params.add("CompanyId", context == null || context.companyId() == null
                        ? SystemSchema.DEFAULT_COMPANY_ID : context.companyId());
                column = "BranchId";
            } else {
                params.add("PreferredCode", field == Selector.CostCenter ? group.toUpperCase(Locale.ROOT) : field.preferredCode);
            }
            String sql = "select Id from " + field.name() + " where " + filter
                    + " order by case when Id=:ConfiguredId then 0 when " + preferred + " then 1 else 2 end, Code";
            row.set(column, store.selectResult(sql, null, params));
        }
        for (String direction : List.of("Origin", "Destination")) {
            String name = direction + "TaxJurisdiction";
            String configured = Config.getValue(group + ".Default" + name, context, store);
            row.set(name + "Id", store.selectResult("""
                    select Id from TaxJurisdiction where IsActive<>0
                    order by case when Id=:ConfiguredId then 0 when Code='GR' then 1 else 2 end, Code
                    """, null, new SqlParams().add("ConfiguredId", configured)));
        }
    }

    //  ● Resolvers
    /** Returns the contract required by each configurable class. */
    private static Class<?> resolverContract(String name) {
        return switch (name) {
            case "Sales.PriceResolverClassName", "Purchases.PriceResolverClassName" -> IPriceResolver.class;
            case "Sales.TaxResolverClassName", "Purchases.TaxResolverClassName" -> ITaxResolver.class;
            default -> null;
        };
    }
    /** Accepts only registered concrete implementations with a public store constructor. */
    private static <T> Constructor<? extends T> resolverConstructor(String name, String className, Class<T> contract) {
        var type = Strings.isBlank(className) ? null : TypeStore.find(Strings.trim(className));
        if (type != null && contract.isAssignableFrom(type) && Modifier.isPublic(type.getModifiers())
                && !Modifier.isAbstract(type.getModifiers()) && type.getTypeParameters().length == 0) {
            try {
                return type.asSubclass(contract).getConstructor(SqlStore.class);
            } catch (NoSuchMethodException ignored) {
                // Report the same configuration error as for an incompatible class.
            }
        }
        throw new IllegalArgumentException(name + " must identify a concrete " + contract.getSimpleName()
                + " class with a public SqlStore constructor.");
    }
    /** Creates the configured resolver using the document's store. */
    static <T> T createResolver(String name, Class<T> contract, UserContext context, SqlStore store) throws SQLException {
        var constructor = resolverConstructor(name, Config.getValue(name, context, store), contract);
        try {
            return constructor.newInstance(store);
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException("Cannot create the resolver for " + name, error);
        }
    }

    //  ● Access
    /** Requires an active account and administrative access for shared scopes. */
    private static boolean canEdit(ConfigScope scope, UserContext context) {
        var user = context == null ? null : context.currentUser();
        if (scope == null || user == null || !user.isActive() || Strings.isBlank(user.id())) {
            return false;
        }
        return scope == ConfigScope.User || (user.isAdmin() || user.isGod())
                && (scope == ConfigScope.System || !Strings.isBlank(context.companyId()));
    }
    /** Applies the application allowlist after checking the registered descriptor. */
    private static boolean isAvailable(ConfigPropertyDef def, UserContext context, ConfigScope scope) {
        if (def == null || !def.supportsScope(scope) || !def.canAccess(context)) {
            return false;
        }
        return switch (def.name()) {
            case Theme -> scope == ConfigScope.User;
            case "UseUsers" -> DevelopmentSettings.enabled && scope == ConfigScope.System;
            case OpenDashboardOnStartup, AllowZeroSalesUnitPrice, AllowZeroPurchaseUnitPrice,
                    "Sales.DefaultQuantity", "Purchases.DefaultQuantity" -> true;
            default -> optionalLookup(def) || resolverContract(def.name()) != null;
        };
    }
    /** Builds a list of the currently valid lookup keys. */
    private static Map<String, String> choices(ConfigPropertyDef def) throws SQLException {
        var result = new LinkedHashMap<String, String>();
        for (var item : DataRegistry.lookups().get(def.typeName()).create().getList()) {
            if (!item.isNullItem()) {
                result.put(item.value().toString(), item.displayText());
            }
        }
        if (optionalLookup(def)) {
            result.put("", "Automatic");
        }
        return result;
    }
    /** Resolves a missing value through the broader scopes. */
    private static String value(ConfigPropertyDef def, ConfigScope scope, UserContext context) throws SQLException {
        String value = Config.getValue(def.name(), scope, context);
        if (value == null || value.isEmpty()) {
            value = switch (scope) {
                case User -> Config.getValue(def.name(), context);
                case Company -> Config.getValue(def.name(), ConfigScope.System, context);
                case System -> null;
            };
        }
        return value == null || value.isEmpty() ? def.defaultValue() : value;
    }
    /** Checks a submitted setting against its server definition. */
    private static void validate(ConfigPropertyDef def, String value) throws SQLException {
        if (def.kind() == ConfigValueKind.Object && Strings.isBlank(def.editorClassName())) {
            throw new SecurityException("The requested setting is read-only.");
        }
        if (def.kind() != ConfigValueKind.Object && value != null && value.length() > 512) {
            throw new IllegalArgumentException("Invalid value for '" + def.titleKey() + "'.");
        }
        if (def.kind() == ConfigValueKind.Boolean) {
            String text = Strings.trim(value);
            if (!"true".equalsIgnoreCase(text) && !"false".equalsIgnoreCase(text)) {
                throw new IllegalArgumentException("Invalid value for '" + def.titleKey() + "'.");
            }
        }
        if ("Sales.DefaultQuantity".equals(def.name()) || "Purchases.DefaultQuantity".equals(def.name())) {
            if (commercialQuantity(value) == null) {
                throw new IllegalArgumentException("Invalid value for '" + def.titleKey() + "'.");
            }
        }
        var contract = resolverContract(def.name());
        if (contract != null) {
            resolverConstructor(def.name(), Strings.isBlank(value) ? def.defaultValue() : value, contract);
        }
        if (Theme.equals(def.name()) && (value == null || !themes.contains(value))) {
            throw new IllegalArgumentException("Invalid theme.");
        }
        if (def.kind() == ConfigValueKind.Lookup && !(value == null && optionalLookup(def)) && !choices(def).containsKey(value)) {
            throw new IllegalArgumentException("Invalid choice for '" + def.titleKey() + "'.");
        }
    }

    //  ● Construction
    /** Prevents instantiation. */
    private AppSettings() {
    }

    //  ● Preferences
    /** Returns the immutable theme names shared with the desktop client. */
    public static List<String> themes() {
        return themes;
    }
    /** Registers the desktop theme for user settings and system fallback. */
    public static void registerDesktopPreferences() {
        var def = DataRegistry.addConfigProperty(Theme);
        def.setTitleKey("Theme");
        def.setGroupName("Appearance").setKind(ConfigValueKind.String)
                .setScopes(EnumSet.of(ConfigScope.System, ConfigScope.User)).setDefaultValue("Dark");
        setting(OpenDashboardOnStartup, "Appearance", "Open Dashboard on Startup", ConfigValueKind.Boolean, "false")
                .setScopes(EnumSet.of(ConfigScope.User));
        if (DevelopmentSettings.enabled) {
            setting("UseUsers", "Mini ERP", "Use Users", ConfigValueKind.Boolean, "false");
        }
    }
    /** Registers commercial selectors, resolver classes and pricing options for both families. */
    public static void registerCommercialSettings() {
        for (var field : Selector.values()) {
            String lookup = "CommercialDefault" + field.name();
            lookup(lookup, field.name(), field.filter());
            for (String group : groups) {
                defaultLookup(group, field.name(), field.title, lookup);
            }
        }
        lookup("CommercialDefaultTaxJurisdiction", "TaxJurisdiction", "IsActive<>0");
        for (String group : groups) {
            for (String direction : List.of("Origin", "Destination")) {
                defaultLookup(group, direction + "TaxJurisdiction", direction + " Tax Jurisdiction", "CommercialDefaultTaxJurisdiction");
            }
        }
        defaultLookup("Finance", "PaymentMethod", "Payment Method", "CommercialDefaultPaymentMethod");
        lookup("FinanceDefaultCompanyBankAccount", "CompanyBankAccount", "IsActive<>0");
        defaultLookup("Finance", "CompanyBankAccount", "Company Bank Account", "FinanceDefaultCompanyBankAccount");
        TypeStore.register(SalesPriceResolver.class);
        TypeStore.register(PurchasePriceResolver.class);
        TypeStore.register(TaxResolver.class);
        for (String group : groups) {
            setting(group + ".DefaultQuantity", group, "Default Line Quantity", ConfigValueKind.Decimal, "1");
        }
        for (String group : groups) {
            Class<?> type = group.equals("Sales") ? SalesPriceResolver.class : PurchasePriceResolver.class;
            setting(group + ".PriceResolverClassName", group, "Price Resolver Class", ConfigValueKind.String, type.getName());
        }
        for (String group : groups) {
            setting(group + ".TaxResolverClassName", group, "Tax Resolver Class", ConfigValueKind.String, TaxResolver.class.getName());
        }
        for (String group : groups) {
            setting(group + ".AllowZeroUnitPrice", group, "Allow Zero Unit Price", ConfigValueKind.Boolean, "false");
        }
    }

    //  ● Dialog packets
    /** Exports settings available to the authenticated user. */
    public static String loadJson(UserContext context) throws SQLException {
        var packet = new ConfigDialogPacket();
        for (var scope : List.of(ConfigScope.User, ConfigScope.Company, ConfigScope.System)) {
            if (canEdit(scope, context)) {
                var entries = new ArrayList<ConfigDialogEntry>();
                for (var def : DataRegistry.configProperties()) {
                    if (isAvailable(def, context, scope)) {
                        var items = def.kind() == ConfigValueKind.Lookup ? choices(def) : null;
                        String value = value(def, scope, context);
                        if (optionalLookup(def) && !items.containsKey(value)) {
                            value = "";
                        }
                        entries.add(new ConfigDialogEntry(def, value, items));
                    }
                }
                packet.scopes().put(scope, entries.toArray(ConfigDialogEntry[]::new));
            }
        }
        return Json.serialize(packet);
    }
    /** Validates the entire submitted set before the first write. */
    public static void saveJson(String text, UserContext context) throws SQLException {
        var changes = Json.deserialize(text, ConfigDialogChanges.class);
        if (changes == null) {
            throw new IllegalArgumentException("Settings changes are required.");
        }
        if (changes.values() == null || !canEdit(changes.scope(), context)) {
            throw new SecurityException("Access denied to the selected settings scope.");
        }
        for (var entry : changes.values().entrySet()) {
            var def = DataRegistry.configProperties().find(entry.getKey());
            if (!isAvailable(def, context, changes.scope())) {
                throw new SecurityException("Access denied to the requested setting.");
            }
            validate(def, entry.getValue());
        }
        for (var entry : changes.values().entrySet()) {
            String name = DataRegistry.configProperties().get(entry.getKey()).name();
            String value = resolverContract(name) == null ? entry.getValue() : Strings.trim(entry.getValue());
            Config.setValue(name, value, changes.scope(), context);
        }
    }
}
