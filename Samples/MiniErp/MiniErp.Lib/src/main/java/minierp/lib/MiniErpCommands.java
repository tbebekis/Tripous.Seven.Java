/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package minierp.lib;

import java.util.EnumSet;

import tripous.*;

/** Builds independent command definitions for each application session. */
public final class MiniErpCommands {
    //  ● Commands
    /** Creates a general command with an explicit execution mode. */
    private static CommandDef command(String name, String title, String icon, EnumSet<CommandPlace> places, boolean async) {
        var command = new CommandDef();
        command.setName(name);
        command.setTitleKey(title);
        return command.setImageFileName(icon).setPlaceIn(places).setGroup("General").setSecurityLevel(UserLevel.None)
                .setAsync(async).setSync(!async).setDisplayMode(CommandDisplayMode.TabPage);
    }

    //  ● Construction
    /** Prevents instantiation. */
    private MiniErpCommands() {
    }

    //  ● Registration
    /** Returns the web command set. */
    public static DefList<CommandDef> create() {
        return create(false);
    }
    /** Includes the local application folder only for desktop hosts. */
    public static DefList<CommandDef> create(boolean desktop) {
        var both = EnumSet.of(CommandPlace.TreeView, CommandPlace.ToolBar);
        var tree = EnumSet.of(CommandPlace.TreeView);
        var bar = EnumSet.of(CommandPlace.ToolBar);
        var result = new DefList<>(CommandDef.class);
        if (desktop) {
            result.add(command("ShowAppFolder", "Show App Folder", "folder.png", both, false));
        }
        result.add(command("ApplicationSettings", "Application Settings", "setting_tools.png", both, true)
                .setGroup("System").setForm("ApplicationSettingsDialog").setDisplayMode(CommandDisplayMode.Dialog));
        result.add(command("ChangePassword", "Change Password", "change_password.png", tree, true)
                .setForm("ChangePasswordDialog").setDisplayMode(CommandDisplayMode.Dialog));
        result.add(command("ToggleLog", "Log", "file_extension_log.png", bar, false));
        result.add(command("ClearLog", "Clear Log", "draw_eraser.png", bar, false));
        result.add(command("ToggleCommands", "Commands", "layout_sidebar.png", bar, false));
        result.add(command("LogSql", "Log SQL", "file_extension_log.png", bar, true)
                .setSecurityLevel(UserLevel.Admin).setToggle(true));
        result.add(command("Logout", desktop ? "Exit" : "Logout", "door_out.png", both, false));
        result.add(command("StringResources", "String Resources", "language.png", tree, false)
                .setGroup("System").setSecurityLevel(UserLevel.Admin).setForm("StringResources"));
        result.add(command("ConnectionInfo", "Connection Info", "database_edit.png", tree, true)
                .setGroup("System").setSecurityLevel(UserLevel.Admin).setForm("ConnectionInfoDialog")
                .setDisplayMode(CommandDisplayMode.Dialog));
        return result;
    }
}
