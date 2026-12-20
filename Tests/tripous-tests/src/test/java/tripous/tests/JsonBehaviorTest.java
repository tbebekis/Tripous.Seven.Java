/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.tests;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tripous.IJsonLoadable;
import tripous.Json;
import tripous.JsonIgnore;
import tripous.JsonOptions;
import tripous.JsonProperty;
import tripous.data.DataRowState;
import tripous.data.DbConnectionInfo;
import tripous.data.DbConnections;
import tripous.data.DbServerType;
import tripous.data.IsolationLevel;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises contracts shared by file loading, population and ordinary conversion. */
class JsonBehaviorTest {
    /** Contains mutable references, annotated fields and getter-only collections. */
    public static final class Sample implements IJsonLoadable {
        private final List<Integer> numbers = new ArrayList<>();
        private final Map<String, Integer> counts = new LinkedHashMap<>();
        private final Set<String> tags = new LinkedHashSet<>();
        private final int[] slots = {9, 8};
        private int notifications;
        @JsonProperty
        public String title = "initial";
        @JsonProperty
        public Sample child;
        @JsonProperty
        public DataRowState state;
        @JsonProperty
        public List<Integer> writable = new ArrayList<>(List.of(8));
        @JsonIgnore
        public String ignored = "keep";

        //  ● Properties
        /** Returns the existing list. */
        @JsonProperty
        public List<Integer> numbers() {
            return numbers;
        }
        /** Returns the existing dictionary. */
        @JsonProperty
        public Map<String, Integer> counts() {
            return counts;
        }
        /** Returns the existing set. */
        @JsonProperty
        public Set<String> tags() {
            return tags;
        }
        /** Returns the fixed-capacity array. */
        @JsonProperty
        public int[] slots() {
            return slots;
        }

        //  ● Notifications
        /** Counts successful root loads. */
        @Override
        public void jsonLoaded() {
            notifications++;
        }
    }

    //  ● Population
    /** Missing references reset while getter-only collections retain their identities. */
    @Test
    void replacesContentsInPlace() {
        var sample = new Sample();
        var list = sample.numbers();
        var map = sample.counts();
        var tags = sample.tags();
        var slots = sample.slots();
        list.add(77);
        Json.populateObject(sample, """
                {"Numbers":[1,2],"Counts":{"First":3},"Tags":["x","x"],"Slots":[4],"State":16,
                 "Child":{"Title":"Nested"},"Ignored":"change"}
                """);
        assertSame(list, sample.numbers());
        assertSame(map, sample.counts());
        assertSame(tags, sample.tags());
        assertSame(slots, sample.slots());
        assertEquals(List.of(1, 2), list);
        assertEquals(Map.of("First", 3), map);
        assertEquals(Set.of("x"), tags);
        assertArrayEquals(new int[]{4, 0}, slots);
        assertNull(sample.writable);
        assertEquals("keep", sample.ignored);
        assertNull(sample.title);
        assertEquals(DataRowState.Modified, sample.state);
        assertEquals(1, sample.notifications);
        assertEquals(0, sample.child.notifications);
        Json.populateObject(sample, "{\"Numbers\":null}");
        assertTrue(list.isEmpty() && map.isEmpty() && tags.isEmpty());
        assertArrayEquals(new int[2], slots);
        assertNull(sample.child);
        assertEquals(2, sample.notifications);
    }
    /** Conversion errors and oversized arrays leave the existing instance untouched. */
    @Test
    void stagesBeforeApplying() {
        var sample = new Sample();
        sample.numbers.add(3);
        for (String text : List.of("[]", "{\"Title\":\"new\",\"Slots\":[1,2,3]}",
                "{\"Title\":\"new\",\"Numbers\":[\"bad\"]}")) {
            assertThrows(RuntimeException.class, () -> Json.populateObject(sample, text));
            assertEquals("initial", sample.title);
            assertEquals(List.of(3), sample.numbers);
            assertEquals(0, sample.notifications);
        }
    }
    /** New roots retain constructor defaults while existing roots receive type defaults. */
    @Test
    void distinguishesCreationFromPopulation() {
        var info = Json.deserialize("{}", DbConnectionInfo.class);
        assertEquals(30, info.commandTimeoutSeconds());
        info.setName("Main");
        info.setDbServerType(DbServerType.MySql);
        info.setTransactionIsolationLevel(IsolationLevel.Serializable);
        info.setConnectionString("Database=test");
        Json.populateObject(info, "{\"Name\":null}");
        assertEquals("", info.name());
        assertEquals("", info.connectionString());
        assertEquals(DbServerType.Sqlite, info.dbServerType());
        assertEquals(IsolationLevel.Unspecified, info.transactionIsolationLevel());
        assertEquals(0, info.commandTimeoutSeconds());
    }
    /** Reloading connections preserves the list and converts its generic element type. */
    @Test
    void populatesTypedConnectionList() {
        var connections = new DbConnections();
        var list = connections.list();
        list.add(new DbConnectionInfo());
        Json.populateObject(connections, "{\"List\":[{\"Name\":\"Main\"}]}");
        assertSame(list, connections.list());
        assertEquals(1, list.size());
        assertSame(list.getFirst(), connections.get("main"));
    }

