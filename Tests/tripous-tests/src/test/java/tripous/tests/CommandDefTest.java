/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.tests;

import org.junit.jupiter.api.Test;
import tripous.CommandDef;
import tripous.CommandDisplayMode;
import tripous.CommandPlace;
import tripous.Json;
import tripous.UserLevel;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises command metadata independently of host handlers. */
class CommandDefTest {
    //  ● Definitions
    /** A group needs no execution mode. Either mode or both make an action executable. */
    @Test
    void modesAndDefaults() {
        var def = new CommandDef();
        assertThrows(IllegalStateException.class, def::checkDescriptor);
        def.setName("Sales");
        def.checkDescriptor();
        assertEquals(CommandDisplayMode.TabPage, def.displayMode());
        assertTrue(def.placeIn().isEmpty());
        assertEquals(UserLevel.None, def.securityLevel());
        assertFalse(def.isToggle());
        for (int mask = 0; mask < 4; mask++) {
            def.setSync((mask & 1) != 0).setAsync((mask & 2) != 0);
            assertEquals(mask != 0, def.canExecute());
        }
    }
    /** A broken grandchild invalidates its group. */
    @Test
    void checksWholeTree() {
        var root = new CommandDef();
        root.setName("Root");
        var group = root.children().findOrAdd("Sales");
        var child = group.children().findOrAdd("Order");
        root.checkDescriptor();
        assertSame(child, root.children().get("sales").children().get("ORDER"));
        child.setName(" ");
        assertThrows(IllegalStateException.class, root::checkDescriptor);
    }
    /** Assign and clone copy nested definitions and clear restores construction defaults. */
    @Test
    void copiesAndClears() {
        var def = new CommandDef().setPage("Home").setPlaceIn(CommandPlace.Menu);
        def.setName("Sales");
        var child = def.children().findOrAdd("Order").setSync(true);
        var target = new CommandDef().setGroup("Old");
        target.children().findOrAdd("Old");
        target.assign(def);
        for (var copy : List.of(target, def.clone())) {
            assertNull(copy.group());
            assertEquals("Home", copy.page());
            assertEquals(1, copy.children().size());
            copy.children().get("Order").setSync(false);
            assertTrue(child.isSync());
            copy.clear();
            assertTrue(copy.children().isEmpty());
            assertTrue(copy.placeIn().isEmpty());
            assertNull(copy.page());
        }
    }

    //  ● Flags
    /** Checks all combinations and the fixed C# bit assignments. */
    @Test
    void placementMasks() {
        assertEquals(1, CommandPlace.Menu.value());
        assertEquals(2, CommandPlace.ToolBar.value());
        assertEquals(4, CommandPlace.TreeView.value());
        for (int mask = 0; mask < 8; mask++) {
            var places = CommandPlace.fromMask(mask);
            assertFalse(places.contains(CommandPlace.None));
            assertEquals(mask, CommandPlace.toMask(places));
        }
        assertThrows(IllegalArgumentException.class, () -> CommandPlace.fromMask(9));
    }
    /** Flag sets cannot be mutated through aliases and unchanged values do not notify. */
    @Test
    void changesAndCopies() {
        var def = new CommandDef();
        var changes = new ArrayList<String>();
        def.addPropertyChangedListener(event -> changes.add(event.propertyName()));
        var places = EnumSet.of(CommandPlace.None, CommandPlace.TreeView);
        def.setPlaceIn(places).setSecurityLevel(UserLevel.Admin).setToggle(true);
        places.clear();
        def.placeIn().clear();
        assertEquals(EnumSet.of(CommandPlace.TreeView), def.placeIn());
        assertEquals(UserLevel.Admin, def.securityLevel());
        def.setPlaceIn(CommandPlace.TreeView).setSecurityLevel(UserLevel.Admin).setToggle(true);
        assertEquals(List.of("placeIn", "securityLevel", "isToggle"), changes);
    }

