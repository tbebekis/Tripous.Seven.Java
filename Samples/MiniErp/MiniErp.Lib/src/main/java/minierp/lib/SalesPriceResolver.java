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

import minierp.common.IPriceResolver;
import minierp.common.PriceResolveArgs;
import minierp.common.PriceResult;
import minierp.common.TradeType;
import tripous.Strings;
import tripous.Sys;
import tripous.data.SqlParams;
import tripous.data.SqlStore;

/** Resolves sales prices using the document's connection. */
public final class SalesPriceResolver implements IPriceResolver {
    private final SqlStore store;

    //  ● Construction
    /** Uses the caller's store for price queries. */
    public SalesPriceResolver(SqlStore store) {
        this.store = Objects.requireNonNull(store);
    }

    //  ● Resolution
    /** Prefers customer prices, then the best quantity break and most recent effective date. */
    @Override
    public PriceResult resolve(PriceResolveArgs args) throws SQLException {
        Objects.requireNonNull(args);
        var result = new PriceResult();
        if (args.tradeType() != TradeType.Sales || Strings.isBlank(args.productId())
                || Strings.isBlank(args.priceListTypeId()) || Strings.isBlank(args.currencyId())) {
            return result;
        }
        var price = store.selectResults("""
                select P.Id, P.PriceListTypeId, P.DiscountCategoryId, P.CustomerId,
                       P.MinQuantity, P.UnitPrice, T.CurrencyId, T.IsTaxIncluded
                from PriceList P
                join PriceListType T on T.Id=P.PriceListTypeId
                join Product Product on Product.Id=P.ProductId
                where P.IsActive<>0 and T.IsActive<>0
                  and P.PriceListTypeId=:TypeId and P.ProductId=:ProductId and T.CurrencyId=:CurrencyId
                  and P.UnitOfMeasureId=coalesce(:UnitId, Product.PrimaryUnitOfMeasureId)
                  and P.MinQuantity<=:Quantity
                  and (P.CustomerId=:CustomerId or P.CustomerId is null)
                  and (P.ValidFrom is null or P.ValidFrom<=:Date)
                  and (P.ValidTo is null or P.ValidTo>=:Date)
                order by case when P.CustomerId=:CustomerId then 0 else 1 end,
                         P.MinQuantity desc, case when P.ValidFrom is null then 1 else 0 end, P.ValidFrom desc, P.Id
                """, new SqlParams().add("TypeId", args.priceListTypeId()).add("ProductId", args.productId())
                .add("CurrencyId", args.currencyId()).add("UnitId", Strings.isBlank(args.unitOfMeasureId()) ? null : args.unitOfMeasureId())
                .add("Quantity", args.quantity().abs()).add("CustomerId", args.personId())
                .add("Date", args.tradeDate() == null ? LocalDate.now() : args.tradeDate().toLocalDate()));
        if (price != null) {
            result.setIsFound(true);
            result.setPriceListId((String) price.get("Id"));
            result.setPriceListTypeId((String) price.get("PriceListTypeId"));
            result.setDiscountCategoryId((String) price.get("DiscountCategoryId"));
            result.setCustomerId((String) price.get("CustomerId"));
            result.setCurrencyId((String) price.get("CurrencyId"));
            result.setMinQuantity(new BigDecimal(price.get("MinQuantity").toString()));
            result.setUnitPrice(new BigDecimal(price.get("UnitPrice").toString()));
            result.setIsTaxIncluded(Sys.toBoolean(price.get("IsTaxIncluded")));
        }
        return result;
    }
}
