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

/** Maintains sales delivery notes. */
public final class SalesDeliveryNoteDataModule extends SalesStockDataModule {
    //  ● Construction
    /** Creates a sales delivery note module for the registry. */
    public SalesDeliveryNoteDataModule() {
    }

    //  ● Document type
    /** Returns the installed sales delivery note type. */
    @Override
    protected String draftDocumentTypeId() throws SQLException {
        return resolveDocumentTypeId("SAL-DN");
    }

    //  ● Posting
    /** Updates the source document in the same transaction as the posting effects. */
    @Override
    protected void onDocumentPosted(SqlTransactionContext transaction, String code, DataRow documentType) throws SQLException {
        completeSourceOrder(transaction, "SAL-ORD");
        super.onDocumentPosted(transaction, code, documentType);
    }

    //  ● Related documents
    /** Creates an unsaved invoice draft owned by the caller. */
    public SalesInvoiceDataModule createInvoice() throws SQLException {
        return (SalesInvoiceDataModule) createTransformedDocument("SalesInvoice", "InvoicedQuantity");
    }
    /** Reports whether the current document permits an invoice. */
    public boolean canCreateInvoice() {
        return canTransformQuantity("InvoicedQuantity");
    }
    /** Creates an unsaved return draft owned by the caller. */
    public SalesReturnDataModule createReturn() throws SQLException {
        return (SalesReturnDataModule) createTransformedDocument("SalesReturn", "ReturnedQuantity");
    }
    /** Reports whether the current document permits a return. */
    public boolean canCreateReturn() {
        return canTransformQuantity("ReturnedQuantity");
    }
}
