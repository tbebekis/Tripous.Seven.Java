/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.desktop.fx;

import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.function.BiConsumer;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

import javafx.event.ActionEvent;
import javafx.event.EventHandler;
import javafx.geometry.Side;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Control;
import javafx.scene.control.MenuItem;
import javafx.scene.input.ContextMenuEvent;
import tripous.Texts;
import tripous.data.DataColumn;
import tripous.data.DataRow;
import tripous.data.DataView;
import tripous.data.FieldDef;
import tripous.data.LocatorDef;
import tripous.data.LookupSource;

/** Shares a reference menu between the standard item and detail editor implementations. */
public class ReferenceContextMenu implements AutoCloseable {
    /** Adapts the original binding to the editor lifetime and its own posting rules. */
    record Target(Binding binding, Control caller, FieldDef field, DataColumn<?> col, DataView DS,
                  LocatorDef locator, Supplier<LookupSource> source, BooleanSupplier writable,
                  BiConsumer<ReferenceMenuCommandContext, Selection> assign,
                  BiConsumer<LookupSource, Boolean> refresh) {
    }

    /** A typed key and optional source row for snapshots or locator mappings. */
    record Selection(Object key, DataRow row) {
    }

    private final ContextMenu menu = new ContextMenu();
    private final EventHandler<ActionEvent> click = event -> open();
    private final EventHandler<ContextMenuEvent> request = this::requestMenu;
    private ReferenceContextMenuHost host;
    private Target target;
    private ContextMenu previous;
    private boolean closed;
    private volatile boolean busy;

    //  ● Menu handling
    /** Checks the menu before either a field or a grid editor takes ownership. */
    private void checkInitialization() {
        if (closed) {
            throw new IllegalStateException("The reference menu is closed.");
        }
        if (target != null) {
            throw new TripousDesktopException("The reference menu is already initialized.");
        }
    }
    /** Prevents JavaFX from opening the default popup when the binding is locked. */
    private void requestMenu(ContextMenuEvent event) {
        event.consume();
        open();
    }
    /** Adds a localized standard command. */
    private void add(ReferenceMenuActionType action, String caption) {
        var item = new MenuItem(Texts.L(caption));
        item.setUserData(action);
        menu.getItems().add(item);
    }
    /** Captures the same work row for every action in one opening. */
    private void prepare() {
        var row = target.DS().current();
        for (var item : menu.getItems()) {
            if (item.getUserData() instanceof ReferenceMenuActionType action) {
                var command = new ReferenceMenuCommandContext(action, this, row);
                item.setVisible(ReferenceMenuCommandContext.isAllowed(target.locator(), action));
                item.setDisable(!item.isVisible() || !command.isCurrent() || !host.canExecute(command));
                item.setOnAction(event -> dispatch(command));
            }
        }
    }
    /** Checks permissions again at click time and observes asynchronous failures. */
    private void dispatch(ReferenceMenuCommandContext command) {
        if (busy || !command.isCurrent() || !host.canExecute(command)) {
            return;
        }
        busy = true;
        try {
            DesktopExceptionHandler.observe(host.execute(command).whenComplete((result, failure) -> busy = false));
        } catch (RuntimeException failure) {
            busy = false;
            DesktopExceptionHandler.observe(CompletableFuture.failedFuture(failure));
        }
    }

    //  ● Construction
    /** Creates the standard commands in desktop display order. */
    public ReferenceContextMenu() {
        add(ReferenceMenuActionType.ShowList, "Show List");
        add(ReferenceMenuActionType.Reload, "Reload");
        add(ReferenceMenuActionType.View, "View");
        add(ReferenceMenuActionType.Edit, "Edit");
        add(ReferenceMenuActionType.Add, "Add");
        add(ReferenceMenuActionType.Clear, "Clear");
        menu.setOnShowing(event -> prepare());
    }

