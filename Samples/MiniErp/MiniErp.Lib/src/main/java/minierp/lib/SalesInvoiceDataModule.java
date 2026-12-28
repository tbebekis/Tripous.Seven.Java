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

/** Maintains sales invoices. */
public final class SalesInvoiceDataModule extends SalesDataModule {
    //  ● Construction
    /** Creates a sales invoice module for the registry. */
    public SalesInvoiceDataModule() {
    }

    //  ● Document type
    /** Returns the installed sales invoice type. */
    @Override
    protected String draftDocumentTypeId() throws SQLException {
        return resolveDocumentTypeId("SAL-INV");
    }

    //  ● Posting
    /** Updates the source document in the same transaction as the posting effects. */
    @Override
    protected void onDocumentPosted(SqlTransactionContext transaction, String code, DataRow documentType) throws SQLException {
        if (!currentRow().isNull("SourceId")) {
            updateSourceQuantities(transaction, "SAL-DN", "InvoicedQuantity");
        }
        super.onDocumentPosted(transaction, code, documentType);
    }

    //  ● Related documents
    /** Creates an unsaved credit note draft owned by the caller. */
    public SalesCreditNoteDataModule createCreditNote() throws SQLException {
        return (SalesCreditNoteDataModule) createTransformedDocument("SalesCreditNote", "CreditedQuantity");
    }
    /** Reports whether the current document permits a credit note. */
    public boolean canCreateCreditNote() {
        return canTransformQuantity("CreditedQuantity");
    }
    /** Creates an unsaved cancellation draft owned by the caller. */
    public SalesCancellationDataModule createCancellation() throws SQLException {
        return (SalesCancellationDataModule) createInvoiceCancellation("SalesCancellation");
    }
    /** Reports whether the current document permits a cancellation. */
    public boolean canCreateCancellation() throws SQLException {
        return canCancelInvoice();
    }
    /** Creates an unsaved customer receipt draft owned by the caller. */
    public PaymentDataModule createCustomerReceipt() throws SQLException {
        return createInvoicePayment("CustomerReceipt");
    }
    /** Reports whether the current document permits a customer receipt. */
    public boolean canCreateCustomerReceipt() throws SQLException {
        return hasOpenInvoiceAmount();
    }
}
