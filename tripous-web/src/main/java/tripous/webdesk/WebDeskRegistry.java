/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.webdesk;

import tripous.AppUser;
import tripous.CommandDef;
import tripous.CommandPlace;
import tripous.DefList;
import tripous.Strings;
import tripous.UserLevel;
import tripous.data.DataRegistry;

/** Application-wide WebDesk definitions populated during host startup. */
public final class WebDeskRegistry {
    private static final DefList<WebFormDef> forms = new DefList<>(WebFormDef.class);
    private static final DefList<CommandDef> commands = new DefList<>(CommandDef.class);

    //  ● Construction
    /** Prevents instantiation. */
    private WebDeskRegistry() {
    }

    //  ● Forms
    /** Registers a data form with the default presentation. */
    public static WebFormDef addForm(String name) {
        return addForm(name, null);
    }
    /** Registers a data form with a title key. */
    public static WebFormDef addForm(String name, String titleKey) {
        return addForm(name, titleKey, null, null, null, null, false, UserLevel.None);
    }
    /** Registers a form and defers reference checks until the host has registered all modules. */
    public static WebFormDef addForm(String name, String titleKey, String module, String viewName,
                                     String itemViewName, String group, boolean isReadOnly, UserLevel securityLevel) {
        if (Strings.isBlank(name)) {
            throw new IllegalArgumentException("A web form name is required.");
        }
        var form = new WebFormDef();
        form.setName(name);
        form.setTitleKey(titleKey);
        form.setModule(module).setViewName(viewName).setItemViewName(itemViewName)
                .setGroup(group).setReadOnly(isReadOnly).setSecurityLevel(securityLevel);
        forms.add(form);
        return form;
    }
    /** Returns the matching form or null if not registered. */
    public static WebFormDef findForm(String name) {
        return forms.find(name);
    }
    /** Returns the matching form or throws if not registered. */
    public static WebFormDef getForm(String name) {
        return forms.get(name);
    }

    /** Applies the same form and module checks to navigation, lists and direct requests. */
    static boolean canAccessForm(WebFormDef form, AppUser user) {
        if (form == null || !form.canAccess(user)) {
            return false;
        }
        if (Strings.isBlank(form.module())) {
            return true;
        }
        var module = DataRegistry.modules().find(form.module());
        return module != null && module.canAccess(user);
    }

    //  ● Commands
    /** Adds a tree command for each form without an existing command targeting it. */
    public static void addFormCommands() {
        for (var form : forms) {
            if (commands.stream().anyMatch(command -> form.name().equalsIgnoreCase(command.form()))) {
                continue;
            }
            var command = new CommandDef();
            command.setName(form.name());
            command.setTitleKey(form.titleKey());
            command.setForm(form.name()).setGroup(form.group()).setPlaceIn(CommandPlace.TreeView)
                    .setSecurityLevel(form.securityLevel()).setAsync(true).setDisplayMode(form.defaultDisplayMode());
            commands.add(command);
        }
    }
    /** Validates command descriptors and verifies their named form targets. */
    public static void checkCommands() {
        commands.checkDescriptors();
        for (var command : commands) {
            if (!Strings.isBlank(command.form()) && findForm(command.form()) == null) {
                throw new IllegalStateException("Web command '" + command.name()
                        + "' refers to an unregistered web form '" + command.form() + "'.");
            }
        }
    }

    //  ● Definitions
    /** Returns the registered forms in declaration order. */
    public static DefList<WebFormDef> forms() {
        return forms;
    }
    /** Returns the registered commands in navigation order. */
    public static DefList<CommandDef> commands() {
        return commands;
    }
}
