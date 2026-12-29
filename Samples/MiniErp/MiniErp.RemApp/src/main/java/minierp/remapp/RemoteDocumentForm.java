/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package minierp.remapp;

import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CompletionStage;

import javafx.application.Platform;
import javafx.scene.control.Button;
import javafx.scene.control.TextInputControl;
import minierp.common.TradeStatus;
import tripous.Strings;
import tripous.data.DataRow;
import tripous.data.DataRowState;
import tripous.desktop.fx.*;

/** Previews and posts remote drafts and protects finalized documents. */
public final class RemoteDocumentForm extends RemoteDataForm {
    private Button btnCalculate;
    private Button btnPost;
    private Button btnEditProductName;
    private boolean calculating;
    private boolean posting;
    private String postedId;

    //  ● Document state
    /** Reads the status from the current master, including payment and stock documents. */
    private boolean isDraft() {
        var row = currentRow();
        String field = isTrade() ? "TradeStatusId" : "StatusId";
        return row != null && row.get(field) instanceof Number status && status.intValue() == TradeStatus.Draft.value()
                && (postedId == null || !postedId.equals(row.get(moduleDef().table().keyField())));
    }
    /** Identifies commercial documents independently of the registry name. */
    private boolean isTrade() {
        return "Trade".equalsIgnoreCase(moduleDef().table().name());
    }
    /** Checks whether the editor still belongs to an active opening. */
    private boolean isActiveDraft() {
        return !isDisposed() && !isClosing() && isEditableForm()
                && (formState() == DataFormState.Insert || formState() == DataFormState.Edit) && isDraft();
    }
    /** Prevents overlapping document requests. */
    private boolean canEditDraft() {
        return !calculating && !posting && !isDisabled() && isActiveDraft();
    }
    /** Reports failures only to a live owner. */
    private CompletionStage<Void> showError(Throwable failure) {
        if (isDisposed() || isClosing())
            return CompletableFuture.completedStage(null);
        while (failure instanceof CompletionException && failure.getCause() != null)
            failure = failure.getCause();
        return MessageBox.error(failure.getMessage(), this);
    }

    //  ● Calculation
    /** Applies pending input before requesting totals and keeps newer editor input intact. */
    private CompletionStage<Void> calculate() {
        if (!canEditDraft() || !itemPage.applyPendingEdits())
            return CompletableFuture.completedStage(null);
        var source = (RemoteFormDataModule) dataFormContext().dataSource();
        calculating = true;
        updateUi();
        return CompletableFuture.completedStage(null).thenCompose(ignored -> source.calculateAsync(() ->
                isActiveDraft() && !isDisabled() && getScene() != null
                && !(getScene().getFocusOwner() instanceof TextInputControl)
                && itemPage.context().topTableUiInfo().detailList().stream()
                        .noneMatch(info -> info.grid() != null && info.grid().getEditingCell() != null)))
                .exceptionallyComposeAsync(this::showError, Platform::runLater)
                .whenCompleteAsync((ignored, error) -> {
                    calculating = false;
                    updateUi();
                }, Platform::runLater);
    }

    //  ● Posting
    /** Confirms a clean saved draft, then reloads its final number and status. */
    private CompletionStage<Void> post() {
        if (!canEditDraft() || formState() != DataFormState.Edit)
            return CompletableFuture.completedStage(null);
        if (hasItemChanges())
            return MessageBox.error("Save the current document before running this action.", this);
        var source = (RemoteFormDataModule) dataFormContext().dataSource();
        var row = currentRow();
        String id = row.get(moduleDef().table().keyField()).toString();
        posting = true;
        setDisable(true);
        return CompletableFuture.completedStage(null).thenCompose(ignored ->
                confirm("Post " + row.get("Code") + "?")).thenCompose(yes -> {
            if (!yes || !isActiveDraft() || row != currentRow() || hasItemChanges())
                return CompletableFuture.<Void>completedStage(null);
            return source.postAsync(id).thenComposeAsync(code -> {
                if (isDisposed() || isClosing() || row != currentRow())
                    return CompletableFuture.completedStage(null);
                // Keep the confirmed document locked even if the follow-up read fails.
                postedId = id;
                listIsDirty = true;
                Ui.successNote("Posted " + code);
                return executeRefresh();
            }, Platform::runLater);
        }).exceptionallyComposeAsync(this::showError, Platform::runLater).whenCompleteAsync((ignored, error) -> {
            posting = false;
            setDisable(false);
            updateUi();
        }, Platform::runLater);
    }

