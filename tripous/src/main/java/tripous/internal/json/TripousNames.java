/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.internal.json;

import tools.jackson.databind.PropertyName;
import tools.jackson.databind.cfg.MapperConfig;
import tools.jackson.databind.introspect.Annotated;
import tools.jackson.databind.introspect.AnnotatedMember;
import tools.jackson.databind.introspect.NopAnnotationIntrospector;
import tripous.JsonEnumAsNumber;
import tripous.JsonIgnore;
import tripous.JsonOptions;
import tripous.JsonProperty;

import java.lang.reflect.Field;
import java.lang.reflect.Member;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;

/** Shares property selection between Jackson and existing-instance population. */
final class TripousNames extends NopAnnotationIntrospector {
    private final JsonOptions options;

    //  ● Property discovery
    /** Converts a Java name to the default C# spelling. */
    private static String upperFirst(String name) {
        return Character.toUpperCase(name.charAt(0)) + name.substring(1);
    }
    /** Accepts ordinary setters and fluent setters that return exactly their declaring class. */
    static boolean isSetter(Method method) {
        return method.getParameterCount() == 1
                && (method.getReturnType() == void.class || method.getReturnType() == method.getDeclaringClass());
    }
    /** Compares the complete property type, including type arguments erased by getMethod. */
    private static boolean matches(Method getter, Method setter) {
        return isSetter(setter) && !setter.isBridge() && !getter.isBridge()
                && getter.getGenericReturnType().equals(setter.getGenericParameterTypes()[0]);
    }
    /** Finds the complementary public method using an exact property type match. */
    static Method counterpart(Method method) {
        String name = method.getName();
        try {
            if (method.getParameterCount() == 0 && method.getReturnType() != void.class) {
                Method setter = method.getDeclaringClass().getMethod("set" + upperFirst(name), method.getReturnType());
                return matches(method, setter) ? setter : null;
            }
            if (method.getParameterCount() == 1 && name.startsWith("set") && name.length() > 3) {
                String getterName = Character.toLowerCase(name.charAt(3)) + name.substring(4);
                Method getter = method.getDeclaringClass().getMethod(getterName);
                return matches(getter, method) ? getter : null;
            }
        } catch (NoSuchMethodException ignored) {
            // Unpaired methods require explicit inclusion.
        }
        return null;
    }
    /** Resolves both accessors together so either can declare a rename or exclusion. */
    private String jsonName(Method method) {
        if (!Modifier.isPublic(method.getModifiers()) || Modifier.isStatic(method.getModifiers()) || method.isBridge()
                || method.isAnnotationPresent(JsonIgnore.class)) {
            return null;
        }
        Method other = counterpart(method);
        JsonProperty annotation = method.getAnnotation(JsonProperty.class);
        if (other != null) {
            if (other.isAnnotationPresent(JsonIgnore.class) || Modifier.isStatic(other.getModifiers())) {
                return null;
            }
            if (annotation == null) {
                annotation = other.getAnnotation(JsonProperty.class);
            }
        } else if (annotation == null) {
            return null;
        }
        if (annotation != null && !annotation.value().isEmpty()) {
            return annotation.value();
        }
        String name = method.getName();
        String result = method.getParameterCount() == 1 && name.startsWith("set") && name.length() > 3
                ? name.substring(3) : upperFirst(name);
        return conventionalName(result);
    }
    /** Applies casing only to implicit names. */
    private String conventionalName(String name) {
        return options.camelCase() ? Character.toLowerCase(name.charAt(0)) + name.substring(1) : upperFirst(name);
    }
    /** Resolves a property name for Jackson. */
    private PropertyName resolve(Annotated annotated) {
        if (annotated.getAnnotated() instanceof Member member) {
            String name = nameOf(member);
            if (name != null) {
                return PropertyName.construct(name);
            }
        }
        return null;
    }

    //  ● Construction
    /** Uses a private snapshot of the current mapper settings. */
    TripousNames(JsonOptions options) {
        this.options = options;
    }

    //  ● Property names
    /** Returns the included JSON name or null for a non-property or excluded member. */
    String nameOf(Member member) {
        String name = null;
        if (member instanceof Method method) {
            name = jsonName(method);
        } else if (member instanceof Field field && Modifier.isPublic(field.getModifiers())
                && !Modifier.isStatic(field.getModifiers()) && !field.isAnnotationPresent(JsonIgnore.class)) {
            JsonProperty annotation = field.getAnnotation(JsonProperty.class);
            if (annotation != null) {
                name = annotation.value().isEmpty() ? conventionalName(field.getName()) : annotation.value();
            }
        }
        return options.excludeProperties().contains(name) ? null : name;
    }
    /** Excludes ignored members before access. */
    @Override
    public boolean hasIgnoreMarker(MapperConfig<?> config, AnnotatedMember member) {
        return member.hasAnnotation(JsonIgnore.class);
    }
    /** Identifies readable members. */
    @Override
    public PropertyName findNameForSerialization(MapperConfig<?> config, Annotated member) {
        return resolve(member);
    }
    /** Identifies writable members. */
    @Override
    public PropertyName findNameForDeserialization(MapperConfig<?> config, Annotated member) {
        return resolve(member);
    }

    //  ● Enum representation
    /** Supplies stable numeric output only for explicitly marked enum types. */
    @Override
    public Object findSerializer(MapperConfig<?> config, Annotated member) {
        return member.hasAnnotation(JsonEnumAsNumber.class) ? new NumericEnum.Writer(member.getRawType()) : null;
    }
    /** Looks up the stable enum value without using its declaration position. */
    @Override
    public Object findDeserializer(MapperConfig<?> config, Annotated member) {
        boolean numberOnly = member.hasAnnotation(JsonEnumAsNumber.class);
        Class<?> type = member.getRawType();
        if (!numberOnly && !NumericEnum.hasValues(type)) {
            return null;
        }
        var absent = member.getAnnotation(JsonDefaultText.class);
        return new NumericEnum.Reader(type, numberOnly, absent == null ? null : absent.value());
    }
    /** Applies the requested casing to ordinary enum names. */
    @Override
    public String[] findEnumValues(MapperConfig<?> config, tools.jackson.databind.introspect.AnnotatedClass type,
            Enum<?>[] constants, String[] names) {
        if (options.camelCase()) {
            for (int i = 0; i < constants.length; i++) {
                names[i] = conventionalName(constants[i].name());
            }
        }
        return names;
    }
}
