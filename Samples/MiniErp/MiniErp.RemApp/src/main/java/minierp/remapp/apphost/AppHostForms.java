/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package minierp.remapp.apphost;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;

import javafx.application.Platform;
import minierp.desktop.common.MainWindow;
import minierp.remapp.DataModuleRemClient;
import minierp.remapp.RemoteFormDataModule;
import tripous.Json;
import tripous.Sys;
import tripous.Texts;
import tripous.UserContext;
import tripous.data.DataTable;
import tripous.data.IDataModule;
import tripous.data.JsonDataTable;
import tripous.desktop.fx.*;

/** Opens remote tabs and supplies independent sources to their reference dialogs. */
final class AppHostForms {
    private final MainWindow main;
    private final DesktopSessionRegistry registry;
    private final UserContext context;
    private final Set<String> opening = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
    private AppFormPagerHandler content;

    //  ● Data sources
    /** Prepares the complete lookup set before exposing the working tables to editors. */
    private CompletionStage<IDataModule> createDataSource(String name) {
        var form = registry.findForm(name);
        var module = form == null ? null : registry.findModule(form.module());
        if (module == null || !form.canAccess(context.currentUser()) || !module.canAccess(context.currentUser()))
            return CompletableFuture.failedStage(new IllegalStateException("Form unavailable: " + name));
        var client = new DataModuleRemClient(AppHost.api(), module.name(), registry);
        return RemoteFormDataModule.createAsync(client, module);
    }
    /** Ignores results delivered during or after logout. */
    private boolean active() {
        return main.isShowing() && !main.getScene().getRoot().isDisabled();
    }

    //  ● Translations
    /** Restores the table, captions and per-language permissions from the API packet. */
    private static DataTable translationTable(Map<String, Object> result) {
        var packet = Json.deserialize(Json.serialize(result.get("Table")), JsonDataTable.class);
        if (packet == null)
            throw new IllegalStateException("Missing translation table.");
        var tblTranslations = new DataTable();
        try {
            tblTranslations.setName("ResourceTranslations");
            DataModuleRemClient.buildPacketColumns(tblTranslations, packet);
            packet.rowsTo(tblTranslations);
            for (var column : packet.columns())
                tblTranslations.findColumn(column.name()).setCaption(column.title());
            var colKey = tblTranslations.findColumn("ResKey");
            if (colKey == null)
                throw new IllegalStateException("Missing resource key column.");
            colKey.setReadOnly(true);
            if (!(result.get("Languages") instanceof List<?> languages)
                    || languages.size() != tblTranslations.columnCount() - 1)
                throw new IllegalStateException("Missing translation languages.");
            for (var item : languages) {
                if (!(item instanceof Map<?, ?> language) || !(language.get("ColumnName") instanceof String name)
                        || !(language.get("LanguageId") instanceof String id) || id.isBlank()
                        || !(language.get("ReadOnly") instanceof Boolean readOnly))
                    throw new IllegalStateException("Invalid translation language.");
                var colLanguage = tblTranslations.findColumn(name);
                if (colLanguage == null || colLanguage == colKey
                        || colLanguage.extendedProperties().putIfAbsent("LanguageId", id) != null)
                    throw new IllegalStateException("Invalid translation column.");
                colLanguage.setReadOnly(readOnly);
            }
            tblTranslations.acceptChanges();
            return tblTranslations;
        } catch (RuntimeException failure) {
            tblTranslations.close();
            throw failure;
        }
    }
    /** Reloads only after a committed write and preserves the previous dictionary on failure. */
    private CompletionStage<Void> refreshResources() {
        if (!active())
            return CompletableFuture.completedStage(null);
        var accepted = new CompletableFuture<Void>();
        CompletableFuture.completedStage("App.GetStringResources").thenCompose(AppHost::operation)
                .thenApply(SessionLocalizer::new).whenCompleteAsync((localizer, error) -> {
                    if (error == null && active())
                        Texts.setCurrent(localizer);
                    accepted.complete(null);
                    if (error != null) {
                        Sys.logError(error);
                        // The form queues the row update first. The modal editor then queues its close.
                        Ui.post(() -> Ui.post(this::notifyRefreshFailure));
                    }
                }, Platform::runLater);
        return accepted;
    }
    /** Shows a separate notice only while the original workspace is still open. */
    private void notifyRefreshFailure() {
        if (active())
            DesktopExceptionHandler.observe(MessageBox.info(Texts.L("The translation change was saved, "
                    + "but the session could not reload the translations. Sign in again to refresh them."), main));
    }
    /** Propagates write failures to the form so the draft or original row remains available. */
    private CompletionStage<Void> writeTranslation(String action, Map<String, Object> parameters) {
        return AppHost.operation("App.ResourceTranslations." + action, parameters)
                .thenComposeAsync(ignored -> refreshResources(), Platform::runLater);
    }

    //  ● Construction
    /** Shares the signed-in definitions with every form in the workspace. */
    AppHostForms(MainWindow main, DesktopSessionRegistry registry, UserContext context) {
        this.main = main;
        this.registry = registry;
        this.context = context;
    }

    //  ● Navigation
    /** Attaches the content pager when the main window opens. */
    void setContent(AppFormPagerHandler value) {
        content = value;
    }
    /** Uses the query name as the tab identity because all select views share a form class. */
    void openQuery(String name, String title, Class<? extends AppForm> type, Object source) {
        if (content == null || !active())
            return;
        var form = FormContext.create(name, type.getName(), FormDisplayMode.TabItem, main, source);
        form.setTitle(title).setUserContext(context);
        content.showAppForm(form);
    }
    /** Opens the shared translation editor with session-specific remote callbacks. */
    void openTranslations() {
        if (content == null || !active())
            return;
        var source = new ResourceTranslationSource(
                () -> AppHost.operation("App.ResourceTranslations.Load").thenApply(AppHostForms::translationTable),
                (id, key, value) -> writeTranslation("Save", Map.of(
                        "LanguageId", id, "ResKey", key, "ResValue", value)),
                key -> writeTranslation("Delete", Map.of("ResKey", key)));
        var form = FormContext.create(ResourceTranslationsForm.class, FormDisplayMode.TabItem, main, source);
        form.setTitle(Texts.L("String Resources")).setUserContext(context);
        content.showAppForm(form);
    }
    /** Selects an existing tab or opens one copy even on repeated clicks. */
    CompletionStage<Void> open(String name) {
        if (content == null || !active())
            return CompletableFuture.completedStage(null);
        var existing = content.findAppForm(name);
        if (existing != null) {
            existing.setAsSelectedForm();
            return CompletableFuture.completedStage(null);
        }
        if (!opening.add(name))
            return CompletableFuture.completedStage(null);
        return CompletableFuture.completedStage(name).thenCompose(this::createDataSource)
                .thenAcceptAsync(source -> {
                    if (active()) {
                        var form = DataFormContext.createWithDataSource(name, source, main, registry);
                        form.setUserContext(context);
                        form.setTag(AppHost.api());
                        form.setReferenceDataSourceFactory(this::createDataSource);
                        content.showDataForm(form);
                    }
                }, Platform::runLater).exceptionallyComposeAsync(error -> {
                    if (!active())
                        return CompletableFuture.completedStage(null);
                    return MessageBox.error("Could not open form " + name + ".", main);
                }, Platform::runLater)
                .whenCompleteAsync((ignored, failure) -> opening.remove(name), Platform::runLater);
    }
}
