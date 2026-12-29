/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.desktop.fx;

import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.function.IntPredicate;

import javafx.event.EventTarget;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Tab;
import javafx.scene.control.TabPane;
import javafx.stage.WindowEvent;
import tripous.Sys;

/** Manages form openings and tab header actions for one JavaFX workspace. */
public class AppFormPagerHandler {
    private final TabPane pager;
    private boolean tabHeaderContextMenuVisible;
    private int maxAllowedTabPages = -1;

    //  ● Tab header actions
    /** Collects user-closable tabs in visual order relative to the clicked header. */
    private List<Tab> targets(Tab anchor, IntPredicate include) {
        var result = new ArrayList<Tab>();
        var tabs = pager.getTabs();
        int index = tabs.indexOf(anchor);
        if (index >= 0) {
            for (int i = 0; i < tabs.size(); i++) {
                var tab = tabs.get(i);
                if (include.test(i - index) && tab.getContent() instanceof AppForm form && form.closableByUser()) {
                    result.add(tab);
                }
            }
        }
        return result;
    }
    /** Rechecks each target after previous close callbacks and stops at the first veto. */
    private void closeTabs(List<Tab> tabs) {
        CompletionStage<Boolean> batch = CompletableFuture.completedStage(true);
        for (var tab : tabs) {
            batch = batch.thenCompose(proceed -> {
                if (!proceed || tab.getTabPane() != pager || !(tab.getContent() instanceof AppForm form)
                        || !form.closableByUser()) {
                    return CompletableFuture.completedStage(proceed);
                }
                return form.requestUserClose().thenApply(closed -> closed && !pager.getTabs().contains(tab));
            });
        }
        DesktopExceptionHandler.observe(batch);
    }
    /** Updates availability when the menu opens and takes a fresh snapshot on invocation. */
    private void addAction(ContextMenu menu, Tab anchor, String text, IntPredicate include) {
        var item = MenuExtensions.addMenuItem(menu.getItems(), text, () -> closeTabs(targets(anchor, include)));
        menu.addEventHandler(WindowEvent.WINDOW_SHOWING,
                event -> item.setDisable(targets(anchor, include).isEmpty()));
    }
    /** Configures the optional context menu for a form tab. */
    private void configureMenu(Tab tab) {
        if (!tabHeaderContextMenuVisible) {
            tab.setContextMenu(null);
            return;
        }
        var menu = new ContextMenu();
        addAction(menu, tab, "Close", offset -> offset == 0);
        addAction(menu, tab, "Close Other Tabs", offset -> offset != 0);
        addAction(menu, tab, "Close All", offset -> true);
        addAction(menu, tab, "Close Tabs to the Left", offset -> offset < 0);
        addAction(menu, tab, "Close Tabs to the Right", offset -> offset > 0);
        tab.setContextMenu(menu);
    }

    //  ● Construction
    /** Enables native middle-click closure even on unselected closable tabs. */
    public AppFormPagerHandler(TabPane pager) {
        AppForm.checkFxThread();
        this.pager = Objects.requireNonNull(pager, "pager");
        pager.setTabClosingPolicy(TabPane.TabClosingPolicy.ALL_TABS);
    }

