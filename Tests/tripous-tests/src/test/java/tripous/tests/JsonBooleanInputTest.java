/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.tests;

import org.junit.jupiter.api.Test;
import tripous.CommandDef;
import tripous.Json;
import tripous.JsonOptions;
import tripous.JsonProperty;
import tripous.Sys;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Checks the C# Boolean token rules for new and existing objects. */
public class JsonBooleanInputTest {
    /** Exposes both primitive and nullable values through the public JSON API. */
    public static class Sample {
        @JsonProperty
        public boolean required;
        @JsonProperty
        public Boolean optional;
    }

    private static final List<String> invalid = List.of("0", "1", "-2", "0.0", "1e0", "\"true\"",
            "\"false\"", "\" True \"", "\"0\"", "\"1\"", "\"null\"", "\"\"", "\" \"", "[]", "{}");

    //  ● Scalars
    /** Accepts native Boolean tokens and permits null only on nullable values. */
    @Test
    void nativeTokens() {
        for (boolean flag : new boolean[]{true, false}) {
            String text = Boolean.toString(flag);
            assertEquals(flag, Json.deserialize(text, boolean.class));
            assertEquals(flag, Json.deserialize(text, Boolean.class));
            assertEquals(text, Json.serialize(flag));
        }
        assertNull(Json.deserialize("null", Boolean.class));
        assertThrows(RuntimeException.class, () -> Json.deserialize("null", boolean.class));
    }
    /** The option for quoted numbers never enables Boolean coercion. */
    @Test
    void rejectsNonBooleanTokens() {
        var options = new JsonOptions();
        for (boolean allow : new boolean[]{true, false}) {
            options.setAllowReadingNumbersFromStrings(allow);
            for (String token : invalid) {
                assertThrows(RuntimeException.class, () -> Json.deserialize(token, boolean.class, options), token);
                assertThrows(RuntimeException.class, () -> Json.deserialize(token, Boolean.class, options), token);
            }
        }
    }

    //  ● Object and array input
    /** Omission restores defaults and explicit null cannot replace a primitive. */
    @Test
    void propertyDefaults() {
        var sample = Json.deserialize("{\"Required\":true,\"Optional\":false}", Sample.class);
        assertTrue(sample.required);
        assertEquals(Boolean.FALSE, sample.optional);
        Json.populateObject(sample, "{\"Required\":true,\"Optional\":null}");
        assertNull(sample.optional);
        assertThrows(RuntimeException.class, () -> Json.populateObject(sample, "{\"Required\":null}"));
        assertTrue(sample.required);
        Json.populateObject(sample, "{}");
        assertFalse(sample.required);
        assertNull(sample.optional);
        assertThrows(RuntimeException.class, () -> Json.deserialize("{\"Required\":null}", Sample.class));
    }
    /** A conversion failure leaves the existing host definition and fields untouched. */
    @Test
    void rejectsCoercionBeforeUpdates() {
        var def = new CommandDef().setSync(true);
        def.setName("Original");
        var sample = new Sample();
        sample.optional = true;
        for (String token : invalid) {
            String command = "{\"Name\":\"Changed\",\"IsSync\":" + token + "}";
            String fields = "{\"Required\":true,\"Optional\":" + token + "}";
            assertThrows(RuntimeException.class, () -> Json.deserialize(command, CommandDef.class), token);
            assertThrows(RuntimeException.class, () -> Json.populateObject(def, command), token);
            assertThrows(RuntimeException.class, () -> Json.deserialize(fields, Sample.class), token);
            assertThrows(RuntimeException.class, () -> Json.populateObject(sample, fields), token);
            assertEquals("Original", def.name());
            assertTrue(def.isSync());
            assertFalse(sample.required);
            assertEquals(Boolean.TRUE, sample.optional);
        }
    }
    /** Applies the same rules to primitive and nullable array elements. */
    @Test
    void arrayElements() {
        assertArrayEquals(new Boolean[]{true, null, false}, Json.deserialize("[true,null,false]", Boolean[].class));
        assertArrayEquals(new boolean[]{false, true}, Json.deserialize("[false,true]", boolean[].class));
        assertThrows(RuntimeException.class, () -> Json.deserialize("[null]", boolean[].class));
        for (String token : invalid) {
            String text = "[" + token + "]";
            assertThrows(RuntimeException.class, () -> Json.deserialize(text, boolean[].class), text);
            assertThrows(RuntimeException.class, () -> Json.deserialize(text, Boolean[].class), text);
        }
    }
    /** Integer-backed database flags keep their explicit conversion rules. */
    @Test
    void preservesIntegerFlags() {
        assertFalse(Sys.toBoolean(null));
        assertFalse(Sys.toBoolean(Json.deserialize("0", Integer.class)));
        assertTrue(Sys.toBoolean(Json.deserialize("-2", Integer.class)));
        assertTrue(Sys.toBoolean(Json.deserialize("\"7\"", Integer.class)));
    }
}
