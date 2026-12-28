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
import minierp.lib.SalesInvoiceDataModule;
import tripous.desktop.fx.DataFormState;
import tripous.desktop.fx.TripousDesktopException;

/** Displays and edits a sales invoice. */
public final class SalesInvoiceForm extends DocumentDataForm {
    private Button btnCreateReceipt;
    private Button btnCreateCreditNote;
    private Button btnCreateCancellation;

    //  ● Related documents
    /** Checks whether the current document permits a customer receipt. */
    private boolean canCreateCustomerReceipt() {
        try {
            return formState() == DataFormState.Edit && isEditableForm()
                    && module() instanceof SalesInvoiceDataModule document && document.canCreateCustomerReceipt();
        } catch (SQLException failure) {
            throw new TripousDesktopException(failure);
        }
    }
    /** Opens the customer receipt draft prepared by the source document. */
    private CompletionStage<Void> executeCreateReceipt() {
        if (!canCreateCustomerReceipt()) {
            return CompletableFuture.completedStage(null);
        }
        var document = (SalesInvoiceDataModule) module();
        return openTransformedDocument("CustomerReceipt", "Customer Receipt", document::createCustomerReceipt);
    }
    /** Checks whether the current document permits a sales credit note. */
    private boolean canCreateCreditNote() {
        return formState() == DataFormState.Edit && isEditableForm()
                && module() instanceof SalesInvoiceDataModule document && document.canCreateCreditNote();
    }
    /** Opens the sales credit note draft prepared by the source document. */
    private CompletionStage<Void> executeCreateCreditNote() {
        if (!canCreateCreditNote()) {
            return CompletableFuture.completedStage(null);
        }
        var document = (SalesInvoiceDataModule) module();
        return openTransformedDocument("SalesCreditNote", "Sales Credit Note", document::createCreditNote);
    }
    /** Checks whether the current document permits a sales cancellation. */
    private boolean canCreateCancellation() {
        try {
            return formState() == DataFormState.Edit && isEditableForm()
                    && module() instanceof SalesInvoiceDataModule document && document.canCreateCancellation();
        } catch (SQLException failure) {
            throw new TripousDesktopException(failure);
        }
    }
    /** Opens the sales cancellation draft prepared by the source document. */
    private CompletionStage<Void> executeCreateCancellation() {
        if (!canCreateCancellation()) {
            return CompletableFuture.completedStage(null);
        }
        var document = (SalesInvoiceDataModule) module();
        return openTransformedDocument("SalesCancellation", "Sales Cancellation", document::createCancellation);
    }

    //  ● Form commands
    /** Places the transformation commands immediately after Post. */
    @Override
    protected boolean createToolBar() {
        if (!super.createToolBar()) {
            return false;
        }
        btnCreateReceipt = toolBar.addButton("coins_add.png", "Create Customer Receipt",
                this::executeCreateReceipt);
        toolBar.placeControlAfter(btnPost, btnCreateReceipt);
        btnCreateCreditNote = toolBar.addButton("document_redirect.png", "Create Sales Credit Note",
                this::executeCreateCreditNote);
        toolBar.placeControlAfter(btnCreateReceipt, btnCreateCreditNote);
        btnCreateCancellation = toolBar.addButton("document_torn.png", "Create Sales Cancellation",
                this::executeCreateCancellation);
        toolBar.placeControlAfter(btnCreateCreditNote, btnCreateCancellation);
        return true;
    }
    /** Rechecks each command when the state or current row changes. */
    @Override
    protected void enableCommands() {
        super.enableCommands();
        btnCreateReceipt.setDisable(!canCreateCustomerReceipt());
        btnCreateCreditNote.setDisable(!canCreateCreditNote());
        btnCreateCancellation.setDisable(!canCreateCancellation());
    }

    //  ● Posting
    /** Supplies the posting command caption. */
    @Override
    protected String postCommandTitle() {
        return "Post Sales Invoice";
    }
}
