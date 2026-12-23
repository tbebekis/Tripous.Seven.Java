/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous;

import java.util.Collections;
import java.util.EnumSet;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.TreeMap;
import java.util.concurrent.CompletionStage;
import java.util.function.Function;

/**
 * Stores one host's command bindings by case-insensitive name. Registry operations are synchronized
 * independently of callback execution. Keep names and execution modes stable while registered.
 */
public class CommandRegistry {
    private final Map<String, Command> items = Collections.synchronizedMap(new TreeMap<>(String.CASE_INSENSITIVE_ORDER));

    //  ● Definitions
    /** Builds presentation metadata common to actions and groups. */
    private static CommandDef createDefinition(String name, String title, String icon, EnumSet<CommandPlace> placeIn) {
        var definition = new CommandDef();
        definition.setName(name);
        definition.setTitleKey(title);
        return definition.setImageFileName(icon).setPlaceIn(placeIn);
    }

    //  ● Construction
    /** Creates an empty registry for one host. */
    public CommandRegistry() {
    }

    //  ● Registration
    /** Validates the definition and both handler declarations before registering a unique name. */
    public void register(Command command) {
        Objects.requireNonNull(command, "command");
        var definition = command.definition();
        definition.checkDescriptor();
        String name = definition.name();
        if (definition.isSync() != (command.executeFunc() != null)
                || definition.isAsync() != (command.executeAsyncFunc() != null)) {
            throw new IllegalStateException("Command '" + name + "' declares execution modes that do not match its handlers.");
        }
        if (items.putIfAbsent(name, command) != null) {
            throw new IllegalStateException("Command '" + name + "' is already registered.");
        }
    }

    //  ● Synchronous actions
    /** Binds a parameterless action to an existing synchronous definition. */
    public CommandDef register(CommandDef definition, Runnable action) {
        Objects.requireNonNull(action, "action");
        register(Command.builder(definition).executeFunc((cmd, context) -> {
            action.run();
            return null;
        }).build());
        return definition;
    }
    /** Creates a synchronous command for one placement. */
    public CommandDef register(String name, String title, String icon, CommandPlace placeIn, Runnable action) {
        return register(name, title, icon, EnumSet.of(placeIn), action);
    }
    /** Creates a synchronous command for the supplied placements. */
    public CommandDef register(String name, String title, String icon, EnumSet<CommandPlace> placeIn, Runnable action) {
        return register(createDefinition(name, title, icon, placeIn).setSync(true), action);
    }

    //  ● Asynchronous actions
    /** Passes the current context to an asynchronous action and completes with a null result. */
    public CommandDef register(CommandDef definition, Function<UserContext, CompletionStage<Void>> action) {
        Objects.requireNonNull(action, "action");
        register(Command.builder(definition).executeAsyncFunc((cmd, context) ->
                action.apply(context).thenApply(ignored -> null)).build());
        return definition;
    }
    /** Creates an unrestricted asynchronous command for one placement. */
    public CommandDef register(String name, String title, String icon, CommandPlace placeIn,
                               Function<UserContext, CompletionStage<Void>> action) {
        return register(name, title, icon, EnumSet.of(placeIn), action);
    }
    /** Creates an unrestricted asynchronous command for the supplied placements. */
    public CommandDef register(String name, String title, String icon, EnumSet<CommandPlace> placeIn,
                               Function<UserContext, CompletionStage<Void>> action) {
        return register(name, title, icon, placeIn, action, UserLevel.None);
    }
    /** Creates an asynchronous command for one placement with a required level. */
    public CommandDef register(String name, String title, String icon, CommandPlace placeIn,
                               Function<UserContext, CompletionStage<Void>> action, UserLevel securityLevel) {
        return register(name, title, icon, EnumSet.of(placeIn), action, securityLevel);
    }
    /** Creates an asynchronous command with a required level. */
    public CommandDef register(String name, String title, String icon, EnumSet<CommandPlace> placeIn,
                               Function<UserContext, CompletionStage<Void>> action, UserLevel securityLevel) {
        return register(name, title, icon, placeIn, action, EnumSet.of(securityLevel));
    }
    /** Creates an asynchronous command for one placement requiring all supplied levels. */
    public CommandDef register(String name, String title, String icon, CommandPlace placeIn,
                               Function<UserContext, CompletionStage<Void>> action, EnumSet<UserLevel> securityLevel) {
        return register(name, title, icon, EnumSet.of(placeIn), action, securityLevel);
    }
    /** Creates an asynchronous command requiring all supplied levels. */
    public CommandDef register(String name, String title, String icon, EnumSet<CommandPlace> placeIn,
                               Function<UserContext, CompletionStage<Void>> action, EnumSet<UserLevel> securityLevel) {
        var definition = createDefinition(name, title, icon, placeIn).setAsync(true).setSecurityLevel(securityLevel);
        return register(definition, action);
    }

    //  ● Groups
    /** Creates a group for a single placement using the current user's access. */
    public CommandDef createGroup(String name, String title, CommandPlace placeIn, UserContext context,
                                  CommandDef... definitions) {
        return createGroup(name, title, EnumSet.of(placeIn), context, definitions);
    }
    /**
     * Includes supplied definitions in order when their registered commands grant access.
     * A context is required only when definitions are supplied.
     * The group remains unregistered. Recreate it when the current user changes.
     */
    public CommandDef createGroup(String name, String title, EnumSet<CommandPlace> placeIn, UserContext context,
                                  CommandDef... definitions) {
        var group = createDefinition(name, title, null, placeIn);
        for (var definition : definitions) {
            if (canAccess(definition.name(), context.currentUser())) {
                group.children().add(definition);
            }
        }
        return group;
    }

    //  ● Removal
    /** Removes a named binding and returns whether it existed. */
    public boolean remove(String commandName) {
        if (commandName == null || commandName.isBlank()) {
            throw new IllegalArgumentException("A command name is required.");
        }
        return items.remove(commandName) != null;
    }
    /** Removes all bindings from this host. */
    public void clear() {
        items.clear();
    }

    //  ● Lookup
    /** Returns the matching command or null for a missing or blank name. */
    public Command find(String commandName) {
        return commandName == null || commandName.isBlank() ? null : items.get(commandName);
    }
    /** Returns the matching command or throws if it is absent. */
    public Command get(String commandName) {
        var command = find(commandName);
        if (command == null) {
            throw new NoSuchElementException("Command '" + commandName + "' was not found.");
        }
        return command;
    }

    //  ● Execution
    /** Returns whether the command exists and grants access to the supplied user. */
    public boolean canAccess(String commandName, AppUser user) {
        var command = find(commandName);
        return command != null && command.canAccessUser(user);
    }
    /** Returns whether the command exists and is currently executable. */
    public boolean canExecute(String commandName, UserContext context) {
        var command = find(commandName);
        return command != null && command.canExecute(context);
    }
    /** Executes the named command synchronously with the host's context. */
    public Object execute(String commandName, UserContext context) {
        return get(commandName).execute(context);
    }
    /** Resolves the name immediately and delegates asynchronous execution to the command. */
    public CompletionStage<Object> executeAsync(String commandName, UserContext context) {
        return get(commandName).executeAsync(context);
    }
}
