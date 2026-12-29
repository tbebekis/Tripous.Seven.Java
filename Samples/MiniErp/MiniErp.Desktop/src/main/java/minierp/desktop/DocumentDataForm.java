/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package minierp.desktop;

import java.sql.SQLException;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CompletionStage;

import javafx.application.Platform;
import javafx.scene.control.Button;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import minierp.common.TradeStatus;
import minierp.lib.DocumentDataModule;
import minierp.lib.TradeDataModule;
import tripous.Strings;
import tripous.data.DataRow;
import tripous.data.DataRowState;
import tripous.data.TripousBusinessException;
import tripous.desktop.fx.*;

/** Edits drafts, posts saved documents and opens related documents for insertion. */
public abstract class DocumentDataForm extends AppDataForm {
    protected Button btnPost;
    private Button btnEditProductName;

    /** Creates a prepared draft after the user confirms a transformation. */
    @FunctionalInterface
    protected interface DraftFactory {
        /** Returns a draft owned by the new opening. */
        DocumentDataModule create() throws SQLException;
    }

    //  ● Posting
    /** Supplies the document-specific caption for the Post button. */
    protected abstract String postCommandTitle();
    /** Checks the opening and document independently of temporary editor input. */
    private boolean isEditableDraft() {
        return !isDisposed() && !isClosing() && isEditableForm() && formState() == DataFormState.Edit
                && module() instanceof DocumentDataModule document && document.status() == TradeStatus.Draft;
    }
    /** Check editor input at execution time because cancelling it need not raise a row change. */
    private boolean canPost() {
        return isEditableDraft() && !hasItemChanges();
    }
    /** Only new and draft documents accept changes. */
    private boolean isDocumentLocked() {
        return module() instanceof DocumentDataModule document
                && document.status() != TradeStatus.None && document.status() != TradeStatus.Draft;
    }
    /** Checks the original draft again after confirmation and reloads its final number. */
    private CompletionStage<Void> executePost() {
        if (!canPost()) {
            return CompletableFuture.completedStage(null);
        }
        var document = (DocumentDataModule) module();
        var row = currentRow();
        Object id = document.id();
        return confirm("Post " + row.get("Code") + " and assign its final number?").thenCompose(yes -> {
            if (!yes || !canPost() || document != module() || row != currentRow() || !Objects.equals(id, document.id())) {
                return CompletableFuture.<Void>completedStage(null);
            }
            try {
                String code = document.post();
                listTargetId = id;
                listIsDirty = true;
                return executeEdit(id).thenCompose(ignored -> {
                    if (isDisposed()) {
                        return CompletableFuture.completedStage(null);
                    }
                    updateUi();
                    return MessageBox.info("Document " + code + " was posted.", this);
                });
            } catch (SQLException failure) {
                return CompletableFuture.<Void>failedStage(failure);
            }
        }).exceptionallyCompose(this::showError);
    }
    /** Shows a command failure while the owner is available. */
    private CompletionStage<Void> showError(Throwable failure) {
        if (isDisposed()) {
            return CompletableFuture.failedStage(failure);
        }
        var cause = failure instanceof CompletionException && failure.getCause() != null ? failure.getCause() : failure;
        return MessageBox.error(cause.getMessage(), this);
    }

    //  ● Window lifetime
    /** Checks whether the form still belongs to a visible window. */
    private boolean hasOpenOwner() {
        var scene = getScene();
        return !isDisposed() && !isClosing() && scene != null && scene.getWindow() != null && scene.getWindow().isShowing();
    }