    //  ● Workspace
    /** Returns the matching tab ignoring case, or null if absent. */
    public Tab findTabItem(String formId) {
        AppForm.checkFxThread();
        for (var tab : pager.getTabs()) {
            if (tab.getContent() instanceof AppForm form && form.context() != null
                    && Sys.isSameText(formId, form.formId())) {
                return tab;
            }
        }
        return null;
    }
    /** Returns the matching open form or null if absent. */
    public AppForm findAppForm(String formId) {
        var tab = findTabItem(formId);
        return tab == null ? null : (AppForm) tab.getContent();
    }
    /** Selects an existing opening or starts a new one without waiting for asynchronous startup. */
    public AppForm showAppForm(FormContext context) {
        Objects.requireNonNull(context, "context");
        var existing = findTabItem(context.formId());
        if (existing != null) {
            pager.getSelectionModel().select(existing);
            return (AppForm) existing.getContent();
        }
        if (maxAllowedTabPages > 0 && pager.getTabs().size() >= maxAllowedTabPages) {
            throw new IllegalStateException("The maximum number of allowed tab pages has been reached: "
                    + maxAllowedTabPages);
        }
        context.setDisplayMode(FormDisplayMode.TabItem);
        var form = context.createForm();
        var tab = new Tab();
        context.setParentControl(tab);
        // Make the opening discoverable from the form's own setup hook.
        tab.setContent(form);
        configureMenu(tab);
        pager.getTabs().add(tab);
        try {
            var ready = form.setup(context).toCompletableFuture();
            if (ready.isCompletedExceptionally()) {
                ready.join();
            }
        } catch (RuntimeException | Error failure) {
            pager.getTabs().remove(tab);
            throw failure;
        }
        pager.getSelectionModel().select(tab);
        return form;
    }
    /** Opens or selects a data form without assuming ownership of the supplied source. */
    public DataForm showDataForm(DataFormContext context) {
        return DataForm.class.cast(showAppForm(context));
    }
    /** Opens a registered form with a local module owned by this tab. */
    public DataForm showDataForm(String registryName) throws SQLException {
        return showDataForm(registryName, null);
    }
    /** Reuses an existing tab before allocating a module for a new opening. */
    public DataForm showDataForm(String registryName, EventTarget caller) throws SQLException {
        var existing = findTabItem(registryName);
        if (existing != null) {
            var form = DataForm.class.cast(existing.getContent());
            pager.getSelectionModel().select(existing);
            return form;
        }
        var context = DataFormContext.create(registryName, caller);
        try {
            var form = showDataForm(context);
            form.closure().whenComplete((ignored, failure) -> context.module().close());
            return form;
        } catch (RuntimeException | Error failure) {
            context.module().close();
            throw failure;
        }
    }
    /** Asks once about all pending data edits without closing or switching tabs. */
    public CompletionStage<Boolean> confirmDiscardChangesAsync(String message) {
        AppForm.checkFxThread();
        boolean pending = pager.getTabs().stream().anyMatch(tab -> tab.getContent() instanceof DataForm form
                && form.itemPage() != null && form.hasItemChanges());
        if (!pending)
            return CompletableFuture.completedStage(true);
        var selected = pager.getSelectionModel().getSelectedItem();
        if (selected != null && selected.getContent() instanceof DataForm active)
            return active.confirmDiscard(message);
        return MessageBox.yesNo(message, pager);
    }
    /** Requests programmatic closure even when the header has no close button. */
    public void closeForm(String formId) {
        var form = findAppForm(formId);
        if (form != null) {
            form.closeForm();
        }
    }

    //  ● Properties
    /** Returns the managed workspace. */
    public TabPane pager() {
        return pager;
    }
    /** Returns whether the user can drag tabs into a new order. */
    public boolean canUserReorderTabs() {
        return pager.getTabDragPolicy() == TabPane.TabDragPolicy.REORDER;
    }
    /** Selects the native JavaFX tab drag policy. */
    public void setCanUserReorderTabs(boolean value) {
        AppForm.checkFxThread();
        pager.setTabDragPolicy(value ? TabPane.TabDragPolicy.REORDER : TabPane.TabDragPolicy.FIXED);
    }
    /** Returns whether form headers offer the close actions. */
    public boolean isTabHeaderContextMenuVisible() {
        return tabHeaderContextMenuVisible;
    }
    /** Applies the menu setting to existing and future form tabs. */
    public void setTabHeaderContextMenuVisible(boolean value) {
        AppForm.checkFxThread();
        if (tabHeaderContextMenuVisible != value) {
            tabHeaderContextMenuVisible = value;
            for (var tab : pager.getTabs()) {
                if (tab.getContent() instanceof AppForm) {
                    configureMenu(tab);
                }
            }
        }
    }
    /** Returns the tab limit or -1 for no limit. */
    public int maxAllowedTabPages() {
        return maxAllowedTabPages;
    }
    /** Limits new openings without closing existing tabs. */
    public void setMaxAllowedTabPages(int value) {
        AppForm.checkFxThread();
        if (value == 0 || value < -1) {
            throw new IllegalArgumentException("The tab limit must be -1 or positive.");
        }
        maxAllowedTabPages = value;
    }
}
