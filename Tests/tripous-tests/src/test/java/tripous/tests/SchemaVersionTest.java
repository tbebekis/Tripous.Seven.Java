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
import tripous.data.DataFieldType;
import tripous.data.DataTableDef;
import tripous.data.DbConfig;
import tripous.data.SchemaItem;
import tripous.data.SchemaVersion;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises schema declarations without opening a database connection. */
class SchemaVersionTest {
    //  ● Private methods
    /** Creates one table or view descriptor from its name and SQL. */
    private static SchemaItem item(String name, String sql) {
        var result = new SchemaItem();
        result.setName(name);
        result.setSqlText(sql);
        return result;
    }

    //  ● Validation
    /** Item validation requires both properties and preserves the exact SQL text. */
    @Test
    void checksItemWithoutParsingSql() {
        var descriptor = new SchemaItem();
        assertEquals("", descriptor.name());
        assertEquals("", descriptor.sqlText());
        String sql = "  CREATE TABLE Customer (Id @INT64)\n";
        descriptor.setSqlText(sql);
        assertThrows(IllegalArgumentException.class, descriptor::checkDescriptor);
        descriptor.setName(null);
        assertThrows(IllegalArgumentException.class, descriptor::checkDescriptor);
        descriptor.setName("Customer");
        descriptor.checkDescriptor();
        assertEquals(sql, descriptor.sqlText());
        descriptor.setSqlText("  ");
        assertThrows(IllegalArgumentException.class, descriptor::checkDescriptor);
        descriptor.setSqlText(null);
        assertThrows(IllegalArgumentException.class, descriptor::checkDescriptor);
    }
    /** Both object lists reject null and incomplete descriptors, independently of statement lists. */
    @Test
    void checksVersionAndObjects() {
        var version = new SchemaVersion();
        assertThrows(IllegalStateException.class, version::checkDescriptor);
        version.setVersion(-1);
        assertThrows(IllegalStateException.class, version::checkDescriptor);
        version.setVersion(1);
        version.statementsBefore().add(null);
        version.statements().add(" ");
        version.statementsAfter().add("");
        version.checkDescriptor();
        for (var items : List.of(version.tables(), version.views())) {
            items.add(null);
            assertThrows(IllegalStateException.class, version::checkDescriptor);
            items.set(0, item("Incomplete", ""));
            assertThrows(IllegalArgumentException.class, version::checkDescriptor);
            items.clear();
        }
    }

    //  ● Registration
    /** A handwritten table, a generated table and a lookup all retain neutral SQL in registration order. */
    @Test
    void registersNeutralSqlFromEitherSource() {
        var version = new SchemaVersion();
        version.setVersion(1);
        String sql = "CREATE TABLE A (Id @INT64 @NOT_NULL PRIMARY KEY)";
        version.tables().add(item("A", sql));
        var table = new DataTableDef();
        table.setName("B");
        table.addInt64("Id").setIsPrimaryKey(true);
        version.tables().add(item(table.name(), table.getDefText()));
        version.addLookup("C", DataFieldType.Int64);
        version.checkDescriptor();
        assertEquals(List.of("A", "B", "C"), version.tables().stream().map(SchemaItem::name).toList());
        assertEquals(sql, version.tables().getFirst().sqlText());
        assertEquals(table.getDefText(), version.tables().get(1).sqlText());
        assertTrue(version.tables().stream().allMatch(entry -> entry.sqlText().contains("Id @INT64")));
    }
    /** All lookup shapes capture their key types when registered. */
    @Test
    void registersLookupsWithDefaultAndExplicitKeyTypes() {
        var previous = DbConfig.defaultPrimaryKeyType();
        try {
            DbConfig.setDefaultPrimaryKeyType(DataFieldType.Integer);
            var version = new SchemaVersion();
            version.addLookup("A");
            version.addLookupWithCode("B");
            version.addLookupWithCodeAndIsActive("C");
            version.addLookup("D", DataFieldType.String);
            version.addLookupWithCode("E", DataFieldType.Int64);
            version.addLookupWithCodeAndIsActive("F", DataFieldType.String);
            DbConfig.setDefaultPrimaryKeyType(DataFieldType.Int64);
            var types = List.of(DataFieldType.Integer, DataFieldType.Integer, DataFieldType.Integer,
                    DataFieldType.String, DataFieldType.Int64, DataFieldType.String);
            assertEquals(types.size(), version.tables().size());
            for (int i = 0; i < types.size(); i++) {
                var lookup = version.tables().get(i);
                var expected = DataTableDef.createLookup(lookup.name(), i % 3 != 0, i % 3 == 2, types.get(i));
                assertEquals(expected.getDefText(), lookup.sqlText());
            }
        } finally {
            DbConfig.setDefaultPrimaryKeyType(previous);
        }
    }
    /** A rejected lookup cannot leave an incomplete item in the table list. */
    @Test
    void rejectsInvalidLookupsBeforeAddingItems() {
        var version = new SchemaVersion();
        version.addLookup("City");
        assertThrows(IllegalArgumentException.class, () -> version.addLookupWithCode("Bad Name"));
        assertThrows(IllegalArgumentException.class,
                () -> version.addLookupWithCodeAndIsActive("Code", DataFieldType.Double));
        assertEquals(1, version.tables().size());
        assertEquals("City", version.tables().getFirst().name());
    }

    //  ● JSON
    /** All five lists retain their contents and order through the public JSON API. */
    @Test
    void roundTripsDeclarations() {
        var version = new SchemaVersion();
        version.setVersion(3);
        version.addLookup("City");
        version.views().add(item("Cities", "CREATE VIEW Cities AS SELECT Name FROM City"));
        version.statementsBefore().add("CREATE TABLE History (Stamp @DATE_TIME)");
        version.statements().add("INSERT INTO History VALUES (NULL)");
        version.statements().add("DELETE FROM History");
        version.statementsAfter().add("CREATE INDEX IX_City ON City (Name)");
        String json = Json.serialize(version);
        assertFalse(json.contains("DefinitionType"));
        var loaded = Json.deserialize(json, SchemaVersion.class);
        loaded.checkDescriptor();
        assertEquals(3, loaded.version());
        assertEquals(version.tables().getFirst().sqlText(), loaded.tables().getFirst().sqlText());
        assertEquals(version.views().getFirst().sqlText(), loaded.views().getFirst().sqlText());
        assertEquals(version.statementsBefore(), loaded.statementsBefore());
        assertEquals(version.statements(), loaded.statements());
        assertEquals(version.statementsAfter(), loaded.statementsAfter());
    }
}