    /** Registry file loading validates the entire file before changing the live list. */
    @Test
    void validatesConnectionsBeforeReplacement(@TempDir Path folder) throws IOException {
        var registry = new DbConnections();
        var original = new DbConnectionInfo();
        original.setName("Main");
        registry.add(original);
        var live = registry.list();
        var path = folder.resolve("connections.json");
        registry.load(path);
        assertSame(original, registry.get("main"));
        for (String items : List.of("null", "{}", "{\"Name\":\"Test\"},{\"Name\":\"TEST\"}")) {
            java.nio.file.Files.writeString(path, "{\"List\":[" + items + "]}");
            assertThrows(IllegalStateException.class, () -> registry.load(path));
            assertSame(original, registry.get("main"));
        }
        registry.save(path);
        live.clear();
        registry.load(path);
        assertSame(live, registry.list());
        assertEquals("Main", registry.get("main").name());
    }

    //  ● Options
    /** Shared options are independent of the installed and retrieved copies. */
    @Test
    void copiesDefaultsAndExclusions() {
        var previous = Json.defaultOptions();
        try {
            var options = new JsonOptions();
            options.setCamelCase(true);
            options.setFormatted(false);
            options.excludeProperties().add("connectionString");
            Json.setDefaultOptions(options);
            options.excludeProperties().clear();
            Json.defaultOptions().excludeProperties().clear();
            var info = new DbConnectionInfo();
            info.setConnectionString("secret");
            String output = Json.serialize(info);
            assertFalse(output.contains("secret"));
            assertFalse(output.contains("\n"));
            assertTrue(output.contains("\"dbServerType\":\"sqlite\""));
            Json.populateObject(info, "{\"connectionString\":\"new\"}");
            assertEquals("secret", info.connectionString());
            assertEquals("", Json.deserialize("{\"connectionString\":\"new\"}", DbConnectionInfo.class).connectionString());
        } finally {
            Json.setDefaultOptions(previous);
        }
    }
    /** JSON number formatting does not round input. */
    @Test
    void formatsDecimalOutputOnly() {
        var options = new JsonOptions();
        options.setDecimals(2);
        assertEquals("1.24", Json.serialize(new BigDecimal("1.235"), options));
        assertEquals("1.20", Json.serialize(1.2, options));
        assertEquals(new BigDecimal("1.234"), Json.deserialize("\"1.234\"", BigDecimal.class, options));
        assertThrows(IllegalArgumentException.class, () -> options.setDecimals(100));
        assertThrows(IllegalArgumentException.class, () -> options.setDecimals(-1));
    }
    /** Default and strict readers handle comments, trailing commas, names and quoted numbers. */
    @Test
    void controlsInputConventions() {
        String input = "{/*test*/\"commandtimeoutseconds\":\"52\",}";
        assertEquals(52, Json.deserialize(input, DbConnectionInfo.class).commandTimeoutSeconds());
        var options = new JsonOptions();
        options.setAllowComments(false);
        options.setAllowTrailingCommas(false);
        options.setAllowReadingNumbersFromStrings(false);
        options.setCaseInsensitiveProperties(false);
        for (String text : List.of("{/*test*/}", "{\"Name\":\"x\",}", "{\"CommandTimeoutSeconds\":\"52\"}")) {
            assertThrows(RuntimeException.class, () -> Json.deserialize(text, DbConnectionInfo.class, options));
        }
        assertEquals("", Json.deserialize("{\"name\":\"x\"}", DbConnectionInfo.class, options).name());
        options.setIgnoreNullValues(false);
        assertTrue(Json.serialize(new Sample(), options).contains("\"Child\""));
    }

    //  ● Numeric enums
    /** Numeric values are independent of ordinal positions, including nested fields. */
    @Test
    void writesStableRowStates() {
        for (var state : DataRowState.values()) {
            String text = Integer.toString(state.value());
            assertEquals(text, Json.serialize(state));
            assertEquals(state, Json.deserialize(text, DataRowState.class));
        }
        assertEquals("\"Sqlite\"", Json.serialize(DbServerType.Sqlite));
        assertThrows(RuntimeException.class, () -> Json.deserialize("3", DataRowState.class));
        assertThrows(RuntimeException.class, () -> Json.deserialize("1.5", DataRowState.class));
        var sample = Json.deserialize("{\"State\":16}", Sample.class);
        assertEquals(DataRowState.Modified, sample.state);
        var copy = Json.deserialize(Json.serialize(sample), Sample.class);
        assertEquals(DataRowState.Modified, copy.state);
    }

    //  ● Files
    /** Missing files do nothing and nested values never receive root callbacks. */
    @Test
    void notifiesOnlySuccessfulRootLoads(@TempDir Path folder) throws IOException {
        var path = folder.resolve("nested/δοκιμή.json");
        var target = new Sample();
        Json.loadFromFile(target, path);
        assertNull(Json.loadFromFile(Sample.class, path));
        assertEquals(0, target.notifications);
        target.child = new Sample();
        Json.saveToFile(target, path);
        assertEquals(0, target.notifications);
        var created = Json.loadFromFile(Sample.class, path);
        assertEquals(1, created.notifications);
        assertEquals(0, created.child.notifications);
        Json.loadFromFile(target, path);
        assertEquals(1, target.notifications);
        assertEquals(0, target.child.notifications);
    }
}
