/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package minierp.lib;

import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;
import tripous.*;

import static org.junit.jupiter.api.Assertions.*;

/** Checks the two command catalogs before a host attaches its handlers. */
class MiniErpCommandsTest {
    //  ● Commands
    /** Verifies toolbar order, navigation, permissions and execution mode for both hosts. */
    @Test
    void catalogs() {
        var order = List.of("ShowAppFolder", "ApplicationSettings", "ChangePassword", "ToggleLog", "ClearLog",
                "ToggleCommands", "LogSql", "Logout", "StringResources", "ConnectionInfo");
        var targets = Map.of("ApplicationSettings", "ApplicationSettingsDialog", "ChangePassword", "ChangePasswordDialog",
                "StringResources", "StringResources", "ConnectionInfo", "ConnectionInfoDialog");
        for (boolean desktop : List.of(false, true)) {
            var commands = MiniErpCommands.create(desktop);
            commands.checkDescriptors();
            assertEquals(desktop ? order : order.subList(1, order.size()), commands.stream().map(CommandDef::name).toList());
            assertEquals(desktop ? "Exit" : "Logout", commands.get("Logout").titleKey());
            for (var command : commands) {
                String name = command.name();
                var places = switch (name) {
                    case "ShowAppFolder", "ApplicationSettings", "Logout" -> EnumSet.of(CommandPlace.TreeView, CommandPlace.ToolBar);
                    case "ChangePassword", "StringResources", "ConnectionInfo" -> EnumSet.of(CommandPlace.TreeView);
                    default -> EnumSet.of(CommandPlace.ToolBar);
                };
                boolean admin = Set.of("LogSql", "StringResources", "ConnectionInfo").contains(name);
                boolean system = Set.of("ApplicationSettings", "StringResources", "ConnectionInfo").contains(name);
                boolean dialog = Set.of("ApplicationSettings", "ChangePassword", "ConnectionInfo").contains(name);
                boolean toggle = name.equals("LogSql");
                assertEquals(places, command.placeIn(), name);
                assertEquals(admin ? UserLevel.Admin : UserLevel.None, command.securityLevel(), name);
                assertEquals(system ? "System" : "General", command.group(), name);
                assertEquals(targets.get(name), command.form(), name);
                assertEquals(dialog ? CommandDisplayMode.Dialog : CommandDisplayMode.TabPage, command.displayMode(), name);
                assertEquals(toggle, command.isToggle(), name);
                assertEquals(dialog || toggle, command.isAsync(), name);
                assertEquals(!command.isAsync(), command.isSync(), name);
                assertFalse(command.imageFileName().isBlank(), name);
            }
        }
    }
    /** A host may customize its own definitions without affecting other sessions. */
    @Test
    void independentSessions() {
        var first = MiniErpCommands.create();
        var second = MiniErpCommands.create();
        assertEquals(9, first.size());
        first.get("Logout").setTitleKey("Custom");
        first.clear();
        assertEquals(9, second.size());
        assertEquals("Logout", second.get("Logout").titleKey());
    }
}
