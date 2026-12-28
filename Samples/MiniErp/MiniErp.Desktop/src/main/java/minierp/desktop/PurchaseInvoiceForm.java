/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package minierp.desktop;

import java.sql.SQLException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;

import javafx.scene.control.Button;
import minierp.lib.PurchaseInvoiceDataModule;
import tripous.desktop.fx.DataFormState;
import tripous.desktop.fx.TripousDesktopException;

/** Displays and edits a purchase invoice. */
public final class PurchaseInvoiceForm extends DocumentDataForm {
    private Button btnCreatePayment;
    private Button btnCreateCreditNote;
    private Button btnCreateCancellation;

    //  ● Related documents
    /** Checks whether the current document permits a supplier payment. */
    private boolean canCreateSupplierPayment() {
        try {
            return formState() == DataFormState.Edit && isEditableForm()
                    && module() instanceof PurchaseInvoiceDataModule document && document.canCreateSupplierPayment();
        } catch (SQLException failure) {
            throw new TripousDesktopException(failure);
        }
    }
    /** Opens the supplier payment draft prepared by the source document. */
    private CompletionStage<Void> executeCreatePayment() {
        if (!canCreateSupplierPayment()) {
            return CompletableFuture.completedStage(null);
        }
        var document = (PurchaseInvoiceDataModule) module();
        return openTransformedDocument("SupplierPayment", "Supplier Payment", document::createSupplierPayment);
    }
    /** Checks whether the current document permits a purchase credit note. */
    private boolean canCreateCreditNote() {
        return formState() == DataFormState.Edit && isEditableForm()
                && module() instanceof PurchaseInvoiceDataModule document && document.canCreateCreditNote();
    }
    /** Opens the purchase credit note draft prepared by the source document. */
    private CompletionStage<Void> executeCreateCreditNote() {
        if (!canCreateCreditNote()) {
            return CompletableFuture.completedStage(null);
        }
        var document = (PurchaseInvoiceDataModule) module();
        return openTransformedDocument("PurchaseCreditNote", "Purchase Credit Note", document::createCreditNote);
    }
    /** Checks whether the current document permits a purchase cancellation. */
    private boolean canCreateCancellation() {
        try {
            return formState() == DataFormState.Edit && isEditableForm()
                    && module() instanceof PurchaseInvoiceDataModule document && document.canCreateCancellation();
        } catch (SQLException failure) {
            throw new TripousDesktopException(failure);
        }
    }
    /** Opens the purchase cancellation draft prepared by the source document. */
    private CompletionStage<Void> executeCreateCancellation() {
        if (!canCreateCancellation()) {
            return CompletableFuture.completedStage(null);
        }
        var document = (PurchaseInvoiceDataModule) module();
        return openTransformedDocument("PurchaseCancellation", "Purchase Cancellation", document::createCancellation);
    }

    //  ● Form commands
    /** Places the transformation commands immediately after Post. */
    @Override
    protected boolean createToolBar() {
        if (!super.createToolBar()) {
            return false;
        }
        btnCreatePayment = toolBar.addButton("coins_add.png", "Create Supplier Payment",
                this::executeCreatePayment);
        toolBar.placeControlAfter(btnPost, btnCreatePayment);
        btnCreateCreditNote = toolBar.addButton("document_redirect.png", "Create Purchase Credit Note",
                this::executeCreateCreditNote);
        toolBar.placeControlAfter(btnCreatePayment, btnCreateCreditNote);
        btnCreateCancellation = toolBar.addButton("document_torn.png", "Create Purchase Cancellation",
                this::executeCreateCancellation);
        toolBar.placeControlAfter(btnCreateCreditNote, btnCreateCancellation);
        return true;
    }
    /** Rechecks each command when the state or current row changes. */
    @Override
    protected void enableCommands() {
        super.enableCommands();
        btnCreatePayment.setDisable(!canCreateSupplierPayment());
        btnCreateCreditNote.setDisable(!canCreateCreditNote());
        btnCreateCancellation.setDisable(!canCreateCancellation());
    }

    //  ● Posting
    /** Supplies the posting command caption. */
    @Override
    protected String postCommandTitle() {
        return "Post Purchase Invoice";
    }
}
