/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Verifies independent expression bindings and row versions across schema and data copies. */
class ExpressionCopyTest {
    //  ● Helpers
    /** Places both dependent columns before their inputs. */
    private static void define(DataTable tbl) {
        var colZ = new DataColumn<>("Z", Integer.class);
        var colY = new DataColumn<>("Y", Integer.class);
        tbl.addColumn(colZ);
        tbl.addColumn(colY);
        tbl.addColumn(new DataColumn<>("X", Integer.class));
        colZ.setExpression("Y + 1");
        colY.setExpression("x * 2");
    }
    /** Checks the current and original results of the last calculation. */
    private static void checkVersions(DataRow row, int current, int original) {
        assertEquals(current, row.get("Z"));
        assertEquals(original, row.getOriginal(row.findColumn("Z")));
    }

    //  ● Schema copies
    /** Cloned formulas retain the declared result type and resolve against the new columns. */
    @Test
    void cloneBindsForwardReferencesAndRetainsBooleanConversion() {
        var source = new DataTable();
        define(source);
        var flag = new DataColumn<>("Flag", Integer.class);
        source.addColumn(flag);
        flag.setExpression("X", DataFieldType.Boolean);
        source.loadRow(null, null, 2, null);

        var clone = source.clone();
        assertTrue(clone.rows().isEmpty());
        assertNotSame(source.findColumn("Y"), clone.findColumn("Y"));
        assertEquals("x * 2", clone.findColumn("Y").expression());
        assertTrue(clone.findColumn("Y").readOnly());
        assertThrows(IllegalStateException.class, () -> clone.removeColumn("X"));
        source.findColumn("Y").setExpression("X + 10");
        var row = clone.loadRow(null, null, -7, null);
        checkVersions(row, -13, -13);
        assertEquals(1, row.get("Flag"));
        row.set("X", 0);
        checkVersions(row, 1, -13);
        assertEquals(0, row.get("Flag"));
    }
    /** Replacing a schema discards old dependencies, including on self-assignment. */
    @Test
    void assignSchemaReplacesBindingsAndSupportsSelfAssignment() {
        var target = new DataTable();
        define(target);
        var old = target.loadRow(null, null, 1);
        var source = new DataTable();
        define(source);
        source.findColumn("Y").setExpression("X + 7");
        target.assignSchema(source);
        assertEquals(DataRowState.Detached, old.state());
        checkVersions(target.loadRow(null, null, 3), 11, 11);
        target.assignSchema(target);
        assertTrue(target.rows().isEmpty());
        checkVersions(target.loadRow(null, null, 4), 12, 12);
        target.assignSchema(new DataTable());
        target.addColumn(new DataColumn<>("X", Integer.class));
        target.loadRow(5).set("X", 6);
        assertTrue(target.removeColumn("X"));
    }

    //  ● Change tracking
    /** Rejection restores both modified and deleted baselines in their original order. */
    @Test
    void copyPreservesPendingChangesIndependently() {
        var source = new DataTable();
        define(source);
        source.loadRow(null, null, 1);
        var removed = source.loadRow(null, null, 2);
        removed.set("X", 5);
        removed.remove();
        source.loadRow(null, null, 3).set("X", 6);
        source.addRow(null, null, 4);

        var copy = source.copy();
        var deleted = copy.deletedRows().getFirst();
        var modified = copy.rows().get(1);
        var added = copy.rows().getLast();
        assertEquals(DataRowState.Unchanged, copy.rows().getFirst().state());
        assertEquals(DataRowState.Deleted, deleted.state());
        assertEquals(DataRowState.Modified, modified.state());
        assertEquals(DataRowState.Added, added.state());
        checkVersions(deleted, 11, 5);
        checkVersions(modified, 13, 7);
        assertEquals(9, added.get("Z"));
        assertThrows(IllegalStateException.class, () -> added.getOriginal(added.findColumn("Z")));
        copy.rejectChanges();
        assertFalse(copy.hasChanges());
        assertEquals(DataRowState.Detached, added.state());
        assertSame(deleted, copy.rows().get(1));
        checkVersions(deleted, 5, 5);
        checkVersions(modified, 7, 7);
        assertTrue(source.hasChanges());
        checkVersions(removed, 11, 5);
        source.acceptChanges();
        assertEquals(DataRowState.Detached, removed.state());
        checkVersions(source.rows().get(1), 13, 13);
        checkVersions(source.rows().getLast(), 9, 9);
    }
    /** Assignment publishes complete rows and formula edits update both versions only locally. */
    @Test
    void assignPublishesOnceAndRecalculatesCopiedVersions() {
        var source = new DataTable();
        define(source);
        source.loadRow(null, null, 2).set("X", 3);
        var removed = source.loadRow(null, null, 4);
        removed.set("X", 5);
        removed.remove();
        var target = new DataTable();
        var changes = new ArrayList<Object>();
        target.addChangeListener(() -> changes.add(target.rows().getFirst().get("Z")));
        target.assign(source);
        assertEquals(List.of(7), changes);
        target.findColumn("Y").setExpression("X * 3");
        var row = target.rows().getFirst();
        checkVersions(row, 10, 7);
        checkVersions(target.deletedRows().getFirst(), 16, 13);
        checkVersions(removed, 11, 9);
        row.acceptChanges();
        row.set("X", 6);
        checkVersions(row, 19, 10);
        target.rejectChanges();
        checkVersions(row, 10, 10);
        checkVersions(target.rows().getLast(), 13, 13);
    }
    /** MemTable uses the same independent bindings for empty and populated copies. */
    @Test
    void memTableCloneAndCopyKeepExpressions() {
        var source = new MemTable("Amounts");
        define(source);
        source.loadRow(null, null, 2).set("X", 3);
        var clone = source.clone();
        var copy = source.copy();
        checkVersions(clone.loadRow(null, null, 4), 9, 9);
        var row = copy.rows().getFirst();
        checkVersions(row, 7, 5);
        row.set("X", 5);
        checkVersions(row, 11, 5);
        checkVersions(source.rows().getFirst(), 7, 5);
    }
}