    //  ● JSON
    /** Rejects the legacy C# combination and round-trips the tree with a single level. */
    @Test
    void definitionRoundTrips() throws IOException {
        String text;
        try (var stream = getClass().getResourceAsStream("/csharp/command-def.json")) {
            assertNotNull(stream);
            text = new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        }
        assertThrows(RuntimeException.class, () -> Json.deserialize(text, CommandDef.class));
        String valid = text.replace("Admin, Service", "Admin");
        var def = Json.deserialize(valid, CommandDef.class);
        def.checkDescriptor();
        assertFalse(def.canExecute());
        assertEquals("Main", def.page());
        assertEquals(EnumSet.of(CommandPlace.Menu, CommandPlace.TreeView), def.placeIn());
        var child = def.children().get("Sales.Order.Open");
        assertTrue(child.isSync() && child.isAsync() && child.isToggle());
        assertEquals(CommandDisplayMode.Dialog, child.displayMode());
        assertEquals("order.png", child.imageFileName());
        assertEquals("SalesOrder", child.form());
        assertEquals("Orders", child.group());
        assertEquals(UserLevel.Admin, child.securityLevel());
        assertEquals(Json.deserialize(valid, Map.class), Json.deserialize(Json.serialize(def), Map.class));
    }
    /** Explicit null cannot remove an access requirement or placement, even on a child. */
    @Test
    void rejectsNullFlags() {
        for (String name : List.of("SecurityLevel", "PlaceIn")) {
            String text = "{\"Name\":\"Open\",\"" + name + "\":null}";
            assertThrows(RuntimeException.class, () -> Json.deserialize(text, CommandDef.class));
            String group = "{\"Name\":\"Sales\",\"Children\":[" + text + "]}";
            assertThrows(RuntimeException.class, () -> Json.deserialize(group, CommandDef.class));
        }
    }
    /** Rejects null before any existing values can be reset, including an omitted security level. */
    @Test
    void rejectsNullBeforePopulation() {
        for (String name : List.of("SecurityLevel", "PlaceIn")) {
            var def = new CommandDef().setSecurityLevel(UserLevel.Admin).setPlaceIn(CommandPlace.Menu);
            def.setName("Original");
            String text = "{\"Name\":\"Open\",\"DisplayMode\":\"Dialog\",\"" + name + "\":null}";
            assertThrows(RuntimeException.class, () -> Json.populateObject(def, text));
            assertEquals("Original", def.name());
            assertEquals(UserLevel.Admin, def.securityLevel());
            assertEquals(EnumSet.of(CommandPlace.Menu), def.placeIn());
            assertEquals(CommandDisplayMode.TabPage, def.displayMode());
        }
    }
    /** Omitted flags default to None on both creation and replacement. */
    @Test
    void omittedFlagsUseDefaults() {
        String text = "{\"Name\":\"Open\"}";
        var existing = new CommandDef().setDisplayMode(CommandDisplayMode.Dialog)
                .setSecurityLevel(UserLevel.Admin).setPlaceIn(CommandPlace.Menu);
        Json.populateObject(existing, text);
        for (var def : List.of(existing, Json.deserialize(text, CommandDef.class))) {
            def.checkDescriptor();
            assertEquals(UserLevel.None, def.securityLevel());
            assertTrue(def.placeIn().isEmpty());
            assertEquals(CommandDisplayMode.TabPage, def.displayMode());
        }
    }
    /** Rejects unknown names without partially applying a flag list. */
    @Test
    void rejectsUnknownFlags() {
        var def = new CommandDef().setPlaceIn(CommandPlace.Menu).setSecurityLevel(UserLevel.Admin);
        assertThrows(IllegalArgumentException.class, () -> def.setJsonPlaceIn("ToolBar, Unknown"));
        assertThrows(RuntimeException.class, () -> Json.populateObject(def, "{\"SecurityLevel\":\"User, Unknown\"}"));
        assertEquals("Menu", def.jsonPlaceIn());
        assertEquals(UserLevel.Admin, def.securityLevel());
    }
}
