/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package minierp.lib;

import java.sql.SQLException;

import minierp.common.TradeType;
import tripous.data.*;

/** Searches open invoice movements for the partner and currency of a payment. */
public final class PaymentSettlementFinanceMovementLocator extends Locator {
    //  ● Payment context
    /** Returns the current payment header for a settlement detail row, if available. */
    private static DataRow paymentHeader(LocatorContext context) {
        if (context.params().get("Row") instanceof DataRow row && row.table() instanceof MemTable tbl
                && tbl.master() != null) {
            return tbl.master().currentRow();
        }
        return null;
    }

    //  ● Construction
    /** Creates a settlement locator for TypeStore. */
    public PaymentSettlementFinanceMovementLocator() {
    }

    //  ● Execution
    /** Filters browsing by the payment header while allowing existing links to resolve by key. */
    @Override
    public LocatorResult execute(LocatorDef definition, LocatorRequest request) throws SQLException {
        boolean byKey = request.keyValue() != null;
        var header = byKey ? null : paymentHeader(request.context());
        if (!byKey && (header == null || header.isNull("PersonId") || header.isNull("CurrencyId"))) {
            var result = new LocatorResult();
            result.setStatus(LocatorResultStatus.InvalidRequest);
            result.setMessage("Select the payment partner and currency first.");
            return result;
        }
        var context = new LocatorContext(definition.name());
        var params = context.params();
        var input = request.context().params();
        if (input.containsKey("ConnectionName")) {
            params.put("ConnectionName", input.get("ConnectionName"));
        }
        int kind = header == null || header.isNull("PartnerTradeTypeId")
                ? 0 : ((Number) header.get("PartnerTradeTypeId")).intValue();
        params.put("ByKey", byKey ? 1 : 0);
        params.put("PartnerId", header == null ? null : header.get("PersonId"));
        params.put("CurrencyId", header == null ? null : header.get("CurrencyId"));
        params.put("PartnerTradeType", kind);
        params.put("Direction", kind == TradeType.Purchases.value() ? -1 : 1);

        var query = new LocatorRequest();
        query.setContext(context);
        query.setKeyValue(request.keyValue());
        query.setSearchTerm(request.searchTerm());
        query.setSearchField(request.searchField());
        query.setMultiRow(request.isMultiRow());
        return super.execute(definition, query);
    }
}