    //  ● Product name
    /** Limits name editing to an editable trade document. */
    private boolean canEditProductName() {
        return !isDisposed() && !isClosing() && isEditableForm() && module() instanceof TradeDataModule
                && !isDocumentLocked() && (formState() == DataFormState.Insert || formState() == DataFormState.Edit);
    }
    /** Returns the selected transaction line only while it still references a product. */
    private DataRow selectedLine() {
        var info = itemPage.findDetailInfo("TradeLine");
        var row = info == null || info.grid() == null ? null : info.grid().getSelectionModel().getSelectedItem();
        return row == null || row.state() == DataRowState.Deleted || row.state() == DataRowState.Detached
                || row.isNull("ProductId") ? null : row;
    }
    /** Changes only the product name snapshot on the selected line. */
    private CompletionStage<Void> executeEditProductName() {
        if (!canEditProductName()) {
            return CompletableFuture.completedStage(null);
        }
        var row = selectedLine();
        if (row == null) {
            return MessageBox.info("Select a line with a product first.", this);
        }
        Object productId = row.get("ProductId");
        return InputBox.showModal("Product Name", Objects.toString(row.get("ProductName"), ""), this).thenCompose(input -> {
            if (!input.result() || !hasOpenOwner() || !canEditProductName() || row != selectedLine()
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

    //  ● Transformations
    /** Checks both row identity and key because a reload can replace a row without changing its key. */
    private boolean isCurrentSource(DataRow source, Object sourceId) {
        return hasOpenOwner() && isEditableForm() && formState() == DataFormState.Edit
                && source == currentRow() && Objects.equals(sourceId, module().id());
    }
    /** Opens the prepared draft modally and refreshes only the original source. */
    protected CompletionStage<Void> openTransformedDocument(String formName, String title, DraftFactory createDraft) {
        if (!hasOpenOwner() || !isEditableForm() || formState() != DataFormState.Edit || module() == null) {
            return CompletableFuture.completedStage(null);
        }
        var source = currentRow();
        if (source == null) {
            return CompletableFuture.completedStage(null);
        }
        Object sourceId = module().id();
        return confirm("Create a " + title + " from " + source.get("Code") + "?").thenCompose(yes -> {
            if (!yes || !isCurrentSource(source, sourceId)) {
                return CompletableFuture.<Void>completedStage(null);
            }
            try {
                var draft = createDraft.create();
                try {
                    var context = DataFormContext.createWithDataSource(formName, draft, this, dataFormContext().registryFinder());
                    context.setStartAction(DataFormAction.Insert);
                    return AppFormDialog.showModalDataForm(context).whenComplete((result, failure) -> draft.close())
                            .thenComposeAsync(result -> isCurrentSource(source, sourceId)
                                    ? execute(DataFormAction.Refresh) : CompletableFuture.<Void>completedStage(null), Platform::runLater);
                } catch (RuntimeException failure) {
                    draft.close();
                    throw failure;
                }
            } catch (SQLException failure) {
                return CompletableFuture.<Void>failedStage(failure);
            }
        }).exceptionallyCompose(this::showError);
    }

    //  ● Form commands
    /** Adds posting after Save and the product name command only for trade modules. */
    @Override
    protected boolean createToolBar() {
        if (!super.createToolBar()) {
            return false;
        }
        btnPost = toolBar.addButton("document_mark_as_final.png", postCommandTitle(), this::executePost);
        // Intercept the press before focus loss can normalize a date or commit a detail cell.
        btnPost.addEventFilter(MouseEvent.MOUSE_PRESSED, event -> {
            if (event.getButton() == MouseButton.PRIMARY && hasItemChanges()) {
                event.consume();
            }
        });
        toolBar.placeControlAfter(btnSave, btnPost);
        if (module() instanceof TradeDataModule) {
            btnEditProductName = toolBar.addButton("table_edit.png", "Edit Product Name", this::executeEditProductName);
            toolBar.placeControlAfter(btnPost, btnEditProductName);
        }
        return true;
    }
    /** Restricts saving and deletion to unlocked documents and draft list rows respectively. */
    @Override
    protected void enableCommands() {
        super.enableCommands();
        btnSave.setDisable(btnSave.isDisable() || isDocumentLocked());
        btnPost.setDisable(!isEditableDraft() || hasChanges());
        if (btnEditProductName != null) {
            btnEditProductName.setDisable(!canEditProductName());
        }
        var row = listCurrentRow();
        btnDelete.setDisable(btnDelete.isDisable() || row == null || !row.table().containsColumn("TradeStatus")
                || !TradeStatus.Draft.name().equals(row.get("TradeStatus")));
    }
    /** Keeps posted documents read-only even on editable forms. */
    @Override
    protected void enableControls() {
        super.enableControls();
        if (isDocumentLocked() && !itemPage.isReadOnly()) {
            itemPage.setReadOnly(true);
        }
    }
    /** Leaves pending editor validation and refreshing the assigned code to DataForm. */
    @Override
    protected CompletionStage<Void> executeSave() {
        if (isDocumentLocked()) {
            return CompletableFuture.completedStage(null);
        }
        return super.executeSave().exceptionallyCompose(failure -> {
            var cause = failure instanceof CompletionException ? failure.getCause() : failure;
            return cause instanceof TripousBusinessException ? showError(cause) : CompletableFuture.failedStage(failure);
        });
    }
}
