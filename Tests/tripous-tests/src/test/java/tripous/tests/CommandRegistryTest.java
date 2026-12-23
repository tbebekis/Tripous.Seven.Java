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
import tripous.CommandPlace;
import tripous.CommandRegistry;
import tripous.UserContext;
import tripous.UserLevel;

import java.util.EnumSet;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises command registration, grouping and dispatch across hosts. */
class CommandRegistryTest {
    //  ● Test data
    /** Creates a named definition without handlers. */
    private static CommandDef definition(String name) {
        var def = new CommandDef();
        def.setName(name);
        return def;
    }
    /** Creates a context for the given levels. */
    private static UserContext context(UserLevel first, UserLevel... others) {
        return new UserContext(AppUser.builder().userLevel(EnumSet.of(first, others)).build());
    }

    //  ● Registration
    /** Rejects each execution mode mismatch and accepts all matching pairs, including groups. */
    @Test
    void validatesModes() {
        for (int modes = 0; modes < 4; modes++) {
            for (int handlers = 0; handlers < 4; handlers++) {
                var registry = new CommandRegistry();
                var def = definition("Open").setSync((modes & 1) != 0).setAsync((modes & 2) != 0);
                var builder = Command.builder(def);
                if ((handlers & 1) != 0) {
                    builder.executeFunc((cmd, ctx) -> cmd);
                }
                if ((handlers & 2) != 0) {
                    builder.executeAsyncFunc((cmd, ctx) -> CompletableFuture.completedFuture(cmd));
                }
                var command = builder.build();
                if (modes == handlers) {
                    registry.register(command);
                    assertSame(command, registry.get("OPEN"));
                } else {
                    assertThrows(IllegalStateException.class, () -> registry.register(command));
                    assertNull(registry.find("Open"));
                }
            }
        }
    }
    /** Invalid children and duplicate names leave earlier registrations intact. */
    @Test
    void validatesTreeAndNames() {
        var registry = new CommandRegistry();
        var group = definition("Reports");
        group.children().findOrAdd("Daily").setName(" ");
        assertThrows(IllegalStateException.class, () -> registry.register(new Command(group)));
        assertNull(registry.find("reports"));
        var original = registry.register("Reports", "Reports", null, CommandPlace.Menu, () -> {});
        assertThrows(IllegalStateException.class, () -> registry.register(new Command(definition("REPORTS"))));
        assertSame(original, registry.get("reports").definition());
        assertEquals("Reports", original.name());
    }
    /** Missing names fail lookup before either execution path starts. */
    @Test
    void missingNamesAndRemoval() {
        var registry = new CommandRegistry();
        assertNull(registry.find(null));
        assertNull(registry.find(" "));
        assertFalse(registry.canAccess("missing", null));
        assertFalse(registry.canExecute("missing", null));
        assertThrows(NoSuchElementException.class, () -> registry.get("missing"));
        assertThrows(NoSuchElementException.class, () -> registry.execute("missing", null));
        assertThrows(NoSuchElementException.class, () -> registry.executeAsync("missing", null));
        assertThrows(IllegalArgumentException.class, () -> registry.remove(" "));
        registry.register(new Command(definition("Group")));
        assertTrue(registry.remove("GROUP"));
        assertFalse(registry.remove("Group"));
        registry.register(new Command(definition("Group")));
        registry.clear();
        assertNull(registry.find("group"));
    }

    //  ● Execution
    /** Checks access before any host callback and passes the original context to each mode. */
    @Test
    void dispatchesWithHostContext() {
        var registry = new CommandRegistry();
        var admin = context(UserLevel.Admin);
        var user = context(UserLevel.User);
        var checks = new AtomicInteger();
        var def = definition("Edit").setSync(true).setAsync(true).setSecurityLevel(UserLevel.Admin);
        registry.register(Command.builder(def).canExecuteFunc((cmd, ctx) -> {
            checks.incrementAndGet();
            return ctx == admin;
        }).executeFunc((cmd, ctx) -> ctx)
                .executeAsyncFunc((cmd, ctx) -> CompletableFuture.completedFuture(ctx.currentUser())).build());
        assertTrue(registry.canAccess("EDIT", admin.currentUser()));
        assertFalse(registry.canAccess("Edit", null));
        assertThrows(SecurityException.class, () -> registry.execute("Edit", user));
        var denied = registry.executeAsync("Edit", user);
        assertInstanceOf(SecurityException.class,
                assertThrows(CompletionException.class, () -> denied.toCompletableFuture().join()).getCause());
        assertEquals(0, checks.get());
        assertSame(admin, registry.execute("edit", admin));
        assertSame(admin.currentUser(), registry.executeAsync("Edit", admin).toCompletableFuture().join());
        assertEquals(2, checks.get());
    }
    /** Two hosts share metadata while independently binding and removing actions. */
    @Test
    void independentHosts() {
        var desktop = new CommandRegistry();
        var web = new CommandRegistry();
        var def = definition("Log").setSync(true).setForm("SysLog").setPage("SystemLog");
        var opened = new AtomicReference<String>();
        assertSame(def, desktop.register(def, () -> opened.set(def.form())));
        web.register(def, () -> opened.set(def.page()));
        assertNull(desktop.executeAsync("Log", null).toCompletableFuture().join());
        assertEquals("SysLog", opened.get());
        assertTrue(desktop.remove("Log"));
        assertFalse(desktop.canExecute("Log", null));
        assertTrue(web.canExecute("Log", null));
        assertNull(web.execute("Log", null));
        assertEquals("SystemLog", opened.get());
    }
    /** Convenience actions preserve metadata, access requirements and pending stage completion. */
    @Test
    void asynchronousActions() {
        var registry = new CommandRegistry();
        var places = EnumSet.of(CommandPlace.Menu, CommandPlace.TreeView);
        var admin = context(UserLevel.Admin, UserLevel.Service);
        var pending = new CompletableFuture<Void>();
        var def = registry.register("Refresh", "Reload", "load.png", places, ctx -> {
            assertSame(admin, ctx);
            return pending;
        }, EnumSet.of(UserLevel.Admin, UserLevel.Service));
        assertEquals("Reload", def.titleKey());
        assertEquals("load.png", def.imageFileName());
        assertEquals(places, def.placeIn());
        assertFalse(registry.canAccess("Refresh", context(UserLevel.Admin).currentUser()));
        assertThrows(IllegalStateException.class, () -> registry.execute("Refresh", admin));
        var result = registry.executeAsync("Refresh", admin).toCompletableFuture();
        assertFalse(result.isDone());
        pending.complete(null);
        assertNull(result.join());
        var failed = new IllegalArgumentException("Invalid action");
        registry.register("Other", "Other", null, CommandPlace.Menu, ctx -> CompletableFuture.failedFuture(failed));
        var stage = registry.executeAsync("Other", null);
        assertSame(failed, assertThrows(CompletionException.class, () -> stage.toCompletableFuture().join()).getCause());
    }

