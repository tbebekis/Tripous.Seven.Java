/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.tests;

import org.junit.jupiter.api.Test;
import tripous.AppUser;
import tripous.Command;
import tripous.CommandDef;
import tripous.UserContext;
import tripous.UserLevel;
import tripous.data.ModuleDef;

import java.util.EnumSet;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

/** Tests command access, host callbacks and execution through the public API. */
class CommandTest {
    //  ● Test data
    /** Creates a named definition with both modes enabled. */
    private static CommandDef definition() {
        var def = new CommandDef().setSync(true).setAsync(true);
        def.setName("Sales.Open");
        return def;
    }
    /** Returns the original exception from a failed stage. */
    private static Throwable failure(CompletionStage<Object> stage) {
        return assertThrows(CompletionException.class, () -> stage.toCompletableFuture().join()).getCause();
    }

    //  ● Access
    /** Commands and modules agree for every combination of assigned and required levels. */
    @Test
    void allLevels() {
        var command = new Command(definition());
        var module = new ModuleDef();
        int all = UserLevel.toMask(EnumSet.allOf(UserLevel.class));
        for (int assigned = all; ; assigned = (assigned - 1) & all) {
            var user = AppUser.builder().userLevel(UserLevel.fromMask(assigned)).build();
            var context = new UserContext(user);
            int effective = assigned;
            if ((effective & UserLevel.Admin.value()) != 0) {
                effective |= UserLevel.User.value();
            }
            if ((effective & UserLevel.User.value()) != 0) {
                effective |= UserLevel.Guest.value();
            }
            for (int required = all; ; required = (required - 1) & all) {
                boolean expected = user.isGod() || (effective & required) == required;
                var levels = UserLevel.fromMask(required);
                command.definition().setSecurityLevel(levels);
                module.setSecurityLevel(levels);
                assertEquals(expected, command.canAccess(context));
                assertEquals(expected, module.canAccess(user));
                if (required == 0) {
                    break;
                }
            }
            assertEquals(assigned, UserLevel.toMask(user.userLevel()));
            if (assigned == 0) {
                break;
            }
        }
    }
    /** None is a zero flag and anonymous users have no assigned roles. */
    @Test
    void anonymousAccess() {
        assertTrue(UserLevel.canAccess(null, EnumSet.of(UserLevel.None)));
        assertFalse(UserLevel.canAccess(null, EnumSet.of(UserLevel.None, UserLevel.Guest)));
        var def = definition();
        var command = new Command(def);
        assertTrue(command.canAccess(null));
        assertTrue(command.canExecute(null));
        assertThrows(IllegalStateException.class, () -> command.execute(null));
        assertInstanceOf(IllegalStateException.class, failure(command.executeAsync(null)));
        def.setSecurityLevel(UserLevel.Guest);
        assertFalse(command.canAccess(new UserContext(null)));
        assertThrows(SecurityException.class, () -> command.execute(null));
    }
    /** Denial precedes every callback, including on a later change to the live definition. */
    @Test
    void checksAccessBeforeCallbacks() {
        var context = new UserContext(AppUser.builder().userLevel(EnumSet.of(UserLevel.User)).build());
        var checks = new AtomicInteger();
        var command = Command.builder(definition())
                .canExecuteFunc((cmd, ctx) -> checks.incrementAndGet() > 0)
                .executeFunc((cmd, ctx) -> fail())
                .executeAsyncFunc((cmd, ctx) -> fail()).build();
        assertTrue(command.canExecute(context));
        command.definition().setSecurityLevel(UserLevel.Admin);
        assertFalse(command.canExecute(context));
        assertThrows(SecurityException.class, () -> command.execute(context));
        assertInstanceOf(SecurityException.class, failure(command.executeAsync(context)));
        assertEquals(1, checks.get());
    }

    //  ● Dispatch
    /** Both modes receive the original context and the asynchronous result may arrive later. */
    @Test
    void dispatchesBothModes() {
        var pending = new CompletableFuture<Object>();
        var context = new UserContext(AppUser.builder().build());
        var command = Command.builder(definition())
                .executeFunc((cmd, ctx) -> ctx)
                .executeAsyncFunc((cmd, ctx) -> {
                    assertSame(context, ctx);
                    return pending;
                }).build();
        assertSame(context, command.execute(context));
        var result = command.executeAsync(context).toCompletableFuture();
        assertFalse(result.isDone());
        pending.complete(context.currentUser());
        assertSame(context.currentUser(), result.join());
    }
    /** Reusing a builder preserves earlier bindings and the sync fallback stays on the caller thread. */
    @Test
    void independentHosts() {
        var def = definition().setAsync(false);
        var builder = Command.builder(def);
        var first = builder.executeFunc((cmd, ctx) -> Thread.currentThread()).build();
        var second = builder.executeFunc((cmd, ctx) -> cmd).build();
        assertSame(def, first.definition());
        assertSame(Thread.currentThread(), first.executeAsync(null).toCompletableFuture().join());
        assertSame(second, second.execute(null));
    }
    /** An async-only command cannot run synchronously. */
    @Test
    void asyncOnly() {
        var command = Command.builder(definition().setSync(false))
                .executeAsyncFunc((cmd, ctx) -> CompletableFuture.completedFuture(cmd)).build();
        assertThrows(IllegalStateException.class, () -> command.execute(null));
        assertSame(command, command.executeAsync(null).toCompletableFuture().join());
    }
    /** An earlier availability check never substitutes for the check at execution time. */
    @Test
    void checksAvailabilityAgain() {
        var enabled = new AtomicBoolean(true);
        var command = Command.builder(definition())
                .canExecuteFunc((cmd, ctx) -> enabled.get())
                .executeFunc((cmd, ctx) -> fail())
                .executeAsyncFunc((cmd, ctx) -> fail()).build();
        assertTrue(command.canExecute(null));
        enabled.set(false);
        assertNull(command.execute(null));
        assertNull(command.executeAsync(null).toCompletableFuture().join());
        enabled.set(true);
        command.definition().setSync(false).setAsync(false);
        assertFalse(command.canExecute(null));
    }
    /** Immediate and deferred handler failures retain their original exceptions. */
    @Test
    void propagatesFailures() {
        var error = new IllegalArgumentException("Invalid order");
        var builder = Command.builder(definition())
                .executeFunc((cmd, ctx) -> { throw error; })
                .executeAsyncFunc((cmd, ctx) -> { throw error; });
        var command = builder.build();
        assertSame(error, assertThrows(IllegalArgumentException.class, () -> command.execute(null)));
        assertSame(error, failure(command.executeAsync(null)));
        var deferred = builder.executeAsyncFunc((cmd, ctx) -> CompletableFuture.failedFuture(error)).build();
        assertSame(error, failure(deferred.executeAsync(null)));
        command.definition().setAsync(false);
        assertSame(error, failure(command.executeAsync(null)));
    }
}
