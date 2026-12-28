/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package minierp.common;

import java.math.BigDecimal;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.List;
import java.util.function.IntFunction;
import java.util.function.ToIntFunction;

import org.junit.jupiter.api.Test;
import tripous.Json;
import tripous.data.DataColumn;
import tripous.data.DataTable;

import static org.junit.jupiter.api.Assertions.*;

/** Verifies the Mini ERP contracts independently of a database or desktop. */
class CommonTest {
    //  ● Stored codes
    /** Checks every stored code against its expected name and rejects undefined values. */
    private static <E extends Enum<E>> void checkCodes(E[] members, ToIntFunction<E> code,
                                                       IntFunction<E> resolve, String names) {
        String[] expected = names.split(" ");
        assertEquals(expected.length, members.length);
        for (int i = 0; i < expected.length; i++) {
            var member = resolve.apply(i);
            assertEquals(expected[i], member.name());
            assertEquals(i, code.applyAsInt(member));
        }
        assertThrows(IllegalArgumentException.class, () -> resolve.apply(-1));
        assertThrows(IllegalArgumentException.class, () -> resolve.apply(expected.length));
    }
    /** Preserves the numeric mapping of all nine business enums. */
    @Test
    void storedValues() {
        checkCodes(AccountType.values(), AccountType::value, AccountType::fromValue, "None Asset Liability Equity Revenue Expense");
        checkCodes(AssetStatus.values(), AssetStatus::value, AssetStatus::fromValue, "None Draft Active Disposed Sold Scrapped");
        checkCodes(NormalBalance.values(), NormalBalance::value, NormalBalance::fromValue, "None Debit Credit");
        checkCodes(StockTradeOperation.values(), StockTradeOperation::value, StockTradeOperation::fromValue,
                "None Transfer Receipt Issue");
        checkCodes(TaxCalculationType.values(), TaxCalculationType::value, TaxCalculationType::fromValue,
                "None Percentage TaxOnTax");
        checkCodes(TaxType.values(), TaxType::value, TaxType::fromValue, "None Vat SalesTax Gst Other");
        checkCodes(TradeLineType.values(), TradeLineType::value, TradeLineType::fromValue, "None Item Service");
        checkCodes(TradeStatus.values(), TradeStatus::value, TradeStatus::fromValue, "None Draft Posted Cancelled Completed");
        checkCodes(TradeType.values(), TradeType::value, TradeType::fromValue, "None Sales Purchases Warehouse Financial Accounting");
    }

    //  ● Resolver contracts
    /** Keeps unset dates distinct from explicit dates and preserves decimal quantities. */
    @Test
    void pricing() throws SQLException {
        var args = new PriceResolveArgs();
        assertNull(args.tradeDate());
        assertEquals(TradeType.None, args.tradeType());
        assertEquals("", args.priceListTypeId());
        assertEquals(BigDecimal.ZERO, args.unitRatio());
        args.setTradeDate(LocalDateTime.of(2026, 12, 28, 12, 15));
        args.setTradeType(TradeType.Sales);
        args.setQuantity(new BigDecimal("3.125"));
        IPriceResolver resolver = request -> {
            assertEquals(args.tradeDate(), request.tradeDate());
            assertEquals(TradeType.Sales, request.tradeType());
            var result = new PriceResult();
            result.setIsFound(true);
            result.setMinQuantity(request.quantity());
            result.setUnitPrice(new BigDecimal("123456789012345.6789"));
            return result;
        };
        var price = resolver.resolve(Json.deserialize(Json.serialize(args), PriceResolveArgs.class));
        var copy = Json.deserialize(Json.serialize(price), PriceResult.class);
        assertTrue(copy.isFound());
        assertEquals(args.quantity(), copy.minQuantity());
        assertEquals(price.unitPrice(), copy.unitPrice());
    }
    /** Keeps addresses and component lists independent for each request and response. */
    @Test
    void taxes() throws SQLException {
        var args = new TaxResolveArgs();
        assertNull(args.tradeDate());
        args.originAddress().setCountryId("GR");
        assertNull(args.destinationAddress().countryId());
        assertNull(new TaxResolveArgs().originAddress().countryId());
        args.setTaxableAmount(new BigDecimal("123.45"));
        ITaxResolver resolver = request -> {
            assertEquals("GR", request.originAddress().countryId());
            var result = new TaxResult();
            var component = new TaxComponent();
            assertEquals(TaxCalculationType.None, component.taxCalculationType());
            component.setTaxCalculationType(TaxCalculationType.Percentage);
            component.setTaxableAmount(request.taxableAmount());
            result.components().add(component);
            return result;
        };
        var taxes = resolver.resolve(Json.deserialize(Json.serialize(args), TaxResolveArgs.class));
        assertTrue(new TaxResult().components().isEmpty());
        var copy = Json.deserialize(Json.serialize(taxes), TaxResult.class);
        assertEquals(1, copy.components().size());
        var component = copy.components().getFirst();
        assertEquals(TaxCalculationType.Percentage, component.taxCalculationType());
        assertEquals(args.taxableAmount(), component.taxableAmount());
    }
    /** Both contracts allow database errors to reach the caller. */
    @Test
    void resolverFailures() {
        var error = new SQLException("Test failure");
        IPriceResolver prices = args -> { throw error; };
        ITaxResolver taxes = args -> { throw error; };
        assertSame(error, assertThrows(SQLException.class, () -> prices.resolve(new PriceResolveArgs())));
        assertSame(error, assertThrows(SQLException.class, () -> taxes.resolve(new TaxResolveArgs())));
    }

    //  ● Commercial units
    /** Includes the base unit and distinct active alternatives with positive ratios. */
    @Test
    void applicableUnits() {
        try (var tblProducts = new DataTable(); var tblUnits = new DataTable()) {
            tblProducts.addColumn(new DataColumn<>("PrimaryUnitOfMeasureId", String.class));
            var product = tblProducts.loadRow("Each");
            tblUnits.addColumn(new DataColumn<>("UnitId", String.class));
            tblUnits.addColumn(new DataColumn<>("IsActive", Integer.class));
            tblUnits.addColumn(new DataColumn<>("Ratio", BigDecimal.class));
            tblUnits.loadRow("EACH", 1, BigDecimal.TEN);
            tblUnits.loadRow("Box", -2, new BigDecimal("0.001"));
            tblUnits.loadRow("box", 1, BigDecimal.ONE);
            tblUnits.loadRow("Inactive", 0, BigDecimal.ONE);
            tblUnits.loadRow("Unset", null, BigDecimal.ONE);
            tblUnits.loadRow("Zero", 1, BigDecimal.ZERO);
            tblUnits.loadRow("Negative", 1, BigDecimal.ONE.negate());
            tblUnits.loadRow("Missing", 1, null);
            tblUnits.loadRow(null, 1, BigDecimal.ONE);
            tblUnits.deleteRow(tblUnits.loadRow("Deleted", 1, BigDecimal.ONE));
            var units = ProductUnits.getApplicableIds(product, tblUnits.rows());
            assertEquals(2, units.size());
            assertTrue(units.containsAll(List.of("each", "BOX")));
            assertTrue(units.stream().anyMatch("Each"::equals));
            assertTrue(ProductUnits.getApplicableIds(null, List.of()).isEmpty());
            assertTrue(ProductUnits.getApplicableIds(tblProducts.loadRow("\u00a0"), List.of()).isEmpty());
        }
    }
}
