/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.tests;

import org.junit.jupiter.api.Test;
import tripous.JsonIgnore;
import tripous.JsonProperty;
import tripous.PropertyChangedArgs;
import tripous.data.Db;
import tripous.data.DbConnectionInfo;
import tripous.data.DbConnections;
import tripous.data.DbServerType;
import tripous.data.IsolationLevel;
import tripous.Json;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises the Tripous JSON API with C# configuration files and live Java settings. */
class JsonTest {
    /** Exposes both application properties and methods that must never be invoked. */
    public static final class Sample {
        private String name;
        @JsonProperty("Code")
        public int number;

        //  ● Properties
        /** Renames both sides of the property. */
        @JsonProperty("CustomerName")
        public String name() {
            return name;
        }
        /** Receives the renamed input. */
        public void setName(String name) {
            this.name = name;
        }
        /** Fails if conventional JavaBeans detection is active. */
        public String getUnexpected() {
            throw new AssertionError();
        }
        /** Fails if the ignored getter is called. */
        @JsonIgnore
        public String secret() {
            throw new AssertionError();
        }
        /** Fails if the ignored setter is called. */
        public void setSecret(String value) {
            throw new AssertionError();
        }
    }

    //  ● Fixtures
    /** Reads UTF-8 bytes saved by the C# data library. */
    private String fixture(String name) throws IOException {
        try (var stream = getClass().getResourceAsStream("/csharp/" + name + ".json")) {
            assertNotNull(stream);
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    //  ● Failure classification
    /** Identifies syntax and mapping errors without treating unrelated exceptions as JSON failures. */
    @Test
    void recognizesJsonFailures() {
        var syntax = assertThrows(RuntimeException.class, () -> Json.deserialize("<html>", Object.class));
        var mapping = assertThrows(RuntimeException.class, () -> Json.deserialize("[]", Integer.class));
        assertTrue(Json.isJsonException(syntax));
        assertTrue(Json.isJsonException(mapping));
        assertFalse(Json.isJsonException(new IllegalArgumentException("Invalid input", syntax)));
        assertFalse(Json.isJsonException(null));
    }

    //  ● Property discovery
    /** Supports explicit field names and accessor names without discovering unrelated methods. */
    @Test
    void honorsTripousAnnotations() {
        var input = "{\"customername\":\"Alice\",\"Secret\":\"unused\",\"Code\":5}";
        var sample = Json.deserialize(input, Sample.class);
        assertEquals("Alice", sample.name());
        assertEquals(5, sample.number);
        String output = Json.serialize(sample);
        assertTrue(output.contains("\"CustomerName\""));
        assertTrue(output.contains("\"Code\""));
        assertFalse(output.contains("Secret"));
    }
    /** Invalid connection text remains serializable without computing cached settings. */
    @Test
    void skipsComputedProperties() {
        var info = new DbConnectionInfo();
        info.setConnectionString("Database=a;Database=b");
        String output = Json.serialize(info);
        assertFalse(output.contains("Adapter"));
        assertFalse(output.contains("Settings"));
        assertTrue(output.contains("\"ConnectionString\""));
        var copy = Json.deserialize(output, DbConnectionInfo.class);
        assertEquals(info.connectionString(), copy.connectionString());
        assertThrows(IllegalArgumentException.class, copy::jdbcConnectionSettings);
    }

    //  ● C# compatibility
    /** Reads the C# List wrapper into the getter-only connection list. */
    @Test
    void readsCSharpConnections() throws IOException {
        var connections = Json.deserialize(fixture("connections"), DbConnections.class);
        var info = connections.get("Κύρια");
        assertEquals(DbServerType.PostgreSql, info.dbServerType());
        assertEquals(IsolationLevel.ReadCommitted, info.transactionIsolationLevel());
        assertEquals(45, info.commandTimeoutSeconds());
        String output = Json.serialize(connections);
        assertTrue(output.contains("\"List\""));
        assertTrue(output.contains("\"PostgreSql\""));
        assertTrue(output.contains("\"ReadCommitted\""));
    }
    /** Existing settings keep their identity and listeners and reset missing scalar values. */
    @Test
    void populatesSettingsThroughSetters() throws Exception {
        var settings = Db.settings();
        String original = Json.serialize(settings);
        var events = new ArrayList<String>();
        Consumer<PropertyChangedArgs> listener = args -> events.add(args.propertyName());
        settings.addPropertyChangedListener(listener);
        try {
            String input = fixture("settings");
            Json.populateObject(settings, input);
            assertSame(settings, Db.settings());
            assertEquals(201, settings.defaultRowLimit());
            assertTrue(settings.logSqlStatements());
            assertTrue(events.contains("defaultRowLimit"));
            assertThrows(RuntimeException.class, () -> Json.populateObject(settings,
                    "{\"DefaultRowLimit\":100,\"DefaultCommandTimeoutSeconds\":\"bad\"}"));
            assertEquals(201, settings.defaultRowLimit());
            events.clear();
            Json.populateObject(settings, "{\"defaultcommandtimeoutseconds\":55}");
            assertEquals(400, settings.defaultRowLimit());
            assertFalse(settings.logSqlStatements());
            assertEquals(55, settings.defaultCommandTimeoutSeconds());
            assertTrue(events.containsAll(List.of("defaultRowLimit", "logSqlStatements", "defaultCommandTimeoutSeconds")));
        } finally {
            settings.removePropertyChangedListener(listener);
            Json.populateObject(settings, original);
        }
    }
}
