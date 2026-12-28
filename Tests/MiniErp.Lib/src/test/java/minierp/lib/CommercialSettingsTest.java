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
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import minierp.common.*;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tripous.AppUser;
import tripous.Json;
import tripous.UserContext;
import tripous.UserLevel;
import tripous.data.*;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises Mini ERP pricing, commercial defaults and settings packets with SQLite. */
class CommercialSettingsTest extends RegistryVersion2Fixture {
    private final String previousConnection = DbConfig.defaultConnectionName();
    private static final String priceSetting = "Sales.PriceResolverClassName";
    private static final String quantity = "Sales.DefaultQuantity";

    //  ● Fixture
    /** Makes the private SQLite database available to settings and lookup queries. */
    @BeforeEach
    void prepareSettings() throws SQLException {
        DbConfig.setDefaultConnectionName(DataRegistry.modules().get("StockTrade").connectionName());
        context = new UserContext(context.currentUser(), store().stringResult("select CompanyId from Warehouse where Code='WH-000001'"));
        AppSettings.registerDesktopPreferences();
    }
    /** Restores the previous global connection name. */
    @AfterEach
    void restoreConnection() {
        DbConfig.setDefaultConnectionName(previousConnection);
    }
    /** Creates arguments for the sample coffee machine. */
    private PriceResolveArgs args(TradeType type) throws SQLException {
        var args = new PriceResolveArgs();
        args.setTradeType(type);
        args.setProductId(store().stringResult("select Id from Product where Code='000001'"));
        args.setCurrencyId(store().stringResult("select Id from Currency where Code='EUR'"));
        args.setPriceListTypeId(store().stringResult("select Id from PriceListType where Code='WHOLESALE'"));
        args.setQuantity(BigDecimal.ONE);
        args.setUnitRatio(BigDecimal.ONE);
        args.setTradeDate(LocalDate.of(2026, 1, 1).atTime(12, 0));
        return args;
    }
    /** Submits the same packet as the settings dialog. */
    private void save(ConfigScope scope, Map<String, String> values) throws SQLException {
        AppSettings.saveJson(Json.serialize(new ConfigDialogChanges(scope, values)), context);
    }
    /** Reads the settings as received by a client. */
    private ConfigDialogPacket packet() throws SQLException {
        return Json.deserialize(AppSettings.loadJson(context), ConfigDialogPacket.class);
    }
    /** Finds the requested system setting. */
    private ConfigDialogEntry entry(String name) throws SQLException {
        return Arrays.stream(packet().scopes().get(ConfigScope.System))
                .filter(item -> name.equals(item.definition().name())).findFirst().orElseThrow();
    }

