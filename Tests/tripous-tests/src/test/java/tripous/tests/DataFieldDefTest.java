/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.tests;

import org.junit.jupiter.api.Test;
import tripous.BaseDef;
import tripous.Json;
import tripous.JsonOptions;
import tripous.data.DataFieldDef;
import tripous.data.DataFieldType;
import tripous.data.DbConfig;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** Tests portable column SQL and the explicit state of a field descriptor. */
class DataFieldDefTest {
    //  ● Private methods
    /** Creates a named field without an explicit type. */
    private static DataFieldDef field(String name) {
        var result = new DataFieldDef();
        result.setName(name);
        return result;
    }

    //  ● SQL
    /** Checks all supported type tokens with and without the column name. */
    @Test
    void rendersPortableTypes() {
        var field = field("Amount").setLength(40);
        var types = Map.ofEntries(
                Map.entry(DataFieldType.String, "@NVARCHAR(40)"),
                Map.entry(DataFieldType.Integer, "integer"),
                Map.entry(DataFieldType.Int64, "@INT64"),
                Map.entry(DataFieldType.Double, "@FLOAT"),
                Map.entry(DataFieldType.Decimal, "@DECIMAL"),
                Map.entry(DataFieldType.Decimal_, "@DECIMAL_(18, 4)"),
                Map.entry(DataFieldType.Date, "@DATE"),
                Map.entry(DataFieldType.DateTime, "@DATE_TIME"),
                Map.entry(DataFieldType.Boolean, "@BOOL"),
                Map.entry(DataFieldType.Blob, "@BLOB"),
                Map.entry(DataFieldType.TextBlob, "@NBLOB_TEXT"));
        types.forEach((type, sql) -> {
            field.setDataType(type);
            assertEquals("Amount " + sql + " @NULL", field.getDefText());
            assertEquals(sql + " @NULL", field.getDefText(false));
        });
        field.setDataType(DataFieldType.Decimal_).setDecimalPart("10, 2").setRequired().setDefaultExpression("0");
        assertEquals("Amount @DECIMAL_(10, 2) DEFAULT 0 @NOT_NULL", field.getDefText());
    }
    /** Table constraints stay separate and a primary key always implies NOT NULL. */
    @Test
    void rendersColumnConstraints() {
        var field = field("Code").setDataType(DataFieldType.String);
        assertSame(field, field.setLength(32).setRequired().setDefaultExpression("'new'")
                .setUnique(true, "UQ_Code").setForeignKey("Parent.Code", "FK_Code"));
        assertEquals("Code @NVARCHAR(32) DEFAULT 'new' @NOT_NULL", field.getDefText());
        field.setUnique(false).setUnique().setForeignKey("Parent.Id").setRequired(false)
                .setDefaultExpression().setIsPrimaryKey(true);
        assertEquals("UQ_Code", field.uniqueConstraintName());
        assertEquals("FK_Code", field.foreignKeyConstraintName());
        assertFalse(field.required());
        assertEquals("Code @NVARCHAR(32) @NOT_NULL PRIMARY KEY", field.getDefText());
    }

    //  ● Validation
    /** Invalid field declarations fail before producing SQL. */
    @Test
    void rejectsIncompleteFieldsAndInvalidKeys() {
        var field = new DataFieldDef();
        assertEquals("", field.name());
        assertThrows(IllegalArgumentException.class, field::getDefText);
        field.setName("Bad Name");
        assertThrows(IllegalArgumentException.class, field::check);
        field.setName("Id");
        assertEquals(DataFieldType.None, field.dataType());
        assertThrows(IllegalStateException.class, field::getDefText);
        field.setDataType(DataFieldType.String);
        assertThrows(IllegalStateException.class, field::getDefText);
        field.setIsPrimaryKey(true).setDataType(DataFieldType.Date);
        assertThrows(IllegalStateException.class, field::checkDescriptor);
        field.setDataType(DataFieldType.None);
        assertThrows(IllegalStateException.class, field::check);
    }
    /** Only active constraints require valid identifiers and foreign key targets. */
    @Test
    void validatesConstraintIdentifiers() {
        var field = field("ParentId").setDataType(DataFieldType.Integer)
                .setUniqueConstraintName("Bad UQ").setForeignKeyConstraintName("Bad FK");
        field.check();
        field.setUnique();
        assertThrows(IllegalArgumentException.class, field::check);
        field.setUnique(false).setForeignKey("Parent.Id");
        assertThrows(IllegalArgumentException.class, field::check);
        field.setForeignKey(" Parent . Id ", "FK_Parent");
        field.check();
        for (String value : List.of("Parent", "Parent.Id.", "Schema.Parent.Id")) {
            field.setForeignKey(value);
            assertThrows(IllegalStateException.class, field::check);
        }
        for (String value : List.of("Parent.", ".Id", "Bad Table.Id", "Parent.Bad-Id")) {
            field.setForeignKey(value);
            assertThrows(IllegalArgumentException.class, field::check);
        }
    }

