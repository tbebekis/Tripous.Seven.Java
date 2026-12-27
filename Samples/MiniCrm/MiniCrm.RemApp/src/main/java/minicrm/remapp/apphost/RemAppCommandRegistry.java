/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package minicrm.remapp.apphost;

import java.util.List;
import java.util.concurrent.CompletionStage;
import java.util.function.Supplier;

import tripous.CommandDef;
import tripous.CommandPlace;
import tripous.CommandRegistry;
import tripous.UserContext;
import tripous.desktop.fx.FormDef;

/** Binds the remote desktop commands to one authenticated user. */
final class RemAppCommandRegistry {
    private final CommandRegistry commands = new CommandRegistry();
    private final UserContext context;

    //  ● Construction
    /** Keeps command checks independent of global application state. */
    RemAppCommandRegistry(UserContext context) {
        this.context = context;
    }

    //  ● Registration
    /** Binds a synchronous desktop action. */
    void registerLocal(CommandDef definition, Runnable action) {
        commands.register(definition, action);
    }
    /** Supports asynchronous desktop actions including opening the application folder. */
    void registerLocal(CommandDef definition, Supplier<CompletionStage<Void>> action) {
        commands.register(definition.setSync(false).setAsync(true), user -> action.get());
    }
    /** Creates a tree command for a form delivered by the server. */
    CommandDef registerForm(FormDef form, AppHostForms forms) {
        var definition = form.createShowCommand("book_open.png").setPlaceIn(CommandPlace.TreeView);
        definition.setGroup(form.group() == null || form.group().isBlank() ? "CRM" : form.group());
        registerLocal(definition, () -> forms.open(form.name()));
        return definition;
    }
    /** Creates a sidebar group in declaration order. */
    CommandDef createGroup(String name, List<CommandDef> children) {
        return commands.createGroup(name, name, CommandPlace.TreeView, context, children.toArray(CommandDef[]::new));
    }

    //  ● Execution
    /** Checks access and availability for both navigation surfaces. */
    boolean canExecute(String name) {
        return commands.canExecute(name, context);
    }
    /** Dispatches a command using the same account that built the navigation. */
    CompletionStage<Object> executeAsync(String name) {
        return commands.executeAsync(name, context);
    }
}
