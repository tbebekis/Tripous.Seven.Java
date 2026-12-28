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
import minierp.lib.PurchaseOrderDataModule;
import tripous.desktop.fx.DataFormState;

/** Displays and edits a purchase order. */
public final class PurchaseOrderForm extends DocumentDataForm {
    private Button btnCreateDeliveryNote;

    //  ● Related documents
    /** Checks whether the current document permits a purchase delivery note. */
    private boolean canCreateDeliveryNote() {
        return formState() == DataFormState.Edit && isEditableForm()
                && module() instanceof PurchaseOrderDataModule document && document.canCreateDeliveryNote();
    }
    /** Opens the purchase delivery note draft prepared by the source document. */
    private CompletionStage<Void> executeCreateDeliveryNote() {
        if (!canCreateDeliveryNote()) {
            return CompletableFuture.completedStage(null);
        }
        var document = (PurchaseOrderDataModule) module();
        return openTransformedDocument("PurchaseDeliveryNote", "Purchase Delivery Note", document::createDeliveryNote);
    }

    //  ● Form commands
    /** Places the transformation commands immediately after Post. */
    @Override
    protected boolean createToolBar() {
        if (!super.createToolBar()) {
            return false;
        }
        btnCreateDeliveryNote = toolBar.addButton("document_export.png", "Create Purchase Delivery Note",
                this::executeCreateDeliveryNote);
        toolBar.placeControlAfter(btnPost, btnCreateDeliveryNote);
        return true;
    }
    /** Rechecks each command when the state or current row changes. */
    @Override
    protected void enableCommands() {
        super.enableCommands();
        btnCreateDeliveryNote.setDisable(!canCreateDeliveryNote());
    }

    //  ● Posting
    /** Supplies the posting command caption. */
    @Override
    protected String postCommandTitle() {
        return "Post Purchase Order";
    }
}
