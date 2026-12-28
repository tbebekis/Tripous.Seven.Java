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

/** Maintains sales cancellations. */
public final class SalesCancellationDataModule extends SalesDataModule {
    //  ● Construction
    /** Creates a sales cancellation module for the registry. */
    public SalesCancellationDataModule() {
    }

    //  ● Document type
    /** Returns the installed sales cancellation type. */
    @Override
    protected String draftDocumentTypeId() throws SQLException {
        return resolveDocumentTypeId("SAL-CANCEL");
    }

    //  ● Posting
    /** Updates the source document in the same transaction as the posting effects. */
    @Override
    protected void onDocumentPosted(SqlTransactionContext transaction, String code, DataRow documentType) throws SQLException {
        cancelSourceInvoice(transaction, documentType);
        super.onDocumentPosted(transaction, code, documentType);
    }
}