    //  ● Product name
    /** Returns the selected transaction line only while it still references a product. */
    private DataRow selectedLine() {
        var info = itemPage.findDetailInfo("TradeLine");
        var row = info == null || info.grid() == null ? null : info.grid().getSelectionModel().getSelectedItem();
        return row == null || row.state() == DataRowState.Deleted || row.state() == DataRowState.Detached
                || row.isNull("ProductId") ? null : row;
    }
    /** Changes only the product name snapshot on the selected line. */
    private CompletionStage<Void> executeEditProductName() {
        if (!canEditDraft()) {
            return CompletableFuture.completedStage(null);
        }
        var info = itemPage.findDetailInfo("TradeLine");
        if (info != null && info.grid() != null && info.grid().getEditingCell() != null)
            return MessageBox.info("Finish editing the current cell before changing the product name.", this);
        var row = selectedLine();
        if (row == null) {
            return MessageBox.info("Select a line with a product first.", this);
        }
        Object productId = row.get("ProductId");
        return InputBox.showModal("Product Name", Objects.toString(row.get("ProductName"), ""), this).thenCompose(input -> {
            if (!input.result() || getScene() == null || !canEditDraft() || row != selectedLine()
                    || !productId.equals(row.get("ProductId"))) {
                return CompletableFuture.completedStage(null);
            }
            int limit = row.table().findColumn("ProductName").maxLength();
            if (Strings.isBlank(input.value()) || input.value().length() > limit) {
                return MessageBox.error("Enter a product name between 1 and " + limit + " characters.", this);
            }
            row.set("ProductName", input.value());
            updateUi();
            return CompletableFuture.completedStage(null);
        });
    }

    //  ● Construction
    /** Creates a registry-owned document editor. */
    public RemoteDocumentForm() {
    }

    //  ● Form commands
    /** Places document commands next to Save. */
    @Override
    protected boolean createToolBar() {
        if (!super.createToolBar())
            return false;
        btnCalculate = toolBar.addButton("table_refresh.png", "Recalculate", this::calculate);
        toolBar.placeControlAfter(btnSave, btnCalculate);
        btnPost = toolBar.addButton("document_mark_as_final.png", "Post", this::post);
        btnPost.setFocusTraversable(false);
        toolBar.placeControlAfter(btnCalculate, btnPost);
        if (isTrade()) {
            btnEditProductName = toolBar.addButton("table_edit.png", "Edit Product Name", this::executeEditProductName);
            toolBar.placeControlAfter(btnPost, btnEditProductName);
        }
        return true;
    }
    /** Enforces the same Save policy for keyboard and toolbar commands. */
    @Override
    protected boolean supportsAction(DataFormAction action) {
        return super.supportsAction(action) && (action != DataFormAction.Save || isDraft());
    }
    /** Limits posting to persisted drafts and calculation to editable drafts. */
    @Override
    protected void enableCommands() {
        super.enableCommands();
        if (btnCalculate == null)
            return;
        btnCalculate.setDisable(!canEditDraft());
        btnPost.setDisable(!canEditDraft() || formState() != DataFormState.Edit);
        if (btnEditProductName != null)
            btnEditProductName.setDisable(!canEditDraft());
    }
    /** Locks the master and detail controls together outside draft status. */
    @Override
    protected void enableControls() {
        super.enableControls();
        if (!isInListState() && !isDraft() && !itemPage.isReadOnly())
            itemPage.setReadOnly(true);
    }
}