    //  ● Groups
    /** An empty group needs no user context. Filtering any supplied definition still requires one. */
    @Test
    void emptyGroupWithoutContext() {
        var registry = new CommandRegistry();
        var group = registry.createGroup("Main", "Actions", CommandPlace.Menu, null);
        assertEquals("Main", group.name());
        assertEquals("Actions", group.titleKey());
        assertEquals(EnumSet.of(CommandPlace.Menu), group.placeIn());
        assertTrue(group.children().isEmpty());
        assertNull(registry.find("Main"));
        assertThrows(NullPointerException.class, () ->
                registry.createGroup("Main", "Actions", CommandPlace.Menu, null, definition("Open")));
    }
    /** Groups preserve caller order and include unavailable actions if the registered command grants access. */
    @Test
    void groupsByAccessOnly() {
        var registry = new CommandRegistry();
        var places = EnumSet.of(CommandPlace.Menu, CommandPlace.ToolBar);
        var first = registry.register("First", "One", null, places, () -> {});
        var restricted = registry.register("Admin", "Admin", null, CommandPlace.Menu,
                ctx -> CompletableFuture.completedFuture(null), UserLevel.Admin);
        var disabled = definition("Last").setSync(true);
        registry.register(Command.builder(disabled).canExecuteFunc((cmd, ctx) -> false)
                .executeFunc((cmd, ctx) -> null).build());
        var group = registry.createGroup("Main", "Actions", CommandPlace.TreeView, new UserContext(null),
                disabled, definition("ADMIN"), definition("Missing"), first);
        assertEquals(List.of(disabled, first), group.children());
        assertFalse(group.canExecute());
        assertNull(registry.find("Main"));
        var other = registry.createGroup("Main", "Actions", places, context(UserLevel.Admin), restricted, first);
        assertEquals(List.of(restricted, first), other.children());
        assertEquals(places, other.placeIn());
        assertEquals(2, group.children().size());
    }

    //  ● Concurrency
    /** Only one contender can register a given case-insensitive name. */
    @Test
    void concurrentRegistration() throws Exception {
        var registry = new CommandRegistry();
        var start = new CountDownLatch(1);
        try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
            var tasks = new java.util.ArrayList<Future<Boolean>>();
            for (int i = 0; i < 32; i++) {
                var cmd = new Command(definition(i % 2 == 0 ? "Run" : "RUN"));
                tasks.add(pool.submit(() -> {
                    start.await();
                    try {
                        registry.register(cmd);
                        return true;
                    } catch (IllegalStateException duplicate) {
                        return false;
                    }
                }));
            }
            start.countDown();
            int successes = 0;
            for (var task : tasks) {
                if (task.get(5, TimeUnit.SECONDS)) {
                    successes++;
                }
            }
            assertEquals(1, successes);
            assertNotNull(registry.find("run"));
        }
    }
    /** Another thread can remove a command before its current handler returns. */
    @Test
    void callbacksRunOutsideLock() throws Exception {
        var registry = new CommandRegistry();
        var entered = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        registry.register(definition("Run").setSync(true), () -> {
            entered.countDown();
            try {
                release.await();
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                fail(ex);
            }
        });
        try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
            var call = pool.submit(() -> registry.execute("Run", null));
            try {
                assertTrue(entered.await(5, TimeUnit.SECONDS));
                assertTrue(pool.submit(() -> registry.remove("Run")).get(5, TimeUnit.SECONDS));
            } finally {
                release.countDown();
            }
            assertNull(call.get(5, TimeUnit.SECONDS));
        }
    }
}
