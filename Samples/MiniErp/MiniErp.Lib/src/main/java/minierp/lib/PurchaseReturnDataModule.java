/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package minierp.lib;

import java.sql.SQLException;

import tripous.data.DataRow;
import tripous.data.SqlTransactionContext;

/** Maintains purchase returns. */
public final class PurchaseReturnDataModule extends PurchaseStockDataModule {
    //  ● Construction
    /** Creates a purchase return module for the registry. */
    public PurchaseReturnDataModule() {
    }

    //  ● Document type
    /** Returns the installed purchase return type. */
    @Override
    protected String draftDocumentTypeId() throws SQLException {
        return resolveDocumentTypeId("PUR-RET");
    }

    //  ● Posting
    /** Updates the source document in the same transaction as the posting effects. */
    @Override
    protected void onDocumentPosted(SqlTransactionContext transaction, String code, DataRow documentType) throws SQLException {
        if (!currentRow().isNull("SourceId")) {
            updateSourceQuantities(transaction, "PUR-DN", "ReturnedQuantity");
        }
        super.onDocumentPosted(transaction, code, documentType);
    }
}
