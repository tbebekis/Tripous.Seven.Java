/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous;

import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.function.BiFunction;
import java.util.function.BiPredicate;

/** Binds a shared command definition to the handlers supplied by one application host. */
public class Command {
    private final CommandDef definition;
    private final BiPredicate<Command, UserContext> canExecuteFunc;
    private final BiFunction<Command, UserContext, Object> executeFunc;
    private final BiFunction<Command, UserContext, CompletionStage<Object>> executeAsyncFunc;

    //  ● Execution checks
    /** Rejects unauthorized calls before invoking any host callback. */
    private void checkAccess(UserContext context) {
        if (!canAccess(context)) {
            throw new SecurityException("Access denied to command '" + definition.name() + "'.");
        }
    }
    /** Evaluates the optional host condition against the current state. */
    private boolean isAvailable(UserContext context) {
        return canExecuteFunc == null || canExecuteFunc.test(this, context);
    }

    //  ● Construction
    /** Creates a command without handlers for checking access to a definition. */
    public Command(CommandDef definition) {
        this(builder(definition));
    }
    /** Captures the current handlers and retains the original definition. */
    private Command(Builder builder) {
        definition = builder.definition;
        canExecuteFunc = builder.canExecuteFunc;
        executeFunc = builder.executeFunc;
        executeAsyncFunc = builder.executeAsyncFunc;
    }
    /** Starts binding host handlers to the supplied definition. */
    public static Builder builder(CommandDef definition) {
        return new Builder(definition);
    }

    //  ● Access
    /** Checks the levels of the supplied user without running the host condition. */
    boolean canAccessUser(AppUser user) {
        return UserLevel.canAccess(user, definition.securityLevel());
    }
    /** Checks the current user's access, treating a missing context as anonymous. */
    public boolean canAccess(UserContext context) {
        return canAccessUser(context == null ? null : context.currentUser());
    }
    /** Checks the declared modes, access and current availability in that order. */
    public boolean canExecute(UserContext context) {
        return definition.canExecute() && canAccess(context) && isAvailable(context);
    }

    //  ● Execution
    /** Checks access and synchronous support, returning null when the host condition is false. */
    public Object execute(UserContext context) {
        checkAccess(context);
        if (!definition.isSync() || executeFunc == null) {
            throw new IllegalStateException("Command '" + definition.name()
                    + "' cannot execute synchronously. Use executeAsync for an asynchronous command.");
        }
        return isAvailable(context) ? executeFunc.apply(this, context) : null;
    }
    /**
     * Prefers the asynchronous handler and otherwise calls execute on the calling thread.
     * Returns a stage with a null result if unavailable or a failed stage on an exception.
     */
    public CompletionStage<Object> executeAsync(UserContext context) {
        try {
            if (!definition.isAsync() || executeAsyncFunc == null) {
                return CompletableFuture.completedFuture(execute(context));
            }
            checkAccess(context);
            if (!isAvailable(context)) {
                return CompletableFuture.completedFuture(null);
            }
            return Objects.requireNonNull(executeAsyncFunc.apply(this, context), "Missing command completion stage");
        } catch (RuntimeException ex) {
            return CompletableFuture.failedFuture(ex);
        }
    }

    //  ● Properties
    /** Returns the live serializable definition. */
    public CommandDef definition() {
        return definition;
    }
    /** Returns the optional availability check. */
    public BiPredicate<Command, UserContext> canExecuteFunc() {
        return canExecuteFunc;
    }
    /** Returns the synchronous handler or null. */
    public BiFunction<Command, UserContext, Object> executeFunc() {
        return executeFunc;
    }
    /** Returns the asynchronous handler or null. */
    public BiFunction<Command, UserContext, CompletionStage<Object>> executeAsyncFunc() {
        return executeAsyncFunc;
    }

    /** Collects host callbacks without changing the execution modes declared by the definition. */
    public static final class Builder {
        private final CommandDef definition;
        private BiPredicate<Command, UserContext> canExecuteFunc;
        private BiFunction<Command, UserContext, Object> executeFunc;
        private BiFunction<Command, UserContext, CompletionStage<Object>> executeAsyncFunc;

        //  ● Construction
        /** Retains the shared descriptor for each command built here. */
        private Builder(CommandDef definition) {
            this.definition = Objects.requireNonNull(definition, "definition");
        }
        /** Builds a command with the current callbacks. */
        public Command build() {
            return new Command(this);
        }

        //  ● Handlers
        /** Sets a short, side-effect-free check that the host can call repeatedly. */
        public Builder canExecuteFunc(BiPredicate<Command, UserContext> value) {
            canExecuteFunc = value;
            return this;
        }
        /** Sets the synchronous handler. */
        public Builder executeFunc(BiFunction<Command, UserContext, Object> value) {
            executeFunc = value;
            return this;
        }
        /** Sets the asynchronous handler, which must return a non-null stage. */
        public Builder executeAsyncFunc(BiFunction<Command, UserContext, CompletionStage<Object>> value) {
            executeAsyncFunc = value;
            return this;
        }
    }
}
