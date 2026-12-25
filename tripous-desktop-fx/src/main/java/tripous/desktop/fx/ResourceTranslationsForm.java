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

import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.scene.control.ComboBox;
import javafx.scene.control.TableView;
import tripous.Strings;
import tripous.Texts;
import tripous.data.DataColumn;
import tripous.data.DataRow;
import tripous.data.DataTable;
import tripous.data.ResourceTranslationService;
import tripous.data.SqlStore;
import tripous.data.SqlStores;

/** Displays resource keys, original text and one selected translation language. */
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
        binder = GridBinder.bindGrid(grid, view, true);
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
    }
    /** Coalesces language notifications during a load into one follow-up query. */
    private void refreshTranslations() {
        if (isDisposed() || isClosing() || (source == null && store == null)) {
            return;
        }
        if (busy) {
            refreshPending = true;
            return;
        }
        busy = true;
        grid.setDisable(true);
        toolBar.panel().setDisable(true);
        var operation = CompletableFuture.completedStage(null).thenCompose(ignored -> loadTranslations())
                .thenAcceptAsync(table -> {
                    if (isDisposed() || isClosing()) {
                        table.close();
                    } else {
                        bindTranslations(table);
                    }
                }, Platform::runLater).exceptionallyComposeAsync(failure -> {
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

    //  ● Construction
    /** Creates the translation toolbar and read-only list. */
    public ResourceTranslationsForm() {
        setPadding(new Insets(4));
        toolBar.addButton("table_refresh.png", Texts.L("Refresh"), this::refreshTranslations);
        cboLanguage = toolBar.addComboBox(null, -1, 150);
        cboLanguage.setPromptText(Texts.L("Language"));
        cboLanguage.setAccessibleText(cboLanguage.getPromptText());
        cboLanguage.setDisable(true);
        cboLanguage.valueProperty().addListener(observable -> applyLanguageSelection());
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
        releaseTranslations();
        cboLanguage.getItems().clear();
        source = null;
        store = null;
        super.closed();
    }
}
