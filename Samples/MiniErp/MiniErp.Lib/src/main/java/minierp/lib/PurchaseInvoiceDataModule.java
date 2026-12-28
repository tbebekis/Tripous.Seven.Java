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

/** Maintains purchase invoices. */
public final class PurchaseInvoiceDataModule extends PurchaseDataModule {
    //  ● Construction
    /** Creates a purchase invoice module for the registry. */
    public PurchaseInvoiceDataModule() {
    }

    //  ● Document type
    /** Returns the installed purchase invoice type. */
    @Override
    protected String draftDocumentTypeId() throws SQLException {
        return resolveDocumentTypeId("PUR-INV");
    }

    //  ● Posting
    /** Updates the source document in the same transaction as the posting effects. */
    @Override
    protected void onDocumentPosted(SqlTransactionContext transaction, String code, DataRow documentType) throws SQLException {
        if (!currentRow().isNull("SourceId")) {
            updateSourceQuantities(transaction, "PUR-DN", "InvoicedQuantity");
        }
        super.onDocumentPosted(transaction, code, documentType);
    }

    //  ● Related documents
    /** Creates an unsaved credit note draft owned by the caller. */
    public PurchaseCreditNoteDataModule createCreditNote() throws SQLException {
        return (PurchaseCreditNoteDataModule) createTransformedDocument("PurchaseCreditNote", "CreditedQuantity");
    }
    /** Reports whether the current document permits a credit note. */
    public boolean canCreateCreditNote() {
        return canTransformQuantity("CreditedQuantity");
    }
    /** Creates an unsaved cancellation draft owned by the caller. */
    public PurchaseCancellationDataModule createCancellation() throws SQLException {
        return (PurchaseCancellationDataModule) createInvoiceCancellation("PurchaseCancellation");
    }
    /** Reports whether the current document permits a cancellation. */
    public boolean canCreateCancellation() throws SQLException {
        return canCancelInvoice();
    }
    /** Creates an unsaved supplier payment draft owned by the caller. */
    public PaymentDataModule createSupplierPayment() throws SQLException {
        return createInvoicePayment("SupplierPayment");
    }
    /** Reports whether the current document permits a supplier payment. */
    public boolean canCreateSupplierPayment() throws SQLException {
        return hasOpenInvoiceAmount();
    }
}
