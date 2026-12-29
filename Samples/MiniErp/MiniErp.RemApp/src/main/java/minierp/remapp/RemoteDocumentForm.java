/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package minierp.remapp;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CompletionStage;
import java.util.function.BiFunction;

import javafx.application.Platform;
import javafx.scene.control.Button;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.DatePicker;
import javafx.scene.control.MenuItem;
import javafx.scene.control.TextInputControl;
import minierp.common.TradeStatus;
import tripous.Strings;
import tripous.data.DataRow;
import tripous.data.DataRowState;
import tripous.desktop.fx.*;

/** Previews and posts remote drafts and creates related documents from posted items. */
public final class RemoteDocumentForm extends RemoteDataForm {
    private Button btnCalculate;
    private Button btnPost;
    private Button btnTransform;
    private Button btnEditProductName;
    private boolean calculating;
    private boolean runningAction;
    private String postedId;

    //  ● Document state
    /** Reads the status from the current master, including payment and stock documents. */
    private boolean hasStatus(TradeStatus expected) {
        var row = currentRow();
        String field = isTrade() ? "TradeStatusId" : "StatusId";
        if (row == null || !(row.get(field) instanceof Number status) || status.intValue() != expected.value())
            return false;
        return expected != TradeStatus.Draft || postedId == null || !postedId.equals(row.get(moduleDef().table().keyField()));
    }
    /** Identifies commercial documents independently of the registry name. */
    private boolean isTrade() {
        return "Trade".equalsIgnoreCase(moduleDef().table().name());
    }
    /** Checks whether the editor still belongs to an active opening. */
    private boolean isActiveDraft() {
        return !isDisposed() && !isClosing() && isEditableForm()
                && (formState() == DataFormState.Insert || formState() == DataFormState.Edit) && hasStatus(TradeStatus.Draft);
    }
    /** Prevents overlapping document requests. */
    private boolean canEditDraft() {
        return !calculating && !runningAction && !isDisabled() && isActiveDraft();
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
    /** Retains editor text because invalid input can lose focus without changing a row. */
    private Map<TextInputControl, String> editorText() {
        var values = new HashMap<TextInputControl, String>();
        for (var binder : itemPage.binders()) {
            for (var field : binder.fieldBindings()) {
                var control = field.control();
                if (control instanceof TextInputControl edt && edt.isEditable())
                    values.put(edt, edt.getText());
                else if (control instanceof DatePicker picker && picker.isEditable())
                    values.put(picker.getEditor(), picker.getEditor().getText());
            }
        }
        return values;
    }
    /** Rejects a preview while a field or cell is active or contains newer input. */
    private boolean canApplyCalculation(Map<TextInputControl, String> originalText) {
        if (!isActiveDraft() || isDisabled() || getScene() == null)
            return false;
        var focus = getScene().getFocusOwner();
        if (focus instanceof TextInputControl || focus instanceof DatePicker)
            return false;
        for (var entry : originalText.entrySet())
            if (!Objects.equals(entry.getKey().getText(), entry.getValue()))
                return false;
        return itemPage.context().topTableUiInfo().detailList().stream()
                .noneMatch(info -> info.grid() != null && info.grid().getEditingCell() != null);
    }
    /** Applies pending input before requesting totals and keeps newer editor input intact. */
    CompletionStage<Void> calculate() {
        if (!canEditDraft() || !itemPage.applyPendingEdits())
            return CompletableFuture.completedStage(null);
        var source = (RemoteFormDataModule) dataFormContext().dataSource();
        var originalText = editorText();
        calculating = true;
        updateUi();
        return CompletableFuture.completedStage(null)
                .thenCompose(ignored -> source.calculateAsync(() -> canApplyCalculation(originalText)))
                .exceptionallyComposeAsync(this::showError, Platform::runLater)
                .whenCompleteAsync((ignored, error) -> {
                    calculating = false;
                    updateUi();
                }, Platform::runLater);
    }

    //  ● Saved documents
    /** Allows one saved action at a time on an editable opening with the required status. */
    private boolean canRunSavedAction(TradeStatus status) {
        return !calculating && !runningAction && !isDisabled() && !isDisposed() && !isClosing()
                && isEditableForm() && formState() == DataFormState.Edit && hasStatus(status);
    }
    /** Checks the original row before resuming after a dialog or remote request. */
    private boolean isCurrent(DataRow row) {
        return !isDisposed() && !isClosing() && currentRow() == row;
    }
    /** Keeps the source locked until the command and its refresh have both completed. */
    private CompletionStage<Void> runSavedAction(TradeStatus status,
            BiFunction<RemoteFormDataModule, String, CompletionStage<Void>> action) {
        if (!canRunSavedAction(status))
            return CompletableFuture.completedStage(null);
        if (hasItemChanges())
            return MessageBox.error("Save the current document before running this action.", this);
        var source = (RemoteFormDataModule) dataFormContext().dataSource();
        String id = currentRow().get(moduleDef().table().keyField()).toString();
        runningAction = true;
        setDisable(true);
        return CompletableFuture.completedStage(null).thenCompose(ignored -> action.apply(source, id))
                .exceptionallyComposeAsync(this::showError, Platform::runLater)
                .whenCompleteAsync((ignored, error) -> {
                    runningAction = false;
                    setDisable(false);
                    updateUi();
                }, Platform::runLater);
    }
    /** Confirms a clean saved draft, then reloads its final number and status. */
    private CompletionStage<Void> post() {
        return runSavedAction(TradeStatus.Draft, (source, id) -> {
            var row = currentRow();
            return confirm("Post " + row.get("Code") + "?").thenCompose(yes -> {
                if (!yes || !isCurrent(row) || !isActiveDraft() || hasItemChanges())
                    return CompletableFuture.completedStage(null);
                return source.postAsync(id).thenComposeAsync(code -> {
                    if (!isCurrent(row))
                        return CompletableFuture.completedStage(null);
                    // Keep the confirmed document locked even if the follow-up read fails.
                    postedId = id;
                    listIsDirty = true;
                    Ui.successNote("Posted " + code);
                    return executeRefresh();
                }, Platform::runLater);
            });
        });
    }

    //  ● Transformations
    /** Keeps reference lookups in the same remote session and refreshes the source even on cancellation. */
    private CompletionStage<Void> openDraft(String name, RemoteFormDataModule target, DataRow row) {
        var context = DataFormContext.createWithDataSource(name, target, this, dataFormContext().registryFinder());
        context.setUserContext(dataFormContext().userContext());
        context.setReferenceDataSourceFactory(dataFormContext().referenceDataSourceFactory());
        context.setStartAction(DataFormAction.Insert);
        return AppFormDialog.showModalDataForm(context).thenComposeAsync(result ->
                isCurrent(row) ? executeRefresh() : CompletableFuture.completedStage(null), Platform::runLater);
    }
    /** Prepares an independent target source before requesting its initial draft. */
    private CompletionStage<Void> transform(String name) {
        return runSavedAction(TradeStatus.Posted, (source, id) -> {
            var row = currentRow();
            var factory = dataFormContext().referenceDataSourceFactory();
            if (factory == null)
                return CompletableFuture.failedStage(new IllegalStateException("Could not open " + name + "."));
            return factory.apply(name).thenComposeAsync(module -> {
                if (!isCurrent(row) || getScene() == null)
                    return CompletableFuture.completedStage(null);
                if (!(module instanceof RemoteFormDataModule target))
                    return CompletableFuture.failedStage(new IllegalStateException("Could not open " + name + "."));
                return source.transformAsync(id, name).thenComposeAsync(draft -> {
                    if (!isCurrent(row) || getScene() == null)
                        return CompletableFuture.completedStage(null);
                    target.setInitialDraft(draft);
                    return openDraft(name, target, row);
                }, Platform::runLater);
            }, Platform::runLater);
        });
    }
    /** Includes only target forms supplied by the session registry. */
    private void addTarget(ContextMenu menu, String name, String caption) {
        if (dataFormContext().registryFinder().findForm(name) == null)
            return;
        var item = new MenuItem(caption);
        item.setOnAction(event -> DesktopExceptionHandler.observe(transform(name)));
        menu.getItems().add(item);
    }
    /** Builds the ordered target list for this particular document type. */
    private ContextMenu transformationMenu() {
        var menu = new ContextMenu();
        switch (dataFormContext().registryName().toUpperCase(Locale.ROOT)) {
            case "SALESORDER" -> addTarget(menu, "SalesDeliveryNote", "Create Delivery Note");
            case "SALESDELIVERYNOTE" -> {
                addTarget(menu, "SalesInvoice", "Create Invoice");
                addTarget(menu, "SalesReturn", "Create Return");
            }
            case "SALESINVOICE" -> {
                addTarget(menu, "CustomerReceipt", "Create Receipt");
                addTarget(menu, "SalesCreditNote", "Create Credit Note");
                addTarget(menu, "SalesCancellation", "Create Invoice Cancellation");
            }
            case "CUSTOMERRECEIPT" -> addTarget(menu, "CustomerReceiptCancellation", "Create Receipt Cancellation");
            case "PURCHASEORDER" -> addTarget(menu, "PurchaseDeliveryNote", "Create Delivery Note");
            case "PURCHASEDELIVERYNOTE" -> {
                addTarget(menu, "PurchaseInvoice", "Create Invoice");
                addTarget(menu, "PurchaseReturn", "Create Return");
            }
            case "PURCHASEINVOICE" -> {
                addTarget(menu, "SupplierPayment", "Create Payment");
                addTarget(menu, "PurchaseCreditNote", "Create Credit Note");
                addTarget(menu, "PurchaseCancellation", "Create Invoice Cancellation");
            }
            case "SUPPLIERPAYMENT" -> addTarget(menu, "SupplierPaymentCancellation", "Create Payment Cancellation");
            case "STOCKTRADE" -> addTarget(menu, "StockTrade", "Create Stock Transaction Cancellation");
        }
        return menu;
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
        var menu = transformationMenu();
        if (!menu.getItems().isEmpty()) {
            btnTransform = toolBar.addDropDownButton(null, "Create…", menu);
            toolBar.placeControlAfter(btnPost, btnTransform);
        }
        if (isTrade()) {
            btnEditProductName = toolBar.addButton("table_edit.png", "Edit Product Name", this::executeEditProductName);
            toolBar.placeControlAfter(btnTransform == null ? btnPost : btnTransform, btnEditProductName);
        }
        return true;
    }
    /** Enforces the same Save policy for keyboard and toolbar commands. */
    @Override
    protected boolean supportsAction(DataFormAction action) {
        return super.supportsAction(action) && (action != DataFormAction.Save || hasStatus(TradeStatus.Draft));
    }
    /** Enables each document command only in its permitted state. */
    @Override
    protected void enableCommands() {
        super.enableCommands();
        if (btnCalculate == null)
            return;
        btnCalculate.setDisable(!canEditDraft());
        btnPost.setDisable(!canRunSavedAction(TradeStatus.Draft));
        if (btnTransform != null)
            btnTransform.setDisable(!canRunSavedAction(TradeStatus.Posted) || hasItemChanges());
        if (btnEditProductName != null)
            btnEditProductName.setDisable(!canEditDraft());
    }
    /** Locks the master and detail controls together outside draft status. */
    @Override
    protected void enableControls() {
        super.enableControls();
        if (!isInListState() && !hasStatus(TradeStatus.Draft) && !itemPage.isReadOnly())
            itemPage.setReadOnly(true);
    }
}
