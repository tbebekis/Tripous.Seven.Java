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
import minierp.lib.SalesDeliveryNoteDataModule;
import tripous.desktop.fx.DataFormState;

/** Displays and edits a sales delivery note. */
public final class SalesDeliveryNoteForm extends DocumentDataForm {
    private Button btnCreateReturn;
    private Button btnCreateInvoice;

    //  ● Related documents
    /** Checks whether the current document permits a sales return. */
    private boolean canCreateReturn() {
        return formState() == DataFormState.Edit && isEditableForm()
                && module() instanceof SalesDeliveryNoteDataModule document && document.canCreateReturn();
    }
    /** Opens the sales return draft prepared by the source document. */
    private CompletionStage<Void> executeCreateReturn() {
        if (!canCreateReturn()) {
            return CompletableFuture.completedStage(null);
        }
        var document = (SalesDeliveryNoteDataModule) module();
        return openTransformedDocument("SalesReturn", "Sales Return", document::createReturn);
    }
    /** Checks whether the current document permits a sales invoice. */
    private boolean canCreateInvoice() {
        return formState() == DataFormState.Edit && isEditableForm()
                && module() instanceof SalesDeliveryNoteDataModule document && document.canCreateInvoice();
    }
    /** Opens the sales invoice draft prepared by the source document. */
    private CompletionStage<Void> executeCreateInvoice() {
        if (!canCreateInvoice()) {
            return CompletableFuture.completedStage(null);
        }
        var document = (SalesDeliveryNoteDataModule) module();
        return openTransformedDocument("SalesInvoice", "Sales Invoice", document::createInvoice);
    }

    //  ● Form commands
    /** Places the transformation commands immediately after Post. */
    @Override
    protected boolean createToolBar() {
        if (!super.createToolBar()) {
            return false;
        }
        btnCreateReturn = toolBar.addButton("document_redirect.png", "Create Sales Return",
                this::executeCreateReturn);
        toolBar.placeControlAfter(btnPost, btnCreateReturn);
        btnCreateInvoice = toolBar.addButton("document_export.png", "Create Sales Invoice",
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
        return "Post Sales Delivery Note";
    }
}
