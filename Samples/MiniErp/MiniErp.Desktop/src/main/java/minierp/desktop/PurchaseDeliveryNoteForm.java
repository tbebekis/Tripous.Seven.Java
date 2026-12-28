/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package minierp.desktop;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;

import javafx.scene.control.Button;
import minierp.lib.PurchaseDeliveryNoteDataModule;
import tripous.desktop.fx.DataFormState;

/** Displays and edits a purchase delivery note. */
public final class PurchaseDeliveryNoteForm extends DocumentDataForm {
    private Button btnCreateReturn;
    private Button btnCreateInvoice;

    //  ● Related documents
    /** Checks whether the current document permits a purchase return. */
    private boolean canCreateReturn() {
        return formState() == DataFormState.Edit && isEditableForm()
                && module() instanceof PurchaseDeliveryNoteDataModule document && document.canCreateReturn();
    }
    /** Opens the purchase return draft prepared by the source document. */
    private CompletionStage<Void> executeCreateReturn() {
        if (!canCreateReturn()) {
            return CompletableFuture.completedStage(null);
        }
        var document = (PurchaseDeliveryNoteDataModule) module();
        return openTransformedDocument("PurchaseReturn", "Purchase Return", document::createReturn);
    }
    /** Checks whether the current document permits a purchase invoice. */
    private boolean canCreateInvoice() {
        return formState() == DataFormState.Edit && isEditableForm()
                && module() instanceof PurchaseDeliveryNoteDataModule document && document.canCreateInvoice();
    }
    /** Opens the purchase invoice draft prepared by the source document. */
    private CompletionStage<Void> executeCreateInvoice() {
        if (!canCreateInvoice()) {
            return CompletableFuture.completedStage(null);
        }
        var document = (PurchaseDeliveryNoteDataModule) module();
        return openTransformedDocument("PurchaseInvoice", "Purchase Invoice", document::createInvoice);
    }

    //  ● Form commands
    /** Places the transformation commands immediately after Post. */
    @Override
    protected boolean createToolBar() {
        if (!super.createToolBar()) {
            return false;
        }
        btnCreateReturn = toolBar.addButton("document_redirect.png", "Create Purchase Return",
                this::executeCreateReturn);
        toolBar.placeControlAfter(btnPost, btnCreateReturn);
        btnCreateInvoice = toolBar.addButton("document_export.png", "Create Purchase Invoice",
                this::executeCreateInvoice);
        toolBar.placeControlAfter(btnCreateReturn, btnCreateInvoice);
        return true;
    }
    /** Rechecks each command when the state or current row changes. */
    @Override
    protected void enableCommands() {
        super.enableCommands();
        btnCreateReturn.setDisable(!canCreateReturn());
        btnCreateInvoice.setDisable(!canCreateInvoice());
    }

    //  ● Posting
    /** Supplies the posting command caption. */
    @Override
    protected String postCommandTitle() {
        return "Post Purchase Delivery Note";
    }
}
