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

/** Maintains purchase delivery notes. */
public final class PurchaseDeliveryNoteDataModule extends PurchaseStockDataModule {
    //  ● Construction
    /** Creates a purchase delivery note module for the registry. */
    public PurchaseDeliveryNoteDataModule() {
    }

    //  ● Document type
    /** Returns the installed purchase delivery note type. */
    @Override
    protected String draftDocumentTypeId() throws SQLException {
        return resolveDocumentTypeId("PUR-DN");
    }

    //  ● Posting
    /** Updates the source document in the same transaction as the posting effects. */
    @Override
    protected void onDocumentPosted(SqlTransactionContext transaction, String code, DataRow documentType) throws SQLException {
        completeSourceOrder(transaction, "PUR-ORD");
        super.onDocumentPosted(transaction, code, documentType);
    }

    //  ● Related documents
    /** Creates an unsaved invoice draft owned by the caller. */
    public PurchaseInvoiceDataModule createInvoice() throws SQLException {
        return (PurchaseInvoiceDataModule) createTransformedDocument("PurchaseInvoice", "InvoicedQuantity");
    }
    /** Reports whether the current document permits an invoice. */
    public boolean canCreateInvoice() {
        return canTransformQuantity("InvoicedQuantity");
    }
    /** Creates an unsaved return draft owned by the caller. */
    public PurchaseReturnDataModule createReturn() throws SQLException {
        return (PurchaseReturnDataModule) createTransformedDocument("PurchaseReturn", "ReturnedQuantity");
    }
    /** Reports whether the current document permits a return. */
    public boolean canCreateReturn() {
        return canTransformQuantity("ReturnedQuantity");
    }
}
