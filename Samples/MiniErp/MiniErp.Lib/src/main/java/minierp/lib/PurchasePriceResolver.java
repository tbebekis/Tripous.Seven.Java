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
import java.util.Objects;

import minierp.common.IPriceResolver;
import minierp.common.PriceResolveArgs;
import minierp.common.PriceResult;
import minierp.common.TradeType;
import tripous.Strings;
import tripous.data.SqlParams;
import tripous.data.SqlStore;

/** Resolves purchase prices using the document's connection. */
public final class PurchasePriceResolver implements IPriceResolver {
    private final SqlStore store;

    //  ● Construction
    /** Uses the caller's store for price queries. */
    public PurchasePriceResolver(SqlStore store) {
        this.store = Objects.requireNonNull(store);
    }

    //  ● Resolution
    /** Converts the selected or default supplier's last cost to the transaction unit. */
    @Override
    public PriceResult resolve(PriceResolveArgs args) throws SQLException {
        Objects.requireNonNull(args);
        var result = new PriceResult();
        if (args.tradeType() != TradeType.Purchases || Strings.isBlank(args.productId())
                || args.unitRatio() == null || args.unitRatio().signum() <= 0) {
            return result;
        }
        var price = store.selectResults("""
                select Id, SupplierId, LastCost from ProductSupplier
                where IsActive<>0 and ProductId=:ProductId and LastCost is not null
                  and (SupplierId=:SupplierId or IsDefault<>0)
                order by case when SupplierId=:SupplierId then 0 else 1 end,
                         case when IsDefault<>0 then 1 else 0 end desc, Id
                """, new SqlParams().add("ProductId", args.productId()).add("SupplierId", args.personId()));
        if (price != null) {
            result.setIsFound(true);
            result.setPriceListId((String) price.get("Id"));
            result.setCustomerId((String) price.get("SupplierId"));
            result.setUnitPrice(new BigDecimal(price.get("LastCost").toString()).multiply(args.unitRatio()));
        }
        return result;
    }
}
