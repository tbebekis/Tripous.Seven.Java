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
import tripous.data.Schema;
import tripous.data.SchemaItem;
import tripous.data.Schemas;
import tripous.data.SchemaVersion;
import tripous.data.SchemaVersionDef;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises schema registration and validation without database access. */
class SchemaTest {
    /** Records calls to the registration hook. */
    private static class FirstVersion extends SchemaVersionDef {
        private final AtomicInteger calls = new AtomicInteger();

        //  ● Definition
        /** Adds a single lookup to the new version. */
        @Override
        protected void registerInternal(SchemaVersion version) {
            calls.incrementAndGet();
            version.addLookup("City");
        }
        /** Returns the initial version number. */
        @Override
        public int versionNumber() {
            return 1;
        }
    }

    //  ● Private methods
    /** Creates a valid schema without registering a connection. */
    private static Schema application() {
        var schema = new Schema();
        schema.setDomain("Application");
        schema.setConnectionName("Sample");
        return schema;
    }

    //  ● Registry
    /** Both names participate in lookup while preserving the original spelling. */
    @Test
    void findsSchemasByDomainAndConnection() {
        String domain = "Test-" + UUID.randomUUID();
        var first = Schemas.findOrAdd(domain, "Default");
        var second = Schemas.findOrAdd(domain, "Other");
        var third = Schemas.findOrAdd(domain + "More", "Default");
        try {
            assertSame(first, Schemas.findOrAdd(domain.toUpperCase(Locale.ROOT), "DEFAULT"));
            assertEquals(domain, first.domain());
            assertEquals("Default", first.connectionName());
            assertNotSame(first, second);
            assertNotSame(first, third);
            assertSame(second, Schemas.find(domain, "other"));
            assertTrue(Schemas.exists(domain, "default"));
            assertFalse(Schemas.exists(domain, "Missing"));
            assertTrue(Schemas.list().remove(first));
            assertNull(Schemas.find(domain, "Default"));
        } finally {
            Schemas.list().removeAll(List.of(first, second, third));
        }
    }
    /** Incomplete names cannot create registry entries. */
    @Test
    void validatesSchemaNames() {
        assertNull(Schemas.find(null, "Default"));
        assertFalse(Schemas.exists("System", " "));
        assertThrows(IllegalArgumentException.class, () -> Schemas.findOrAdd(" ", "Default"));
        assertThrows(IllegalArgumentException.class, () -> Schemas.findOrAdd("System", null));
        var schema = new Schema();
        assertThrows(IllegalArgumentException.class, schema::checkDescriptor);
        schema.setDomain("App");
        assertThrows(IllegalArgumentException.class, schema::checkDescriptor);
        schema.setConnectionName("Default");
        schema.checkDescriptor();
    }

    //  ● Direct registration
    /** Search and validation preserve declaration order even for unordered version numbers. */
    @Test
    void findsVersionsAndValidatesTheirContents() {
        var schema = application();
        var second = schema.findOrAdd(2);
        var first = schema.findOrAdd(1);
        assertSame(first, schema.findOrAdd(1));
        assertTrue(schema.exists(2));
        assertNull(schema.find(3));
        var item = new SchemaItem();
        item.setName("Customer");
        first.tables().add(item);
        assertThrows(IllegalArgumentException.class, schema::checkDescriptor);
        item.setSqlText("CREATE TABLE Customer (Id integer)");
        schema.checkDescriptor();
        assertEquals(List.of(second, first), schema.versions());
        var duplicate = new SchemaVersion();
        duplicate.setVersion(1);
        schema.versions().add(duplicate);
        assertThrows(IllegalStateException.class, schema::checkDescriptor);
        schema.versions().removeLast();
        schema.versions().add(null);
        assertThrows(IllegalStateException.class, schema::checkDescriptor);
        schema.versions().clear();
        schema.findOrAdd(0);
        assertThrows(IllegalStateException.class, schema::checkDescriptor);
    }

