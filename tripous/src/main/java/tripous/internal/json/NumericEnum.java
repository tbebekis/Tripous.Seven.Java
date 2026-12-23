/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.internal.json;

import tools.jackson.core.JsonGenerator;
import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.SerializationContext;
import tools.jackson.databind.ValueDeserializer;
import tools.jackson.databind.ValueSerializer;

import java.lang.reflect.Modifier;
import java.util.HashMap;
import java.util.Map;

/** Builds checked mappings once per numeric enum type. */
final class NumericEnum {
    private static final ClassValue<NumericEnum> mappings = new ClassValue<>() {
        /** Computes both directions for the enum class. */
        @Override
        protected NumericEnum computeValue(Class<?> type) {
            return new NumericEnum(type);
        }
    };
    private final Map<Object, Integer> numbers = new HashMap<>();
    private final Map<Integer, Object> constants = new HashMap<>();

    //  ● Discovery
    /** Leaves enums without an explicit instance value to the normal name-only reader. */
    static boolean hasValues(Class<?> type) {
        if (!type.isEnum()) {
            return false;
        }
        try {
            var method = type.getMethod("value");
            return method.getReturnType() == int.class && !Modifier.isStatic(method.getModifiers());
        } catch (NoSuchMethodException ex) {
            return false;
        }
    }

    //  ● Construction
    /** Requires a distinct explicit integer for every enum constant. */
    private NumericEnum(Class<?> type) {
        if (!type.isEnum()) {
            throw new IllegalArgumentException("JsonEnumAsNumber requires an enum.");
        }
        try {
            var method = type.getMethod("value");
            for (Object constant : type.getEnumConstants()) {
                if (!(method.invoke(constant) instanceof Integer number)
                        || constants.putIfAbsent(number, constant) != null) {
                    throw new IllegalArgumentException("Expected unique int values for " + type.getName());
                }
                numbers.put(constant, number);
            }
        } catch (ReflectiveOperationException ex) {
            throw new IllegalArgumentException("Expected public int value() on " + type.getName(), ex);
        }
    }

    /** Writes the declared numeric value. */
    static final class Writer extends ValueSerializer<Object> {
        private final NumericEnum mapping;

        //  ● Construction
        /** Gets the mapping for the declared enum type. */
        Writer(Class<?> type) {
            mapping = mappings.get(type);
        }

        //  ● Serialization
        /** Writes a JSON integer. */
        @Override
        public void serialize(Object value, JsonGenerator output, SerializationContext context) {
            output.writeNumber(mapping.numbers.get(value).intValue());
        }
    }

    /** Rejects numbers outside the declared set. */
    static final class Reader extends ValueDeserializer<Object> {
        private final Class<?> type;
        private final boolean numberOnly;
        private final String absentName;

        //  ● Construction
        /** Keeps explicitly numeric enums on their strict integer-only contract. */
        Reader(Class<?> type, boolean numberOnly, String absentName) {
            this.type = type;
            this.numberOnly = numberOnly;
            this.absentName = absentName;
        }

        //  ● Deserialization
        /** Applies an explicit constructor default only when the property is missing. */
        @Override
        public Object getAbsentValue(DeserializationContext context) {
            if (absentName == null) {
                return super.getAbsentValue(context);
            }
            for (Object constant : type.getEnumConstants()) {
                if (((Enum<?>) constant).name().equals(absentName)) {
                    return constant;
                }
            }
            throw new IllegalArgumentException("Unknown " + type.getSimpleName() + " default: " + absentName);
        }
        /** Resolves ordinary names or exact declared integers without using declaration order. */
        @Override
        public Object deserialize(JsonParser input, DeserializationContext context) {
            int number;
            if (input.currentToken() == JsonToken.VALUE_NUMBER_INT) {
                number = input.getIntValue();
            } else if (!numberOnly && input.currentToken() == JsonToken.VALUE_STRING) {
                String text = input.getString().strip();
                for (Object constant : type.getEnumConstants()) {
                    if (((Enum<?>) constant).name().equalsIgnoreCase(text)) {
                        return constant;
                    }
                }
                try {
                    number = Integer.parseInt(text);
                } catch (NumberFormatException ex) {
                    throw new IllegalArgumentException("Unknown " + type.getSimpleName() + " value: " + text, ex);
                }
            } else {
                throw new IllegalArgumentException("Expected a declared " + type.getSimpleName() + " value.");
            }
            Object constant = mappings.get(type).constants.get(number);
            if (constant == null) {
                throw new IllegalArgumentException("Unknown " + type.getSimpleName() + " value: " + number);
            }
            return constant;
        }
    }
}
