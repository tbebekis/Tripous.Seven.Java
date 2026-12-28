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

/** Maintains purchase cancellations. */
public final class PurchaseCancellationDataModule extends PurchaseDataModule {
    //  ● Construction
    /** Creates a purchase cancellation module for the registry. */
    public PurchaseCancellationDataModule() {
    }

    //  ● Document type
    /** Returns the installed purchase cancellation type. */
    @Override
    protected String draftDocumentTypeId() throws SQLException {
        return resolveDocumentTypeId("PUR-CANCEL");
    }

    //  ● Posting
    /** Updates the source document in the same transaction as the posting effects. */
    @Override
    protected void onDocumentPosted(SqlTransactionContext transaction, String code, DataRow documentType) throws SQLException {
        cancelSourceInvoice(transaction, documentType);
        super.onDocumentPosted(transaction, code, documentType);
    }
}
