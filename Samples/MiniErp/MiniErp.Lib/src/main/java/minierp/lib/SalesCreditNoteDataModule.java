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

/** Maintains sales credit notes. */
public final class SalesCreditNoteDataModule extends SalesDataModule {
    //  ● Construction
    /** Creates a sales credit note module for the registry. */
    public SalesCreditNoteDataModule() {
    }

    //  ● Document type
    /** Returns the installed sales credit note type. */
    @Override
    protected String draftDocumentTypeId() throws SQLException {
        return resolveDocumentTypeId("SAL-CN");
    }

    //  ● Posting
    /** Updates the source document in the same transaction as the posting effects. */
    @Override
    protected void onDocumentPosted(SqlTransactionContext transaction, String code, DataRow documentType) throws SQLException {
        if (!currentRow().isNull("SourceId")) {
            updateSourceQuantities(transaction, "SAL-INV", "CreditedQuantity");
        }
        super.onDocumentPosted(transaction, code, documentType);
    }
}
