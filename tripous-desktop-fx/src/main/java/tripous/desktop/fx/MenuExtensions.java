/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.desktop.fx;

import java.util.List;

import javafx.event.ActionEvent;
import javafx.event.EventHandler;
import javafx.scene.control.CheckMenuItem;
import javafx.scene.control.Menu;
import javafx.scene.control.MenuItem;
import javafx.scene.control.SeparatorMenuItem;

/** Adds JavaFX menu entries to a menu or a host's item list in insertion order. */
public final class MenuExtensions {
    //  ● Private methods
    /** Adapts a parameterless action without invoking it during menu construction. */
    private static EventHandler<ActionEvent> handler(Runnable action) {
        return action == null ? null : event -> action.run();
    }
    /** Attaches the action and application data before publishing the entry. */
    private static <T extends MenuItem> T insert(List<MenuItem> items, T item,
                                                 EventHandler<ActionEvent> click, Object tag) {
        item.setUserData(tag);
        item.setOnAction(click);
        items.add(item);
        return item;
    }

    //  ● Construction
    /** Prevents construction of this utility class. */
    private MenuExtensions() {
    }

    //  ● Menu entries
    /** Adds a submenu and returns it for population. */
    public static Menu addMenu(List<MenuItem> items, String header) {
        return insert(items, new Menu(header), null, null);
    }
    /** Adds a separator. */
    public static SeparatorMenuItem addSeparator(List<MenuItem> items) {
        return insert(items, new SeparatorMenuItem(), null, null);
    }
    /** Adds a menu item without an action. */
    public static MenuItem addMenuItem(List<MenuItem> items, String header) {
        return insert(items, new MenuItem(header), null, null);
    }
    /** Adds a menu item with an action event handler. */
    public static MenuItem addMenuItem(List<MenuItem> items, String header, EventHandler<ActionEvent> click) {
        return addMenuItem(items, header, click, null);
    }
    /** Adds a menu item with an action event handler and user data. */
    public static MenuItem addMenuItem(List<MenuItem> items, String header,
                                       EventHandler<ActionEvent> click, Object tag) {
        return insert(items, new MenuItem(header), click, tag);
    }
    /** Adds a menu item with a parameterless action. */
    public static MenuItem addMenuItem(List<MenuItem> items, String header, Runnable action) {
        return addMenuItem(items, header, action, null);
    }
    /** Adds a menu item with a parameterless action and user data. */
    public static MenuItem addMenuItem(List<MenuItem> items, String header, Runnable action, Object tag) {
        return addMenuItem(items, header, handler(action), tag);
    }
    /** Adds an unchecked item. */
    public static CheckMenuItem addCheckBoxMenuItem(List<MenuItem> items, String header) {
        return addCheckBoxMenuItem(items, header, false);
    }
    /** Adds an unchecked item with a parameterless action. */
    public static CheckMenuItem addCheckBoxMenuItem(List<MenuItem> items, String header, Runnable action) {
        return addCheckBoxMenuItem(items, header, false, action);
    }
    /** Sets the initial selection without firing an action. */
    public static CheckMenuItem addCheckBoxMenuItem(List<MenuItem> items, String header, boolean checked) {
        return addCheckBoxMenuItem(items, header, checked, (EventHandler<ActionEvent>) null, null);
    }
    /** Adds a check item with an action event handler. */
    public static CheckMenuItem addCheckBoxMenuItem(List<MenuItem> items, String header,
                                                    boolean checked, EventHandler<ActionEvent> click) {
        return addCheckBoxMenuItem(items, header, checked, click, null);
    }
    /** Adds a check item with an action event handler and user data. */
    public static CheckMenuItem addCheckBoxMenuItem(List<MenuItem> items, String header, boolean checked,
                                                    EventHandler<ActionEvent> click, Object tag) {
        var item = new CheckMenuItem(header);
        item.setSelected(checked);
        return insert(items, item, click, tag);
    }
    /** Adds a check item with a parameterless action. */
    public static CheckMenuItem addCheckBoxMenuItem(List<MenuItem> items, String header,
                                                    boolean checked, Runnable action) {
        return addCheckBoxMenuItem(items, header, checked, action, null);
    }
    /** Adds a check item with a parameterless action and user data. */
    public static CheckMenuItem addCheckBoxMenuItem(List<MenuItem> items, String header, boolean checked,
                                                    Runnable action, Object tag) {
        return addCheckBoxMenuItem(items, header, checked, handler(action), tag);
    }

    //  ● Submenu contents
    /** Adds a submenu and returns it for population. */
    public static Menu addMenu(Menu menu, String header) {
        return addMenu(menu.getItems(), header);
    }
    /** Adds a separator. */
    public static SeparatorMenuItem addSeparator(Menu menu) {
        return addSeparator(menu.getItems());
    }
    /** Adds a menu item without an action. */
    public static MenuItem addMenuItem(Menu menu, String header) {
        return addMenuItem(menu.getItems(), header);
    }
    /** Adds a menu item with an action event handler. */
    public static MenuItem addMenuItem(Menu menu, String header, EventHandler<ActionEvent> click) {
        return addMenuItem(menu.getItems(), header, click);
    }
    /** Adds a menu item with an action event handler and user data. */
    public static MenuItem addMenuItem(Menu menu, String header, EventHandler<ActionEvent> click, Object tag) {
        return addMenuItem(menu.getItems(), header, click, tag);
    }
    /** Adds a menu item with a parameterless action. */
    public static MenuItem addMenuItem(Menu menu, String header, Runnable action) {
        return addMenuItem(menu.getItems(), header, action);
    }
    /** Adds a menu item with a parameterless action and user data. */
    public static MenuItem addMenuItem(Menu menu, String header, Runnable action, Object tag) {
        return addMenuItem(menu.getItems(), header, action, tag);
    }
    /** Adds an unchecked item. */
    public static CheckMenuItem addCheckBoxMenuItem(Menu menu, String header) {
        return addCheckBoxMenuItem(menu.getItems(), header);
    }
    /** Adds an unchecked item with a parameterless action. */
    public static CheckMenuItem addCheckBoxMenuItem(Menu menu, String header, Runnable action) {
        return addCheckBoxMenuItem(menu.getItems(), header, action);
    }
    /** Sets the initial selection without firing an action. */
    public static CheckMenuItem addCheckBoxMenuItem(Menu menu, String header, boolean checked) {
        return addCheckBoxMenuItem(menu.getItems(), header, checked);
    }
    /** Adds a check item with an action event handler. */
    public static CheckMenuItem addCheckBoxMenuItem(Menu menu, String header,
                                                    boolean checked, EventHandler<ActionEvent> click) {
        return addCheckBoxMenuItem(menu.getItems(), header, checked, click);
    }
    /** Adds a check item with an action event handler and user data. */
    public static CheckMenuItem addCheckBoxMenuItem(Menu menu, String header, boolean checked,
                                                    EventHandler<ActionEvent> click, Object tag) {
        return addCheckBoxMenuItem(menu.getItems(), header, checked, click, tag);
    }
    /** Adds a check item with a parameterless action. */
    public static CheckMenuItem addCheckBoxMenuItem(Menu menu, String header, boolean checked, Runnable action) {
        return addCheckBoxMenuItem(menu.getItems(), header, checked, action);
    }
    /** Adds a check item with a parameterless action and user data. */
    public static CheckMenuItem addCheckBoxMenuItem(Menu menu, String header, boolean checked,
                                                    Runnable action, Object tag) {
        return addCheckBoxMenuItem(menu.getItems(), header, checked, action, tag);
    }
}