    //  ● Definition registration
    /** The same definition class is idempotent per schema even across distinct instances. */
    @Test
    void registersDefinitionOncePerSchema() {
        var schema = application();
        var definition = new FirstVersion();
        definition.register(schema);
        var first = schema.find(1);
        var another = new FirstVersion();
        another.register(schema);
        assertEquals(0, another.calls.get());
        assertSame(first, schema.find(1));
        assertEquals(1, schema.versions().size());
        assertEquals("City", first.tables().getFirst().name());
        definition.register(application());
        assertEquals(2, definition.calls.get());
        assertThrows(NullPointerException.class, () -> definition.register(null));
    }
    /** Direct registrations and other definition classes retain their version numbers. */
    @Test
    void rejectsConflictingDefinitions() {
        var schema = application();
        var definition = new FirstVersion();
        var manual = schema.findOrAdd(1);
        assertThrows(IllegalStateException.class, () -> definition.register(schema));
        assertSame(manual, schema.find(1));
        assertEquals(0, definition.calls.get());
        schema.versions().clear();
        definition.register(schema);
        var competing = new FirstVersion() { };
        assertThrows(IllegalStateException.class, () -> competing.register(schema));
        assertEquals(1, schema.versions().size());
    }
    /** A failed hook or validation leaves the number available for a later definition. */
    @Test
    void publishesOnlyCompleteValidVersions() {
        var schema = application();
        var invalid = new FirstVersion() {
            /** Supplies an invalid version number. */
            @Override
            public int versionNumber() {
                return 0;
            }
        };
        assertThrows(IllegalStateException.class, invalid::checkDescriptor);
        assertThrows(IllegalStateException.class, () -> invalid.register(schema));
        var incomplete = new FirstVersion() {
            /** Leaves the view without creation SQL. */
            @Override
            protected void registerInternal(SchemaVersion version) {
                version.views().add(new SchemaItem());
            }
        };
        assertThrows(IllegalArgumentException.class, () -> incomplete.register(schema));
        var failed = new FirstVersion() {
            /** Fails after populating the version. */
            @Override
            protected void registerInternal(SchemaVersion version) {
                super.registerInternal(version);
                throw new IllegalStateException("Registration failed.");
            }
        };
        assertThrows(IllegalStateException.class, () -> failed.register(schema));
        assertTrue(schema.versions().isEmpty());
        new FirstVersion().register(schema);
        schema.checkDescriptor();
    }
    /** Concurrent registrations see the same schema and run the definition hook once. */
    @Test
    void serializesConcurrentRegistration() throws Exception {
        String domain = "Test-" + UUID.randomUUID();
        var definition = new FirstVersion();
        var start = new CountDownLatch(1);
        var results = new ArrayList<Future<Schema>>();
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            for (int i = 0; i < 12; i++) {
                results.add(executor.submit(() -> {
                    start.await();
                    var schema = Schemas.findOrAdd(domain, "Default");
                    definition.register(schema);
                    return schema;
                }));
            }
            start.countDown();
            var registered = results.getFirst().get();
            for (var result : results) {
                assertSame(registered, result.get());
            }
            assertEquals(1, definition.calls.get());
            assertEquals(1, registered.versions().size());
        } finally {
            Schemas.list().removeIf(item -> domain.equals(item.domain()));
        }
    }
    /** JSON retains schema declarations without persisting the registration class. */
    @Test
    void roundTripsSchemaDeclarations() {
        var schema = application();
        new FirstVersion().register(schema);
        String json = Json.serialize(schema);
        assertFalse(json.contains("DefinitionType"));
        var loaded = Json.deserialize(json, Schema.class);
        loaded.checkDescriptor();
        assertEquals(schema.domain(), loaded.domain());
        assertEquals(schema.connectionName(), loaded.connectionName());
        assertEquals("City", loaded.find(1).tables().getFirst().name());
        assertThrows(IllegalStateException.class, () -> new FirstVersion().register(loaded));
    }
}
