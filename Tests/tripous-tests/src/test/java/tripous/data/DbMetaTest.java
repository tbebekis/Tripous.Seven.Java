/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

import org.junit.jupiter.api.Test;
import tripous.Json;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Verifies the public metadata model independently of database connections. */
class DbMetaTest {
    //  ● Test data
    /** Builds a column with a native type and explicit nullability. */
    private static DbMetaColumn column(String name, String type, boolean nullable) {
        var col = new DbMetaColumn();
        col.setName(name);
        col.setDataType(type);
        col.setIsNullable(nullable);
        return col;
    }

    //  ● Constraints and indexes
    /** Checks the numeric contract used by the metadata SQL resources. */
    @Test
    void constraintCodes() {
        assertEquals(0, ConstraintType.Unknown.value());
        assertEquals(1, ConstraintType.PrimaryKey.value());
        assertEquals(2, ConstraintType.ForeignKey.value());
        assertEquals(3, ConstraintType.Unique.value());
        assertEquals(4, ConstraintType.Check.value());
        assertEquals(5, ConstraintType.NotNull.value());
        assertEquals(ConstraintType.Unknown, new DbMetaConstraint().constraintType());
    }
    /** Omits missing text and preserves the order and spelling of composite fields. */
    @Test
    void compositeKeys() {
        var key = new DbMetaConstraint();
        key.setName("PK_Line");
        key.setColumns(" ");
        assertEquals("PK_Line", key.displayText());
        key.setColumns("OrderId;LineNo");
        key.setConstraintTypeText("PRIMARY KEY");
        assertEquals("PK_Line (OrderId;LineNo) PRIMARY KEY", key.displayText());

        var fk = new DbMetaForeignKey();
        fk.setConstraintType(ConstraintType.ForeignKey);
        fk.setName("FK_Line");
        fk.setColumns("ParentId;ParentNo");
        fk.setForeignTable("Line");
        fk.setForeignFields(key.columns());
        DbMetaConstraint constraint = fk;
        assertEquals("FK_Line (ParentId;ParentNo) REFERENCES Line (OrderId;LineNo)", constraint.displayText());

        var index = new DbMetaIndex();
        index.setName("IX_Line");
        index.setColumns("LineNo;OrderId");
        assertEquals("IX_Line (LineNo;OrderId)", index.displayText());
        index.setIsUnique(true);
        assertEquals("IX_Line (LineNo;OrderId) UNIQUE", index.displayText());
    }

    //  ● Tables and views
    /** Distinguishes original SQL from an illustrative declaration built from the current columns. */
    @Test
    void originalOrIncompleteCreateTable() {
        var table = new DbMetaTable();
        table.setName("Item");
        table.setSourceCode("  CREATE TABLE Item (Id INTEGER PRIMARY KEY);\n");
        table.columns().add(column("Id", "INTEGER", false));
        table.columns().add(column("Title", "TEXT", true));
        assertEquals("  CREATE TABLE Item (Id INTEGER PRIMARY KEY);\n", table.getCreateTable());
        table.setSourceCode("  ");
        assertEquals("-- Incomplete representation; constraints, defaults and other details may be missing.\n"
                + "CREATE TABLE Item (\n    Id INTEGER NOT NULL,\n    Title TEXT NULL\n)", table.getCreateTable());
        table.columns().getLast().setIsNullable(false);
        assertTrue(table.getCreateTable().contains("Title TEXT NOT NULL"));
    }
    /** Getter-only lists preserve object identity and remain independent across owners. */
    @Test
    void mutableCollections() {
        var table = new DbMetaTable();
        var view = new DbMetaView();
        assertEquals("", view.getFieldNameList());
        var columns = table.columns();
        columns.addAll(List.of(column("Code", "TEXT", false), column("Id", "INTEGER", false)));
        view.columns().addAll(columns);
        String expected = "Code, " + System.lineSeparator() + "Id";
        assertEquals(expected, table.getFieldNameList());
        assertEquals(expected, view.getFieldNameList());
        columns.clear();
        assertSame(columns, table.columns());
        assertEquals("", table.getFieldNameList());
        assertEquals(2, view.columns().size());
        table.constraints().add(new DbMetaConstraint());
        table.foreignKeys().add(new DbMetaForeignKey());
        table.indexes().add(new DbMetaIndex());
        table.triggers().add(new DbMetaTrigger());
        assertEquals(1, table.constraints().size());
        assertEquals(1, table.foreignKeys().size());
        assertEquals(1, table.indexes().size());
        assertEquals(1, table.triggers().size());
        assertTrue(new DbMetaTable().indexes().isEmpty());
    }
    /** Exercises Tripous property discovery for flags and getter-only collections. */
    @Test
    void metadataRoundTrip() {
        var table = new DbMetaTable();
        table.setSchemaName("Sales");
        var col = column("Total", "NUMBER", true);
        col.setPrecision(19);
        col.setScale(4);
        col.setIsComputed(true);
        col.setExpression("Price * Qty");
        table.columns().add(col);
        var copy = Json.deserialize(Json.serialize(table), DbMetaTable.class);
        assertEquals("Sales", copy.schemaName());
        var loaded = copy.columns().getFirst();
        assertEquals("Total NUMBER NULL", loaded.displayText());
        assertTrue(loaded.isComputed());
        assertEquals("Price * Qty", loaded.expression());
        assertEquals(19, loaded.precision());
        assertEquals(4, loaded.scale());
    }

    //  ● Other objects
    /** Checks optional type labels, null text normalization and signed 64-bit sequence values. */
    @Test
    void objectDescriptions() {
        var trigger = new DbMetaTrigger();
        trigger.setName("LogItem");
        trigger.setTriggerType("AFTER INSERT");
        assertEquals("LogItem AFTER INSERT", trigger.displayText());
        trigger.setTriggerType(null);
        assertEquals("LogItem", trigger.displayText());
        var procedure = new DbMetaProcedure();
        procedure.setName("UpdateItem");
        procedure.setProcedureType(" ");
        assertEquals("UpdateItem", procedure.displayText());
        procedure.setProcedureType("PROCEDURE");
        assertEquals("UpdateItem (PROCEDURE)", procedure.displayText());
        var sequence = new DbMetaSequence();
        sequence.setName("G_Item");
        sequence.setInitialValue(5000000000L);
        sequence.setIncrementBy(-1);
        sequence.setCurrentValue(4999999999L);
        assertEquals("G_Item", sequence.displayText());
        assertEquals(sequence.initialValue() + sequence.incrementBy(), sequence.currentValue());
    }
}
