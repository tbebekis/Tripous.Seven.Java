/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.desktop.fx;

import java.sql.SQLException;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CompletionStage;
import java.util.function.Supplier;

import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.TableView;
import tripous.Strings;
import tripous.Sys;
import tripous.Texts;
import tripous.data.DataColumn;
import tripous.data.DataRow;
import tripous.data.DataTable;
import tripous.data.ResourceTranslationService;
import tripous.data.SqlStore;
import tripous.data.SqlStores;

/** Edits one translation language at a time alongside the original resource text. */
public class ResourceTranslationsForm extends AppForm {
    /** Keeps the language identity independent of generated column names and localized captions. */
    private record Language(String id, DataColumn<?> column) {
        /** Displays the language caption in the selector. */
        @Override
        public String toString() {
            return column.caption();
        }
    }

    private final ToolBar toolBar = new ToolBar();
    private final TableView<DataRow> grid = new TableView<>();
    private final Button btnEdit;
    private final Button btnDelete;
    private TranslationEditor editor;
    private ComboBox<Language> cboLanguage;
    private ResourceTranslationSource source;
    private SqlStore store;
    private DataTable tblTranslations;
    private GridBinder binder;
    private boolean busy;
    private boolean refreshPending;

    //  ● Translation data
    /** Uses session callbacks when supplied and keeps local database work off the JavaFX thread. */
    private CompletionStage<DataTable> loadTranslations() {
        if (source != null) {
            return source.load().get();
        }
        var local = store;
        return CompletableFuture.supplyAsync(() -> {
            try {
                return ResourceTranslationService.load(local);
            } catch (SQLException failure) {
                throw new CompletionException(failure);
            }
        });
    }
    /** Detaches listeners before disposing the owned table. */
    private void releaseTranslations() {
        if (binder != null) {
            binder.close();
            binder = null;
        }
        if (tblTranslations != null) {
            tblTranslations.close();
            tblTranslations = null;
        }
    }
    /** Retains the selected language across changes in column order and falls back to the first translation. */
    private void bindTranslations(DataTable table) {
        Objects.requireNonNull(table, "Translation table");
        var view = table.defaultView();
        var previous = cboLanguage.getValue();
        cboLanguage.getItems().clear();
        releaseTranslations();
        tblTranslations = table;
        binder = GridBinder.bindEditableGrid(grid, view, true);
        binder.setFilterPanelVisible(true);
        for (var column : grid.getColumns()) {
            var col = table.findColumn(column.getId());
            if (col == null || col.readOnly() || !(col.extendedProperties().get("LanguageId") instanceof String)) {
                column.setEditable(false);
                continue;
            }
            column.setOnEditStart(event -> {
                var row = event.getRowValue();
                if (needsTextArea(row.get(col))) {
                    Platform.runLater(() -> {
                        var cell = grid.getEditingCell();
                        if (!isDisposed() && !busy && cell != null && cell.getTableColumn() == column
                                && grid.getSelectionModel().getSelectedItem() == row) {
                            binder.cancelPendingEdits();
                            editTranslation();
                        }
                    });
                }
            });
            column.setOnEditCommit(event -> commitCell(event.getRowValue(), col, (String) event.getNewValue()));
        }
        Language selected = null;
        for (var col : table.columns()) {
            if (!col.readOnly() && col.extendedProperties().get("LanguageId") instanceof String id) {
                var language = new Language(id, col);
                cboLanguage.getItems().add(language);
                if (previous != null && id.equals(previous.id())) {
                    selected = language;
                }
            }
        }
        cboLanguage.setDisable(cboLanguage.getItems().isEmpty());
        if (selected == null && !cboLanguage.getItems().isEmpty()) {
            selected = cboLanguage.getItems().getFirst();
        }
        cboLanguage.setValue(selected);
    }
    /** Shows all source columns and only the active editable language. */
    private void applyLanguageSelection() {
        if (binder == null || busy) {
            return;
        }
        var language = cboLanguage.getValue();
        for (var column : grid.getColumns()) {
            var col = tblTranslations.findColumn(column.getId());
            if (col != null) {
                column.setVisible(col.readOnly() || language != null && col == language.column());
            }
        }
        binder.bestFitColumns();
        updateCommands();
    }
    /** Coalesces language notifications during a load into one follow-up query. */
    private void refreshTranslations() {
        if (isDisposed() || isClosing() || (source == null && store == null)) {
            return;
        }
        if (!busy && grid.getEditingCell() != null && !binder.applyPendingEdits()) {
            return;
        }
        if (busy) {
            refreshPending = true;
            return;
        }
        runOperation(() -> loadTranslations().thenAcceptAsync(table -> {
            if (isDisposed() || isClosing()) {
                table.close();
            } else {
                bindTranslations(table);
            }
        }, Platform::runLater));
    }
    /** Serializes loads, prompts and writes and releases the controls even after synchronous failures. */
    private void runOperation(Supplier<CompletionStage<Void>> action) {
        if (busy || isDisposed() || isClosing()) {
            return;
        }
        busy = true;
        grid.setDisable(true);
        toolBar.panel().setDisable(true);
        var operation = CompletableFuture.completedStage(null).thenCompose(ignored -> action.get())
                .exceptionallyComposeAsync(failure -> {
                    if (isDisposed() || isClosing()) {
                        return CompletableFuture.completedStage(null);
                    }
                    var cause = failure instanceof CompletionException ? failure.getCause() : failure;
                    return MessageBox.error(cause.getMessage(), this);
                }, Platform::runLater);
        DesktopExceptionHandler.observe(operation.whenCompleteAsync((ignored, failure) -> {
            busy = false;
            if (!isDisposed() && !isClosing()) {
                grid.setDisable(false);
                toolBar.panel().setDisable(false);
                applyLanguageSelection();
                if (refreshPending) {
                    refreshPending = false;
                    refreshTranslations();
                }
            }
        }, Platform::runLater));
    }

