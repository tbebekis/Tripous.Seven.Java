/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package minierp.webapi.remoteoperations;

import java.sql.SQLException;
import java.util.Locale;

import minierp.lib.*;
import tripous.Strings;
import tripous.data.DataModule;
import tripous.data.DataRegistry;
import tripous.data.JsonDataModule;
import tripous.remoteops.*;

/** Creates an unsaved draft from a permitted source and target pair. */
@RemoteOperationName("Document.Transform")
public final class DocumentTransformOperation extends DataModuleRemoteOperation {
    //  ● Transformations
    /** Dispatches only the transformations supported by the source document family. */
    private static DocumentDataModule transform(DocumentDataModule source, String target) throws SQLException {
        String name = target.toUpperCase(Locale.ROOT);
        return switch (source) {
            case SalesOrderDataModule order when name.equals("SALESDELIVERYNOTE") -> order.createDeliveryNote();
            case SalesDeliveryNoteDataModule delivery when name.equals("SALESINVOICE") -> delivery.createInvoice();
            case SalesDeliveryNoteDataModule delivery when name.equals("SALESRETURN") -> delivery.createReturn();
            case SalesInvoiceDataModule invoice when name.equals("CUSTOMERRECEIPT") -> invoice.createCustomerReceipt();
            case SalesInvoiceDataModule invoice when name.equals("SALESCREDITNOTE") -> invoice.createCreditNote();
            case SalesInvoiceDataModule invoice when name.equals("SALESCANCELLATION") -> invoice.createCancellation();
            case PurchaseOrderDataModule order when name.equals("PURCHASEDELIVERYNOTE") -> order.createDeliveryNote();
            case PurchaseDeliveryNoteDataModule delivery when name.equals("PURCHASEINVOICE") -> delivery.createInvoice();
            case PurchaseDeliveryNoteDataModule delivery when name.equals("PURCHASERETURN") -> delivery.createReturn();
            case PurchaseInvoiceDataModule invoice when name.equals("SUPPLIERPAYMENT") -> invoice.createSupplierPayment();
            case PurchaseInvoiceDataModule invoice when name.equals("PURCHASECREDITNOTE") -> invoice.createCreditNote();
            case PurchaseInvoiceDataModule invoice when name.equals("PURCHASECANCELLATION") -> invoice.createCancellation();
            case PaymentDataModule payment when payment.name().equals("CustomerReceipt")
                    && name.equals("CUSTOMERRECEIPTCANCELLATION") -> payment.createCancellation();
            case PaymentDataModule payment when payment.name().equals("SupplierPayment")
                    && name.equals("SUPPLIERPAYMENTCANCELLATION") -> payment.createCancellation();
            case StockTradeDataModule stock when name.equals("STOCKTRADE") -> stock.createCancellation();
            default -> throw new IllegalArgumentException("Module '" + source.name() + "' cannot create a '" + target + "' draft.");
        };
    }

    //  ● Construction
    /** Creates the handler for Document.Transform. */
    public DocumentTransformOperation() {
    }

    //  ● Execution
    /** Creates an unsaved draft from a permitted source and target pair. */
    @Override
    protected RemoteResponse executeModule(RemoteRequest request, DataModule module) throws SQLException {
        if (!(module instanceof DocumentDataModule document))
            throw new IllegalArgumentException("The selected module does not support document transformations.");
        String id = getStringParam(request, "Id");
        if (Strings.isBlank(id))
            throw new IllegalArgumentException("A document Id is required.");
        String target = getStringParam(request, "TargetModuleName");
        if (Strings.isBlank(target))
            throw new IllegalArgumentException("A target module name is required.");
        if (!DataRegistry.modules().get(target).canAccess(userContext() == null ? null : userContext().currentUser()))
            throw new SecurityException("Access to module '" + target + "' is denied.");
        if (!document.edit(id))
            throw new IllegalArgumentException("Document '" + id + "' was not found in module '" + module.name() + "'.");
        try (var draft = transform(document, target)) {
            return createDataModuleResponse(new JsonDataModule(draft));
        }
    }
}
