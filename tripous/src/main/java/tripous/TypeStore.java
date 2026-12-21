/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous;

import java.lang.reflect.Modifier;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;

/** Thread-safe registry of explicitly registered application types and aliases. */
public final class TypeStore {
    private static final Object lock = new Object();
    private static final Map<String, Class<?>> names = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
    private static final Map<String, Set<Class<?>>> simpleNames = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);

    //  ● Registration
    /** Prevents an exact name from hiding a different type, including a simple name. */
    private static void checkName(String name, Class<?> type) {
        Class<?> existing = names.get(name);
        if (existing != null && existing != type) {
            throw new IllegalStateException("Name '" + name + "' already identifies " + existing.getName());
        }
        for (var candidate : simpleNames.getOrDefault(name, Set.of())) {
            if (candidate != type) {
                throw new IllegalStateException("Name '" + name + "' conflicts with " + candidate.getName());
            }
        }
    }
    /** Checks all names before publishing the type and optional alias together. */
    private static void registerType(Class<?> type, String alias) {
        Objects.requireNonNull(type, "type");
        String binary = type.getName();
        String canonical = type.getCanonicalName();
        String simple = type.getSimpleName();
        synchronized (lock) {
            checkName(binary, type);
            if (canonical != null) {
                checkName(canonical, type);
            }
            if (alias != null) {
                checkName(alias, type);
            }
            if (!simple.isEmpty()) {
                Class<?> existing = names.get(simple);
                if (existing != null && existing != type) {
                    throw new IllegalStateException("Simple name '" + simple + "' conflicts with " + existing.getName());
                }
                simpleNames.computeIfAbsent(simple, key -> new LinkedHashSet<>()).add(type);
            }
            names.put(binary, type);
            if (canonical != null) {
                names.put(canonical, type);
            }
            if (alias != null) {
                names.put(alias, type);
            }
        }
    }

    //  ● Lookup
    /** Filters by the required base type before reporting ambiguous simple names. */
    private static Class<?> resolve(String name, Class<?> baseType) {
        if (name == null || name.isBlank()) {
            return null;
        }
        synchronized (lock) {
            Class<?> exact = names.get(name);
            if (exact != null) {
                return baseType == null || baseType.isAssignableFrom(exact) ? exact : null;
            }
            Class<?> match = null;
            for (var candidate : simpleNames.getOrDefault(name, Set.of())) {
                if (baseType != null && !baseType.isAssignableFrom(candidate)) {
                    continue;
                }
                if (match != null) {
                    throw new IllegalStateException("Ambiguous type '" + name + "' matches "
                            + match.getName() + " and " + candidate.getName());
                }
                match = candidate;
            }
            return match;
        }
    }

    //  ● Construction
    /** Prevents construction of this utility class. */
    private TypeStore() {
    }

    //  ● Registration
    /** Registers the Java names of a type. Repeated registration has no effect. */
    public static void register(Class<?> type) {
        registerType(type, null);
    }
    /** Registers the Java names and an additional unique, case-insensitive alias. */
    public static void register(String name, Class<?> type) {
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("A type alias is required.");
        }
        registerType(type, name);
    }

    //  ● Lookup
    /** Returns the registered type or null. Ambiguous simple names cause an exception. */
    public static Class<?> find(String typeName) {
        return resolve(typeName, null);
    }
    /** Returns the registered type or throws when the name is missing or ambiguous. */
    public static Class<?> get(String typeName) {
        Class<?> type = find(typeName);
        if (type == null) {
            throw new NoSuchElementException("Type not found: " + typeName);
        }
        return type;
    }

    //  ● Object creation
    /** Creates a compatible registered class through its public no-argument constructor. */
    public static <T> T createInstance(String typeName, Class<T> baseType) {
        Objects.requireNonNull(baseType, "baseType");
        Class<?> type = resolve(typeName, baseType);
        if (type == null) {
            throw new IllegalStateException("Type '" + typeName + "' was not found or is not assignable to "
                    + baseType.getName());
        }
        if (type.isEnum() || Modifier.isAbstract(type.getModifiers())) {
            throw new IllegalStateException("Cannot instantiate " + type.getName());
        }
        // Application constructors run outside the registry lock.
        try {
            return type.asSubclass(baseType).getConstructor().newInstance();
        } catch (ReflectiveOperationException ex) {
            throw new IllegalStateException("Cannot construct " + type.getName()
                    + " using a public no-argument constructor.", ex);
        }
    }
}
