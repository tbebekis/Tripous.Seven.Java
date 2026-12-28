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

/** Maintains sales returns. */
public final class SalesReturnDataModule extends SalesStockDataModule {
    //  ● Construction
    /** Creates a sales return module for the registry. */
    public SalesReturnDataModule() {
    }

    //  ● Document type
    /** Returns the installed sales return type. */
    @Override
    protected String draftDocumentTypeId() throws SQLException {
        return resolveDocumentTypeId("SAL-RET");
    }

    //  ● Posting
    /** Updates the source document in the same transaction as the posting effects. */
    @Override
    protected void onDocumentPosted(SqlTransactionContext transaction, String code, DataRow documentType) throws SQLException {
        if (!currentRow().isNull("SourceId")) {
            updateSourceQuantities(transaction, "SAL-DN", "ReturnedQuantity");
        }
        super.onDocumentPosted(transaction, code, documentType);
    }
}