    //  ● Prices
    /** Verifies date boundaries, primary unit fallback, quantity breaks and customer priority. */
    @Test
    void sales() throws SQLException {
        var resolver = AppSettings.createResolver(priceSetting, IPriceResolver.class, context, store());
        assertInstanceOf(SalesPriceResolver.class, resolver);
        var args = args(TradeType.Sales);
        var price = resolver.resolve(args);
        assertTrue(price.isFound());
        assertEquals(0, new BigDecimal("229").compareTo(price.unitPrice()));
        assertFalse(price.isTaxIncluded());
        var retail = args(TradeType.Sales);
        retail.setPriceListTypeId(store().stringResult("select Id from PriceListType where Code='RETAIL'"));
        var retailPrice = resolver.resolve(retail);
        assertTrue(retailPrice.isTaxIncluded());
        assertEquals(0, new BigDecimal("249").compareTo(retailPrice.unitPrice()));
        var customer = store().stringResult("select Id from Person where Id not in (select CustomerId from PriceList where CustomerId is not null)");
        store().execSql("""
                insert into PriceList(Id, PriceListTypeId, ProductId, UnitOfMeasureId, MinQuantity, UnitPrice, IsActive)
                select 'break', PriceListTypeId, ProductId, UnitOfMeasureId, 10, 200, 1 from PriceList where Id=:Id
                """, new SqlParams().add("Id", price.priceListId()));
        store().execSql("""
                insert into PriceList(Id, PriceListTypeId, ProductId, UnitOfMeasureId, CustomerId, MinQuantity,
                    UnitPrice, ValidFrom, ValidTo, IsActive)
                select 'special', PriceListTypeId, ProductId, UnitOfMeasureId, :Customer, 1, 195, :Day, :Day, 1
                from PriceList where Id=:Id
                """, new SqlParams().add("Id", price.priceListId()).add("Customer", customer).add("Day", args.tradeDate().toLocalDate()));
        args.setQuantity(BigDecimal.TEN.negate());
        assertEquals("break", resolver.resolve(args).priceListId());
        args.setPersonId(customer);
        assertEquals("special", resolver.resolve(args).priceListId());
        args.setTradeDate(args.tradeDate().plusDays(1));
        assertEquals("break", resolver.resolve(args).priceListId());
        args.setUnitOfMeasureId("unknown");
        assertFalse(resolver.resolve(args).isFound());
        args.setUnitOfMeasureId(null);
        args.setCurrencyId("unknown");
        assertFalse(resolver.resolve(args).isFound());
    }
    /** The selected supplier takes precedence over the default, with cost per transaction unit. */
    @Test
    void purchases() throws SQLException {
        var resolver = AppSettings.createResolver("Purchases.PriceResolverClassName", IPriceResolver.class, context, store());
        assertInstanceOf(PurchasePriceResolver.class, resolver);
        var args = args(TradeType.Purchases);
        args.setUnitRatio(new BigDecimal("12"));
        assertEquals(0, new BigDecimal("2100").compareTo(resolver.resolve(args).unitPrice()));
        var supplier = store().stringResult("select SupplierId from ProductSupplier where LastCost=11.2");
        store().execSql("""
                insert into ProductSupplier(Id, ProductId, SupplierId, LastCost, IsDefault, IsActive)
                values ('selected', :Product, :Supplier, 150.25, 0, 1)
                """, new SqlParams().add("Product", args.productId()).add("Supplier", supplier));
        args.setPersonId(supplier);
        var price = resolver.resolve(args);
        assertEquals(supplier, price.customerId());
        assertEquals(0, new BigDecimal("1803").compareTo(price.unitPrice()));
        store().execSql("update ProductSupplier set IsActive=0 where Id='selected'");
        assertEquals(0, new BigDecimal("2100").compareTo(resolver.resolve(args).unitPrice()));
        args.setUnitRatio(BigDecimal.ZERO);
        assertFalse(resolver.resolve(args).isFound());
    }

