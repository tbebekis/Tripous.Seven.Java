/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package minierp.remapp.apphost;

import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;

import javafx.application.Platform;
import minierp.desktop.common.MainWindow;
import minierp.remapp.DataModuleRemClient;
import minierp.remapp.RemoteFormDataModule;
import tripous.UserContext;
import tripous.data.IDataModule;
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
        if (module == null || !supported(form) || !form.canAccess(context.currentUser()) || !module.canAccess(context.currentUser()))
            return CompletableFuture.failedStage(new IllegalStateException("Form unavailable: " + name));
        var client = new DataModuleRemClient(AppHost.api(), module.name(), registry);
        return RemoteFormDataModule.createAsync(client, module);
    }
    /** Ignores results delivered during or after logout. */
    private boolean active() {
        return main.isShowing() && !main.getScene().getRoot().isDisabled();
    }

    //  ● Construction
    /** Shares the signed-in definitions with every form in the workspace. */
    AppHostForms(MainWindow main, DesktopSessionRegistry registry, UserContext context) {
        this.main = main;
        this.registry = registry;
        this.context = context;
    }

    //  ● Navigation
    /** Keeps account management out of the generic record editor, including reference dialogs. */
    static boolean supported(FormDef form) {
        return !"SysAppUsers".equalsIgnoreCase(form.module());
    }
    /** Attaches the content pager when the main window opens. */
    void setContent(AppFormPagerHandler value) {
        content = value;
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
