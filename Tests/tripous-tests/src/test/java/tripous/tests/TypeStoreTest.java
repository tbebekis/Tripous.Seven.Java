/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.tests;

import org.junit.jupiter.api.Test;
import tripous.TypeStore;

import java.util.ArrayList;
import java.util.Locale;
import java.util.NoSuchElementException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises explicit registration, name resolution and constrained construction. */
public class TypeStoreTest {
    /** Common contract used to filter ambiguous names. */
    public interface IChoice {
    }

    /** First namespace for nested descriptors. */
    public static class First {
        /** Implements the requested contract. */
        public static class Choice implements IChoice {
        }
    }

    /** Second namespace for nested descriptors. */
    public static class Second {
        /** Shares a name but lacks the requested contract. */
        public static class Choice {
        }
    }

    /** An ordinary constructible type. */
    public static class Example {
    }

    /** A loaded type that must never be discovered implicitly. */
    public static class Unregistered {
    }

    /** Registered by several threads. */
    public static class ConcurrentExample {
    }

    /** A type used to verify that failed registration publishes no names. */
    public static class Conflict {
    }

    /** A non-instantiable class. */
    public abstract static class AbstractExample {
    }

    /** A type used for lookup rather than construction. */
    public enum Option {
        First
    }

    /** A type without an accessible default constructor. */
    public static class PrivateExample {
        /** Prevents public construction. */
        private PrivateExample() {
        }
    }

    /** A failing application constructor. */
    public static class Broken {
        /** Reports an application error. */
        public Broken() {
            throw new IllegalArgumentException("Application error");
        }
    }

    //  ● Registration and lookup
    /** Accepts repeated aliases and both Java spellings of a nested type. */
    @Test
    void registersJavaNamesAndAliases() {
        TypeStore.register("Demo.Modules.Example", Example.class);
        TypeStore.register("demo.modules.example", Example.class);
        TypeStore.register(Example.class);
        TypeStore.register("ExampleAlias", Example.class);
        assertSame(Example.class, TypeStore.get("DEMO.MODULES.EXAMPLE"));
        assertSame(Example.class, TypeStore.get("examplealias"));
        assertSame(Example.class, TypeStore.find("EXAMPLE"));
        assertSame(Example.class, TypeStore.get(Example.class.getName().toUpperCase(Locale.ROOT)));
        assertSame(Example.class, TypeStore.get(Example.class.getCanonicalName()));
        assertInstanceOf(Example.class, TypeStore.createInstance("ExampleAlias", Object.class));
    }
    /** Leaves unregistered classes unresolved and reports invalid input. */
    @Test
    void requiresExplicitRegistration() {
        assertNull(TypeStore.find(null));
        assertNull(TypeStore.find("  "));
        assertNull(TypeStore.find(Unregistered.class.getName()));
        assertThrows(NoSuchElementException.class, () -> TypeStore.get("Unregistered"));
        assertThrows(IllegalArgumentException.class, () -> TypeStore.register(" ", Unregistered.class));
        assertThrows(NullPointerException.class, () -> TypeStore.register(null));
        assertThrows(IllegalStateException.class, () -> TypeStore.createInstance("Unregistered", Object.class));
    }
    /** Prevents aliases from silently hiding registered names or partially registering a type. */
    @Test
    void rejectsCollisionsAtomically() {
        TypeStore.register("Demo.SharedAlias", Example.class);
        for (String name : new String[] { "demo.sharedalias", "example", Example.class.getName() }) {
            assertThrows(IllegalStateException.class, () -> TypeStore.register(name, Conflict.class));
        }
        assertNull(TypeStore.find(Conflict.class.getName()));
        assertSame(Example.class, TypeStore.get("Demo.SharedAlias"));
    }

    //  ● Construction
    /** Narrows the candidates before checking for ambiguous names. */
    @Test
    void filtersBeforeCheckingAmbiguity() {
        TypeStore.register(First.Choice.class);
        TypeStore.register(Second.Choice.class);
        var error = assertThrows(IllegalStateException.class, () -> TypeStore.find("choice"));
        assertTrue(error.getMessage().contains(First.Choice.class.getName()));
        assertTrue(error.getMessage().contains(Second.Choice.class.getName()));
        assertThrows(IllegalStateException.class, () -> TypeStore.createInstance("Choice", Object.class));
        assertInstanceOf(First.Choice.class, TypeStore.createInstance("Choice", IChoice.class));
        assertSame(Second.Choice.class, TypeStore.get(Second.Choice.class.getName()));
        assertThrows(IllegalStateException.class,
                () -> TypeStore.createInstance(Second.Choice.class.getName(), IChoice.class));
    }
    /** Enforces construction requirements only when an instance is requested. */
    @Test
    void distinguishesRegistrationFromCreation() {
        for (var type : new Class<?>[] { Option.class, IChoice.class, AbstractExample.class, PrivateExample.class }) {
            TypeStore.register(type);
            assertSame(type, TypeStore.get(type.getName()));
            assertThrows(IllegalStateException.class, () -> TypeStore.createInstance(type.getName(), Object.class));
        }
        TypeStore.register(Broken.class);
        var error = assertThrows(IllegalStateException.class, () -> TypeStore.createInstance("Broken", Object.class));
        assertInstanceOf(IllegalArgumentException.class, error.getCause().getCause());
    }

    //  ● Concurrency
    /** Verifies concurrent registration of aliases and resolution of the same type. */
    @Test
    void publishesAliasesAndNamesTogether() throws Exception {
        var start = new CountDownLatch(1);
        var tasks = new ArrayList<Future<?>>();
        try (var executor = Executors.newFixedThreadPool(8)) {
            for (int i = 0; i < 32; i++) {
                String alias = "Concurrent.Alias" + (i % 8);
                tasks.add(executor.submit(() -> {
                    start.await();
                    TypeStore.register(alias, ConcurrentExample.class);
                    assertSame(ConcurrentExample.class, TypeStore.get(alias));
                    assertSame(ConcurrentExample.class, TypeStore.get("ConcurrentExample"));
                    assertNotNull(TypeStore.createInstance(alias, ConcurrentExample.class));
                    return null;
                }));
            }
            start.countDown();
            for (var task : tasks) {
                task.get(10, TimeUnit.SECONDS);
            }
        }
    }
}