    //  ● Configuration
    /** Verifies resolver overrides and restoration of the application default. */
    @Test
    void resolvers() throws SQLException {
        assertInstanceOf(TaxResolver.class, AppSettings.createResolver("Purchases.TaxResolverClassName", ITaxResolver.class, context, store()));
        save(ConfigScope.System, Map.of(priceSetting, "  " + PurchasePriceResolver.class.getName() + " "));
        assertInstanceOf(PurchasePriceResolver.class, AppSettings.createResolver(priceSetting, IPriceResolver.class, context, store()));
        save(ConfigScope.System, Map.of(priceSetting, ""));
        assertInstanceOf(SalesPriceResolver.class, AppSettings.createResolver(priceSetting, IPriceResolver.class, context, store()));
        for (String invalid : List.of("unknown", TaxResolver.class.getName(), String.class.getName())) {
            assertThrows(IllegalArgumentException.class, () -> save(ConfigScope.System, Map.of(priceSetting, invalid)));
        }
    }
    /** A missing changes packet is an argument error even before checking scope access. */
    @Test
    void missingChanges() {
        var error = assertThrows(IllegalArgumentException.class, () -> AppSettings.saveJson("null", context));
        assertEquals("Settings changes are required.", error.getMessage());
    }
    /** Matches invariant decimal syntax, the 96-bit limit and rounding to the nearest even digit. */
    @Test
    void commercialQuantities() throws SQLException {
        String maximum = "79228162514264337593543950335";
        assertEquals(new BigDecimal(maximum), AppSettings.commercialQuantity(maximum + ".4"));
        assertEquals(new BigDecimal("7922816251426433759354395034"), AppSettings.commercialQuantity("7922816251426433759354395033.55"));
        assertEquals(new BigDecimal("1.1234567890123456789012345678"), AppSettings.commercialQuantity("1.12345678901234567890123456785"));
        assertEquals(new BigDecimal("1E-28"), AppSettings.commercialQuantity("0." + "0".repeat(28) + "6"));
        assertEquals(new BigDecimal("0.5"), AppSettings.commercialQuantity("\t+.5 "));
        assertNull(AppSettings.commercialQuantity(null));
        for (String invalid : List.of(maximum + ".5", "0." + "0".repeat(28) + "5", "1e2", "+1+", "1-", "1\u00a0", "+ 1", "1.2,3")) {
            assertThrows(IllegalArgumentException.class, () -> save(ConfigScope.System, Map.of(quantity, invalid)), invalid);
        }
        save(ConfigScope.System, Map.of(quantity, "1,200.5 +"));
        assertEquals("1,200.5 +", Config.getValue(quantity, context));
    }
    /** Invalid settings reject the whole packet before the first write. */
    @Test
    void invalidChanges() throws SQLException {
        var values = new LinkedHashMap<String, String>();
        values.put(AppSettings.AllowZeroSalesUnitPrice, "true");
        values.put(quantity, "-1");
        assertThrows(IllegalArgumentException.class, () -> save(ConfigScope.System, values));
        assertEquals("false", Config.getValue(AppSettings.AllowZeroSalesUnitPrice, context));
        assertThrows(IllegalArgumentException.class, () -> save(ConfigScope.System, Map.of(quantity, "0")));
        assertThrows(IllegalArgumentException.class, () -> save(ConfigScope.System, Map.of("Sales.DefaultCurrency", "unknown")));
        assertThrows(IllegalArgumentException.class, () -> save(ConfigScope.User, Map.of(AppSettings.Theme, "unknown")));
        assertThrows(SecurityException.class, () -> save(ConfigScope.System, Map.of(AppSettings.Theme, "Dark")));
        save(ConfigScope.System, Map.of(quantity, "1.25"));
        assertEquals("1.25", Config.getValue(quantity, context));
    }
    /** Only administrators can edit shared preferences and only development exposes UseUsers. */
    @Test
    void scopes() throws SQLException {
        var scopes = packet().scopes();
        assertEquals(DevelopmentSettings.enabled ? 31 : 30, scopes.get(ConfigScope.System).length);
        assertEquals(DevelopmentSettings.enabled, DataRegistry.configProperties().find("UseUsers") != null);
        assertEquals(2, scopes.get(ConfigScope.User).length);
        save(ConfigScope.User, Map.of(AppSettings.Theme, "Slate", AppSettings.OpenDashboardOnStartup, "true"));
        assertEquals("Slate", Config.getValue(AppSettings.Theme, context));
        context = new UserContext(AppUser.builder().id(context.currentUser().id()).isActive(true).userLevel(UserLevel.User).build());
        assertEquals(List.of(ConfigScope.User), List.copyOf(packet().scopes().keySet()));
        assertThrows(SecurityException.class, () -> save(ConfigScope.System, Map.of(quantity, "2")));
        context = null;
        assertTrue(packet().scopes().isEmpty());
    }
    /** Verifies configured, inactive and automatic selections for a new commercial row. */
    @Test
    void defaults() throws SQLException {
        String name = "Sales.DefaultWarehouse";
        String chosen = store().stringResult("select Id from Warehouse where Code='WH-000002'");
        save(ConfigScope.System, Map.of(name, chosen));
        assertEquals(chosen, entry(name).value());
        assertEquals("Automatic", entry(name).choices().get(""));
        try (var tbl = store().select("select * from Trade where 1=0")) {
            var row = tbl.newRow();
            AppSettings.applyCommercialDefaults("Sales", row, context, store());
            assertEquals(chosen, row.get("WarehouseId"));
            assertEquals(store().stringResult("select Id from Currency where Code='EUR'"), row.get("CurrencyId"));
            assertEquals(store().stringResult("select Id from TaxJurisdiction where Code='GR'"), row.get("OriginTaxJurisdictionId"));
            assertNotNull(row.get("BranchId"));
            store().execSql("update Warehouse set IsActive=0 where Code='WH-000002'");
            assertEquals("", entry(name).value());
            AppSettings.applyCommercialDefaults("Sales", row, context, store());
            assertEquals(store().stringResult("select Id from Warehouse where Code='WH-000001'"), row.get("WarehouseId"));
            save(ConfigScope.System, Map.of(name, ""));
            AppSettings.applyCommercialDefaults("Purchases", row, context, store());
            assertEquals(store().stringResult("select Id from CostCenter where Code='PURCHASES'"), row.get("CostCenterId"));
        }
    }
}