    //  ● Copying and JSON
    /** All copy and loading paths preserve a live default, even over a previous explicit type. */
    @Test
    void preservesImplicitType() {
        var original = DbConfig.defaultPrimaryKeyType();
        try {
            DbConfig.setDefaultPrimaryKeyType(DataFieldType.String);
            var source = field("Id").setIsPrimaryKey(true).setLength(40);
            String json = Json.serialize(source);
            assertFalse(json.contains("DataType"));
            var loaded = Json.deserialize(json, DataFieldDef.class);
            var populated = field("Previous").setDataType(DataFieldType.Integer);
            Json.populateObject(populated, json);
            var assigned = field("Previous").setDataType(DataFieldType.Integer);
            assigned.assign(source);
            var copy = (DataFieldDef) source.clone();
            for (var item : List.of(source, loaded, populated, assigned, copy)) {
                assertEquals("Id @NVARCHAR(40) @NOT_NULL PRIMARY KEY", item.getDefText());
            }
            DbConfig.setDefaultPrimaryKeyType(DataFieldType.Int64);
            for (var item : List.of(source, loaded, populated, assigned, copy)) {
                assertNull(item.jsonDataType());
                assertEquals("Id @INT64 @NOT_NULL PRIMARY KEY", item.getDefText());
            }
        } finally {
            DbConfig.setDefaultPrimaryKeyType(original);
        }
    }
    /** The shared DataType key contains the explicit enum, including None or null. */
    @Test
    void readsAndWritesExplicitType() {
        var field = Json.deserialize("""
                {"Name":"Id","DataType":"Integer","IsPrimaryKey":true}
                """, DataFieldDef.class);
        assertEquals("Id integer @NOT_NULL PRIMARY KEY", field.getDefText());
        var data = Json.deserialize(Json.serialize(field), Map.class);
        assertEquals("Integer", data.get("DataType"));
        assertFalse(data.containsKey("JsonDataType"));
        Json.populateObject(field, """
                {"Name":"Id","DataType":"None","IsPrimaryKey":true}
                """);
        assertEquals(DataFieldType.None, field.dataType());
        field.setDataType(null);
        var options = new JsonOptions();
        options.setIgnoreNullValues(false);
        var explicitNull = Json.deserialize(Json.serialize(field, options), Map.class);
        assertTrue(explicitNull.containsKey("DataType"));
        assertNull(explicitNull.get("DataType"));
    }
    /** Assignment copies constraints and defaults while clear restores the new field state. */
    @Test
    void copiesAndResetsFieldProperties() {
        var field = field("Code").setDataType(DataFieldType.String).setLength(20).setDecimalPart("12, 3")
                .setRequired().setDefaultExpression("'A'").setUnique(true, "UQ_Code").setForeignKey("City.Id", "FK_City");
        field.setTag("local");
        var copy = (DataFieldDef) field.clone();
        assertTrue(copy.isTitleKeyEmpty());
        assertNull(copy.tag());
        assertEquals(Json.serialize(field), Json.serialize(copy));
        assertEquals(Json.serialize(field), Json.serialize(Json.deserialize(Json.serialize(field), DataFieldDef.class)));
        field.assign(field);
        assertThrows(NullPointerException.class, () -> field.assign(null));
        assertThrows(IllegalArgumentException.class, () -> field.assign(new BaseDef()));
        field.clear();
        assertEquals("local", field.tag());
        assertEquals(Json.serialize(new DataFieldDef()), Json.serialize(field));
        assertEquals("Code", copy.name());
    }
}
