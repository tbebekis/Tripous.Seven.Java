/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.internal.json;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tripous.DefList;
import tripous.IDef;

import java.lang.reflect.Array;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.Type;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Map;
import java.util.TreeMap;

/** Prepares conversions before applying changes to an existing root. */
final class JsonPopulator {
    private final JsonMapper mapper;
    private final TripousNames names;
    private final Map<String, JsonNode> values;
    private final ArrayList<IUpdate> updates = new ArrayList<>();

    //  ● Conversion
    /** Resets absent properties to their Java type default before setter validation. */
    private Object convert(String name, Type type) {
        var node = values.get(name);
        if (node == null) {
            return type instanceof Class<?> c && c.isPrimitive() ? Array.get(Array.newInstance(c, 1), 0) : null;
        }
        return mapper.treeToValue(node, mapper.constructType(type));
    }
    /** Distinguishes omitted non-null properties from explicit null before applying any updates. */
    private Object setterValue(String name, Method method) {
        var type = method.getGenericParameterTypes()[0];
        var defaultText = method.getAnnotation(JsonDefaultText.class);
        if (defaultText != null) {
            var node = values.get(name);
            if (node == null) {
                return mapper.convertValue(defaultText.value(), mapper.constructType(type));
            }
            if (node.isNull()) {
                throw new IllegalArgumentException(name + " cannot be null.");
            }
        }
        return convert(name, type);
    }
    /** Converts all elements before refilling the original list under its own duplicate policy. */
    private <T extends IDef> void stageDescriptors(DefList<T> target, JsonNode node) {
        var type = mapper.getTypeFactory().constructCollectionType(ArrayList.class, target.itemClass());
        ArrayList<T> items = node == null || node.isNull() ? new ArrayList<>() : mapper.treeToValue(node, type);
        updates.add(() -> {
            target.clear();
            target.addAll(items);
        });
    }
    /** Stages replacement of collection contents while retaining the original reference. */
    @SuppressWarnings({"rawtypes", "unchecked"})
    private void stageContents(Object target, String name, Type type) {
        if (target instanceof DefList<?> descriptors) {
            stageDescriptors(descriptors, values.get(name));
        } else if (target instanceof Collection collection) {
            Collection source = (Collection) convert(name, type);
            updates.add(() -> {
                collection.clear();
                if (source != null) {
                    collection.addAll(source);
                }
            });
        } else if (target instanceof Map map) {
            Map source = (Map) convert(name, type);
            updates.add(() -> {
                map.clear();
                if (source != null) {
                    map.putAll(source);
                }
            });
        } else if (target != null && target.getClass().isArray()) {
            Object source = convert(name, type);
            int length = Array.getLength(target);
            int count = source == null ? 0 : Array.getLength(source);
            if (count > length) {
                throw new IllegalArgumentException("Array exceeds capacity for " + name);
            }
            Object replacement = Array.newInstance(target.getClass().componentType(), length);
            if (source != null) {
                System.arraycopy(source, 0, replacement, 0, count);
            }
            updates.add(() -> System.arraycopy(replacement, 0, target, 0, length));
        }
    }
    /** Prepares setters, annotated fields and getter-only collections. */
    private void prepare(Object target) throws ReflectiveOperationException {
        Class<?> type = target.getClass();
        for (var method : type.getMethods()) {
            String name = names.nameOf(method);
            if (name == null) {
                continue;
            }
            if (TripousNames.isSetter(method)) {
                Object value = setterValue(name, method);
                updates.add(() -> method.invoke(target, value));
            } else if (method.getParameterCount() == 0 && TripousNames.counterpart(method) == null) {
                Class<?> result = method.getReturnType();
                if (result.isArray() || Collection.class.isAssignableFrom(result) || Map.class.isAssignableFrom(result)) {
                    stageContents(method.invoke(target), name, method.getGenericReturnType());
                }
            }
        }
        for (var field : type.getFields()) {
            String name = names.nameOf(field);
            if (name != null) {
                if (Modifier.isFinal(field.getModifiers())) {
                    stageContents(field.get(target), name, field.getGenericType());
                } else {
                    Object value = convert(name, field.getGenericType());
                    updates.add(() -> field.set(target, value));
                }
            }
        }
    }

    //  ● Construction
    /** Creates one staging area per load. */
    JsonPopulator(JsonMapper mapper, TripousNames names, boolean ignoreCase) {
        this.mapper = mapper;
        this.names = names;
        values = ignoreCase ? new TreeMap<>(String.CASE_INSENSITIVE_ORDER) : new TreeMap<>();
    }

    //  ● Population
    /** Applies prepared changes. Setters and collection operations can still fail during application. */
    void apply(Object target, JsonNode root) {
        try {
            if (target instanceof DefList<?> descriptors && root.isArray()) {
                stageDescriptors(descriptors, root);
            } else {
                if (!root.isObject()) {
                    throw new IllegalArgumentException("Expected a JSON object.");
                }
                root.properties().forEach(entry -> values.put(entry.getKey(), entry.getValue()));
                prepare(target);
            }
            for (var update : updates) {
                update.apply();
            }
        } catch (ReflectiveOperationException ex) {
            throw new IllegalArgumentException("Cannot populate " + target.getClass().getName(), ex);
        }
    }

    /** One prepared property or collection change. */
    private interface IUpdate {
        /** Applies the converted value. */
        void apply() throws ReflectiveOperationException;
    }
}
