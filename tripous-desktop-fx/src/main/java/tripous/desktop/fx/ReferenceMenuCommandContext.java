/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.desktop.fx;

import javafx.scene.control.Control;
import tripous.data.DataRow;
import tripous.data.FieldDef;
import tripous.data.LocatorActions;
import tripous.data.LocatorDef;

/** Captures the work row and reference identifier when the menu opens. */
public final class ReferenceMenuCommandContext {
    private final ReferenceMenuActionType action;
    private final ReferenceContextMenu menu;
    private final DataRow row;
    private final Object key;
    private DataFormContext formContext;

    //  ● Construction
    /** Captures the original reference even if the table later changes position. */
    ReferenceMenuCommandContext(ReferenceMenuActionType action, ReferenceContextMenu menu, DataRow row) {
        this.action = action;
        this.menu = menu;
        this.row = row;
        key = row == null ? null : row.get(menu.target().col());
    }

    //  ● Policy
    /** Locators use Edit for clearing and never offer lookup reload. */
    public static boolean isAllowed(LocatorDef locator, ReferenceMenuActionType action) {
        if (locator == null) {
            return action != ReferenceMenuActionType.View;
        }
        var allowed = locator.allowedActions();
        return switch (action) {
            case ShowList -> allowed.contains(LocatorActions.ShowList);
            case View -> allowed.contains(LocatorActions.View);
            case Add -> allowed.contains(LocatorActions.Add);
            case Edit, Clear -> allowed.contains(LocatorActions.Edit);
            case Reload -> false;
        };
    }
    /** Rechecks the original binding, row, key and editor policy after a delay. */
    public boolean isCurrent() {
        return menu.accepts(this, key);
    }

    //  ● Properties
    /** Returns the completed reference dialog, or null before it closes. */
    public DataFormContext formContext() {
        return formContext;
    }
    /** Records the result before the page applies the returned identifier. */
    void setFormContext(DataFormContext value) {
        formContext = value;
    }
    /** Returns the requested action. */
    public ReferenceMenuActionType actionType() {
        return action;
    }
    /** Returns the originating menu. */
    public ReferenceContextMenu menu() {
        return menu;
    }
    /** Returns the field or grid binding. */
    public Binding binding() {
        return menu.binding();
    }
    /** Returns the reference field, including for a projected grid column. */
    public FieldDef field() {
        return menu.target().field();
    }
    /** Returns the originating editor control. */
    public Control caller() {
        return menu.target().caller();
    }
    /** Returns the original work row. */
    public DataRow row() {
        return row;
    }
    /** Returns the referenced identifier for View and Edit. */
    public Object rowId() {
        return action == ReferenceMenuActionType.View || action == ReferenceMenuActionType.Edit ? key : null;
    }
    /** Returns the form declared by the lookup or locator. */
    public String formName() {
        var target = menu.target();
        return target.locator() == null ? target.source().get().lookupDef().form() : target.locator().form();
    }
}
