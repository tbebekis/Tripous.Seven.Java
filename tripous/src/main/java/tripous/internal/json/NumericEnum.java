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
        private final NumericEnum mapping;

        //  ● Construction
        /** Gets the mapping for the declared enum type. */
        Reader(Class<?> type) {
            mapping = mappings.get(type);
        }

        //  ● Deserialization
        /** Resolves an exact JSON integer. */
        @Override
        public Object deserialize(JsonParser input, DeserializationContext context) {
            if (input.currentToken() == JsonToken.VALUE_NUMBER_INT) {
                Object constant = mapping.constants.get(input.getIntValue());
                if (constant != null) {
                    return constant;
                }
            }
            throw new IllegalArgumentException("Expected a declared numeric enum value.");
        }
    }
}