    //  ● Translation commands
    /** Enables editing only for a selected language and deletion for any selected resource. */
    private void updateCommands() {
        var row = grid.getSelectionModel().getSelectedItem();
        btnDelete.setDisable(row == null);
        btnEdit.setDisable(row == null || cboLanguage.getValue() == null);
    }
    /** Persists a single language through the selected session or local store. */
    private CompletionStage<Void> writeTranslation(String id, String key, String value) {
        if (source != null) {
            return source.save().save(id, key, Objects.requireNonNullElse(value, ""));
        }
        var local = store;
        return CompletableFuture.runAsync(() -> {
            try {
                ResourceTranslationService.save(local, id, key, value);
            } catch (SQLException failure) {
                throw new CompletionException(failure);
            }
        });
    }
    /** Captures the key and column before dispatch and updates the row only after a successful write. */
    private CompletionStage<Void> saveTranslation(DataRow row, DataColumn<?> col, String draft) {
        String key = (String) row.get("ResKey");
        String id = (String) col.extendedProperties().get("LanguageId");
        String value = Strings.trim(draft).isEmpty() ? null : draft;
        return CompletableFuture.completedStage(null).thenCompose(ignored -> writeTranslation(id, key, value))
                .thenRunAsync(() -> {
                    if (!isDisposed() && !isClosing()) {
                        row.set(col.name(), value);
                        row.acceptChanges();
                        Sys.uiLog("Resource translation saved: " + key);
                    }
                }, Platform::runLater);
    }
    /** A single-line TextField would silently remove these characters even without user changes. */
    private static boolean needsTextArea(Object value) {
        return value instanceof String text && (text.contains("\n") || text.contains("\r") || text.contains("\t"));
    }
    /** Keeps a failed inline draft in the multiline editor for correction or cancellation. */
    private void commitCell(DataRow row, DataColumn<?> col, String draft) {
        var language = cboLanguage.getValue();
        if (language == null || language.column() != col || row == null || needsTextArea(row.get(col))) {
            return;
        }
        runOperation(() -> saveTranslation(row, col, draft).exceptionallyComposeAsync(failure -> {
            if (isDisposed() || isClosing()) {
                return CompletableFuture.completedStage(null);
            }
            grid.refresh();
            var cause = failure instanceof CompletionException ? failure.getCause() : failure;
            return MessageBox.error(cause.getMessage(), this).thenCompose(ignored -> openEditor(row, col, draft));
        }, Platform::runLater));
    }
    /** Opens the original and translation side by side for the selected resource. */
    private void editTranslation() {
        var row = grid.getSelectionModel().getSelectedItem();
        var language = cboLanguage.getValue();
        if (row != null && language != null) {
            var col = language.column();
            runOperation(() -> openEditor(row, col, (String) row.get(col)));
        }
    }
    /** Uses the first nonempty original language value and preserves multiline drafts. */
    private CompletionStage<Void> openEditor(DataRow row, DataColumn<?> col, String draft) {
        if (isDisposed() || isClosing()) {
            return CompletableFuture.completedStage(null);
        }
        String original = "";
        for (var candidate : tblTranslations.columns()) {
            if (candidate.readOnly() && candidate.extendedProperties().get("LanguageId") instanceof String
                    && row.get(candidate) instanceof String text && !text.isEmpty()) {
                original = text;
                break;
            }
        }
        editor = new TranslationEditor(Ui.getOwnerWindow(this), (String) row.get("ResKey"), original,
                col.caption(), draft, value -> saveTranslation(row, col, value));
        return editor.open().whenComplete((ignored, failure) -> editor = null);
    }
    /** Deletes the resource in every language, including inactive languages. */
    private CompletionStage<Void> deleteKey(String key) {
        if (source != null) {
            return source.delete().apply(key);
        }
        var local = store;
        return CompletableFuture.runAsync(() -> {
            try {
                ResourceTranslationService.deleteResourceKey(local, key);
            } catch (SQLException failure) {
                throw new CompletionException(failure);
            }
        });
    }
    /** Confirms deletion and removes the captured row only after the service accepts it. */
    private void deleteResource() {
        var row = grid.getSelectionModel().getSelectedItem();
        if (row == null) {
            return;
        }
        String key = (String) row.get("ResKey");
        runOperation(() -> MessageBox.yesNo(Texts.L("Delete this resource key and its translations?"), this)
                .thenCompose(yes -> {
                    if (!yes || isDisposed() || isClosing()) {
                        return CompletableFuture.completedStage(null);
                    }
                    return deleteKey(key).thenRunAsync(() -> {
                        if (!isDisposed() && !isClosing() && tblTranslations.deleteRow(row)) {
                            row.acceptChanges();
                            Sys.uiLog("Resource translations deleted: " + key);
                        }
                    }, Platform::runLater);
                }));
    }

