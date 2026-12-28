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
import minierp.lib.PaymentDataModule;
import tripous.desktop.fx.DataFormState;

/** Edits and displays customer receipt documents. */
public final class CustomerReceiptForm extends DocumentDataForm {
    private Button btnCreateCancellation;

    //  ● Cancellation
    /** Requires an editable opening and an eligible posted original. */
    private boolean canCreateCancellation() {
        return formState() == DataFormState.Edit && isEditableForm()
                && module() instanceof PaymentDataModule document && document.canCreateCancellation();
    }
    /** Opens the cancellation prepared by the original document. */
    private CompletionStage<Void> executeCreateCancellation() {
        if (!canCreateCancellation()) {
            return CompletableFuture.completedStage(null);
        }
        var document = (PaymentDataModule) module();
        return openTransformedDocument("CustomerReceiptCancellation", "Customer Receipt Cancellation", document::createCancellation);
    }
    /** Places the cancellation command immediately after Post. */
    @Override
    protected boolean createToolBar() {
        if (!super.createToolBar()) {
            return false;
        }
        btnCreateCancellation = toolBar.addButton("document_torn.png", "Create Customer Receipt Cancellation",
                this::executeCreateCancellation);
        toolBar.placeControlAfter(btnPost, btnCreateCancellation);
        return true;
    }
    /** Rechecks availability on state and row changes. */
    @Override
    protected void enableCommands() {
        super.enableCommands();
        btnCreateCancellation.setDisable(!canCreateCancellation());
    }

    //  ● Posting
    /** Supplies the posting command caption. */
    @Override
    protected String postCommandTitle() {
        return "Post Customer Receipt";
    }
}