    //  ● Binding
    /** Connects a lookup or locator managed by an item binder. */
    public void initialize(ReferenceContextMenuHost host, Binding binding) {
        Objects.requireNonNull(host, "host");
        checkInitialization();
        if (!(binding instanceof FieldBinding<?> field)) {
            throw new IllegalArgumentException("Expected a field binding.");
        }
        var editor = field.referenceTarget();
        if (editor == null) {
            throw new IllegalArgumentException("Expected a lookup or locator field binding.");
        }
        field.attachMenu(this);
        attach(host, editor);
    }
    /** Connects one live editor and remembers its previous menu for cleanup. */
    void attach(ReferenceContextMenuHost host, Target value) {
        checkInitialization();
        this.host = Objects.requireNonNull(host);
        target = value;
        var caller = target.caller();
        previous = caller.getContextMenu();
        caller.setContextMenu(menu);
        caller.addEventFilter(ContextMenuEvent.CONTEXT_MENU_REQUESTED, request);
        if (caller instanceof Button btnMenu) {
            btnMenu.addEventHandler(ActionEvent.ACTION, click);
            boolean visible = !target.locator().allowedActions().isEmpty();
            btnMenu.setVisible(visible);
            btnMenu.setManaged(visible);
        }
    }
    /** Opens the menu from the locator button or a lookup context gesture. */
    public void open() {
        if (busy || !canOpen()) {
            return;
        }
        if (target.caller() instanceof ComboBox<?> cbo) {
            cbo.hide();
        }
        if (canOpen()) {
            menu.show(target.caller(), Side.BOTTOM, 0, 0);
        }
    }
    /** Rejects detached, locked and empty targets. */
    protected boolean canOpen() {
        if (closed || target == null || target.caller().getContextMenu() != menu || target.caller().isDisabled()) {
            return false;
        }
        var scene = target.caller().getScene();
        return scene != null && scene.getWindow() != null && scene.getWindow().isShowing()
                && target.writable().getAsBoolean() && target.DS().current() != null
                && (target.field() == null || !target.field().isReadOnly() && !target.field().isReadOnlyUI())
                && !target.col().readOnly() && !target.col().isComputed()
                && (target.locator() == null || !target.locator().allowedActions().isEmpty())
                && host.canOpenRefContextMenu(this);
    }
    /** Checks the original work row and the current action mask. */
    boolean accepts(ReferenceMenuCommandContext command, Object key) {
        return canOpen() && target.DS().current() == command.row()
                && command.row().findColumn(target.col().name()) == target.col()
                && LookupValues.retainsKey(command.row(), target.col(), key)
                && ReferenceMenuCommandContext.isAllowed(target.locator(), command.actionType())
                && (command.actionType() != ReferenceMenuActionType.Clear
                    || FieldBinding.allowsNull(target.col(), target.field()));
    }
    /** Keeps an active grid cell alive while a reference dialog takes focus. */
    boolean isBusy() {
        return busy;
    }
    /** Prevents a different page from executing this menu's command. */
    boolean ownedBy(ReferenceContextMenuHost owner) {
        return host == owner;
    }
    /** Returns the live editor adapter. */
    Target target() {
        return target;
    }
    /** Returns the original field or grid binding. */
    public Binding binding() {
        return target.binding();
    }
    /** Returns the JavaFX menu for customization. */
    public ContextMenu menu() {
        return menu;
    }

    //  ● Lifetime
    /** Restores the previous menu and disconnects the editor. */
    @Override
    public void close() {
        if (!closed && target != null) {
            closed = true;
            menu.hide();
            var caller = target.caller();
            caller.removeEventFilter(ContextMenuEvent.CONTEXT_MENU_REQUESTED, request);
            if (caller.getContextMenu() == menu) {
                caller.setContextMenu(previous);
            }
            if (caller instanceof Button btnMenu) {
                btnMenu.removeEventHandler(ActionEvent.ACTION, click);
                btnMenu.setVisible(true);
                btnMenu.setManaged(true);
            }
        }
    }
}
