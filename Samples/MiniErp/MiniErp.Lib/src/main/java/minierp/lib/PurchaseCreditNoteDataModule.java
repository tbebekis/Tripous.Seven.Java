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

/** Maintains purchase credit notes. */
public final class PurchaseCreditNoteDataModule extends PurchaseDataModule {
    //  ● Construction
    /** Creates a purchase credit note module for the registry. */
    public PurchaseCreditNoteDataModule() {
    }

    //  ● Document type
    /** Returns the installed purchase credit note type. */
    @Override
    protected String draftDocumentTypeId() throws SQLException {
        return resolveDocumentTypeId("PUR-CN");
    }

    //  ● Posting
    /** Updates the source document in the same transaction as the posting effects. */
    @Override
    protected void onDocumentPosted(SqlTransactionContext transaction, String code, DataRow documentType) throws SQLException {
        if (!currentRow().isNull("SourceId")) {
            updateSourceQuantities(transaction, "PUR-INV", "CreditedQuantity");
        }
        super.onDocumentPosted(transaction, code, documentType);
    }
}
