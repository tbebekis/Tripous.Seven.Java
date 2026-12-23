/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.tests.fx;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import javafx.scene.control.ContextMenu;
import org.junit.jupiter.api.Test;
import tripous.AppUser;
import tripous.CommandPlace;
import tripous.CommandRegistry;
import tripous.UserContext;
import tripous.UserLevel;
import tripous.desktop.fx.CommandRegistryExtensions;
import tripous.desktop.fx.FormDef;
import tripous.desktop.fx.MenuExtensions;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises desktop menu construction and form command registration. */
class DesktopExtensionsTest extends FxTest {
    //  ● Menus
    /** Preserves order, action sources and user data across nested menus. */
    @Test
    void createsNestedMenus() throws Exception {
        onFx(() -> {
            var menu = new ContextMenu();
            var items = menu.getItems();
            var events = new ArrayList<Object>();
            var tag = new Object();
            var open = MenuExtensions.addMenuItem(items, "Open", event -> events.add(event.getSource()), tag);
            var separator = MenuExtensions.addSeparator(items);
            var more = MenuExtensions.addMenu(items, "More");
            var tools = MenuExtensions.addMenu(more, "Tools");
            var save = MenuExtensions.addMenuItem(tools, "Save", () -> events.add("saved"), tag);
            var split = MenuExtensions.addSeparator(tools);
            var other = MenuExtensions.addMenuItem(tools, "Other");
            assertEquals(List.of(open, separator, more), items);
            assertEquals(List.of(tools), more.getItems());
            assertEquals(List.of(save, split, other), tools.getItems());
            assertEquals("Open", open.getText());
            assertSame(tag, open.getUserData());
            assertSame(tag, save.getUserData());
            assertTrue(events.isEmpty());
            open.fire();
            save.fire();
            other.fire();
            assertEquals(List.of(open, "saved"), events);
            return null;
        });
    }
    /** Changing selection alone must not invoke a click handler. */
    @Test
    void separatesCheckStateFromActions() throws Exception {
        onFx(() -> {
            var items = new ContextMenu().getItems();
            var count = new AtomicInteger();
            var tag = new Object();
            var visible = MenuExtensions.addCheckBoxMenuItem(items, "Visible", true,
                    event -> count.incrementAndGet(), tag);
            var view = MenuExtensions.addMenu(items, "View");
            var pinned = MenuExtensions.addCheckBoxMenuItem(view, "Pinned", count::incrementAndGet);
            assertTrue(visible.isSelected());
            assertSame(tag, visible.getUserData());
            assertFalse(pinned.isSelected());
            visible.setSelected(false);
            assertEquals(0, count.get());
            visible.fire();
            pinned.fire();
            assertEquals(2, count.get());
            return null;
        });
    }

    //  ● Commands
    /** Uses the form's security level and returns the registered definition and handler result. */
    @Test
    void registersSynchronousShowCommand() {
        var registry = new CommandRegistry();
        var form = new FormDef();
        form.setName("Sales");
        form.setTitleKey("Sales form");
        String originalTitle = form.titleKey();
        form.setSecurityLevel(UserLevel.Admin);
        var admin = new UserContext(AppUser.builder().userLevel(UserLevel.Admin).build());
        var user = new UserContext(AppUser.builder().userLevel(UserLevel.User).build());
        var places = EnumSet.of(CommandPlace.Menu, CommandPlace.ToolBar);
        var definition = CommandRegistryExtensions.registerDataFormCommand(registry, form, "Open sales",
                "folder.png", places, (command, context) -> {
                    assertSame(admin, context);
                    return command;
                });
        var registered = registry.get("sales");
        assertSame(definition, registered.definition());
        assertEquals("Sales", definition.form());
        assertEquals("Open sales", definition.titleKey());
        assertEquals(originalTitle, form.titleKey());
        assertEquals("folder.png", definition.imageFileName());
        assertEquals(places, definition.placeIn());
        assertTrue(definition.isSync());
        assertFalse(definition.isAsync());
        assertThrows(SecurityException.class, () -> registry.execute("Sales", user));
        assertSame(registered, registry.execute("Sales", admin));
    }
    /** Retains the registry's duplicate protection for single placements. */
    @Test
    void rejectsDuplicateFormCommands() {
        var registry = new CommandRegistry();
        var form = new FormDef();
        form.setName("Customers");
        var first = CommandRegistryExtensions.registerDataFormCommand(registry, form, "Customers",
                null, CommandPlace.TreeView, (command, context) -> form);
        assertEquals(EnumSet.of(CommandPlace.TreeView), first.placeIn());
        assertThrows(IllegalStateException.class, () -> CommandRegistryExtensions.registerDataFormCommand(
                registry, form, "Duplicate", null, CommandPlace.Menu, (command, context) -> null));
        assertSame(first, registry.get("Customers").definition());
    }
}