    //  ● Construction
    /** Creates the translation toolbar and grid. */
    public ResourceTranslationsForm() {
        setPadding(new Insets(4));
        toolBar.addButton("table_refresh.png", Texts.L("Refresh"), this::refreshTranslations);
        btnDelete = toolBar.addButton("table_delete.png", Texts.L("Delete Resource"), this::deleteResource);
        btnEdit = toolBar.addButton("table_edit.png", Texts.L("Edit Translation"), this::editTranslation);
        cboLanguage = toolBar.addComboBox(null, -1, 150);
        cboLanguage.setPromptText(Texts.L("Language"));
        cboLanguage.setAccessibleText(cboLanguage.getPromptText());
        cboLanguage.setDisable(true);
        cboLanguage.valueProperty().addListener(observable -> applyLanguageSelection());
        grid.getSelectionModel().selectedItemProperty().addListener(observable -> updateCommands());
        updateCommands();
        setTop(toolBar.panel());
        setCenter(grid);
    }

    //  ● Form lifecycle
    /** Resolves a supplied source or verifies local administration privileges before opening a store. */
    @Override
    protected void formInitialize() {
        super.formInitialize();
        if (context().tag() instanceof ResourceTranslationSource supplied) {
            source = supplied;
        } else {
            var user = context().userContext() == null ? null : context().userContext().currentUser();
            if (user == null || !user.isAdmin() && !user.isGod()) {
                throw new SecurityException(Texts.L("Administrator access is required to edit translations."));
            }
            store = SqlStores.createSqlStore((String) context().tag());
        }
        refreshTranslations();
    }
    /** Reloads the language columns after a saved language definition. */
    @Override
    protected void handleBroadcasterEvent(String eventName, Map<String, Object> args) {
        super.handleBroadcasterEvent(eventName, args);
        if (Strings.isSameText(eventName, "DataModule.Saved") && args != null
                && args.get("ModuleName") instanceof String name && Strings.isSameText(name, "SysLang")) {
            refreshTranslations();
        }
    }
    /** Releases the view and session references when the opening ends. */
    @Override
    protected void closed() {
        if (editor != null) {
            editor.hide();
        }
        releaseTranslations();
        cboLanguage.getItems().clear();
        source = null;
        store = null;
        super.closed();
    }
}
