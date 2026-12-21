/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.tests;

import org.junit.jupiter.api.Test;
import tripous.Json;
import tripous.JsonIgnore;
import tripous.JsonOptions;
import tripous.JsonProperty;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises fluent accessors through the public Tripous JSON API. */
class JsonFluentSetterTest {
    /** Combines ordinary setters, fluent setters and convenience overloads. */
    public static class Field {
        private int length;
        private int calls;
        private boolean required;
        private String name;
        private String secret = "private";

        //  ● Properties
        /** Returns the current length. */
        public int length() {
            return length;
        }
        /** Records each write so duplicate invocation is visible. */
        public Field setLength(int value) {
            length = value;
            calls++;
            return this;
        }
        /** Returns the required flag. */
        public boolean required() {
            return required;
        }
        /** Sets the required flag. */
        public Field setRequired(boolean value) {
            required = value;
            return this;
        }
        /** Marks the field as required without providing a JSON accessor. */
        public Field setRequired() {
            return setRequired(true);
        }
        /** Returns the name. */
        public String name() {
            return name;
        }
        /** Uses a conventional void setter. */
        public void setName(String value) {
            name = value;
        }
        /** Returns a value excluded on its setter. */
        public String secret() {
            return secret;
        }
        /** Excludes both accessors. */
        @JsonIgnore
        public Field setSecret(String value) {
            secret = value;
            return this;
        }
    }

    /** Inherits fluent properties and declares an explicitly renamed one. */
    public static final class NamedField extends Field {
        private int size;

        //  ● Properties
        /** Returns the size under a fixed JSON name. */
        @JsonProperty("Width")
        public int size() {
            return size;
        }
        /** Updates the renamed property. */
        public NamedField setSize(int value) {
            size = value;
            return this;
        }
    }

    /** These method pairs must never be selected as implicit properties. */
    public static final class InvalidPairs extends Field {
        //  ● Invalid accessors
        /** A method returning a success flag is an operation. */
        public boolean setResult(int value) {
            throw new AssertionError();
        }
        /** Detects an accidental read. */
        public int result() {
            throw new AssertionError();
        }
        /** A broad return type must not qualify. */
        public Object setOwner(int value) {
            throw new AssertionError();
        }
        /** Detects an accidental read. */
        public int owner() {
            throw new AssertionError();
        }
        /** Even the superclass is not the declaring class. */
        public Field setParent(int value) {
            throw new AssertionError();
        }
        /** Detects an accidental read. */
        public int parent() {
            throw new AssertionError();
        }
        /** A boxed parameter does not match a primitive getter. */
        public InvalidPairs setCount(Integer value) {
            throw new AssertionError();
        }
        /** Detects an accidental read. */
        public int count() {
            throw new AssertionError();
        }
        /** The erased parameter type alone cannot distinguish incompatible lists. */
        public InvalidPairs setItems(List<Integer> value) {
            throw new AssertionError();
        }
        /** Detects an accidental read. */
        public List<String> items() {
            throw new AssertionError();
        }
        /** A static method is never a setter. */
        public static InvalidPairs setGlobal(int value) {
            throw new AssertionError();
        }
        /** Detects an accidental read. */
        public int global() {
            throw new AssertionError();
        }
        /** An unpaired method must not run even when a matching JSON key is present. */
        public InvalidPairs setAction(int value) {
            throw new AssertionError();
        }
    }

    //  ● JSON operations
    /** Preserves chained settings alongside ordinary void setters and respects exclusions. */
    @Test
    void roundTrip() {
        var field = new Field();
        assertSame(field, field.setLength(40).setRequired());
        field.setName("Code");
        String text = Json.serialize(field);
        assertFalse(text.contains("Secret"));
        assertFalse(text.contains("private"));
        assertFalse(text.contains("SetRequired"));
        var copy = Json.deserialize(text, Field.class);
        assertEquals(40, copy.length());
        assertEquals(1, copy.calls);
        assertTrue(copy.required());
        assertEquals("Code", copy.name());
    }
    /** Populates the original instance once and restores type defaults for absent properties. */
    @Test
    void populate() {
        var field = new Field().setRequired();
        Json.populateObject(field, """
                {"Length":32,"Name":"Code","Secret":"changed"}
                """);
        assertEquals(32, field.length());
        assertEquals(1, field.calls);
        assertFalse(field.required());
        assertEquals("Code", field.name());
        assertEquals("private", field.secret());
        Json.populateObject(field, "{}");
        assertEquals(0, field.length());
        assertEquals(2, field.calls);
        assertNull(field.name());
    }
    /** Existing values survive a conversion failure before any staged setter runs. */
    @Test
    void stagesConversions() {
        var field = new Field().setLength(40);
        assertThrows(RuntimeException.class, () -> Json.populateObject(field, """
                {"Length":32,"Required":{"invalid":true}}
                """));
        assertEquals(40, field.length());
        assertEquals(1, field.calls);
    }
    /** Uses the declaring class for inherited setters and preserves explicit names under camel casing. */
    @Test
    void inheritedAndRenamed() {
        var options = new JsonOptions();
        options.setCamelCase(true);
        var field = new NamedField();
        field.setSize(9).setLength(42);
        String text = Json.serialize(field, options);
        assertTrue(text.contains("\"Width\""));
        assertTrue(text.contains("\"length\""));
        var copy = Json.deserialize(text, NamedField.class, options);
        assertEquals(9, copy.size());
        assertEquals(42, copy.length());
        Json.populateObject(field, """
                {"Width":7,"length":12}
                """, options);
        assertEquals(7, field.size());
        assertEquals(12, field.length());
    }
    /** All three paths skip invalid pairs even if the input explicitly names them. */
    @Test
    void ignoresInvalidPairs() {
        String text = """
                {"Result":1,"Owner":2,"Parent":3,"Count":4,"Global":5,"Action":6,"Length":8,"Items":[1]}
                """;
        var field = Json.deserialize(text, InvalidPairs.class);
        assertEquals(8, field.length());
        Json.populateObject(field, text);
        assertEquals(8, field.length());
        assertTrue(Json.serialize(field).contains("\"Length\""));
    }
}
