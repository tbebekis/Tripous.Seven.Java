/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data.internal.expressions;

import org.junit.jupiter.api.Test;
import tripous.data.DataColumn;
import tripous.data.DataFieldType;
import tripous.data.DataTable;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises binding independently of automatic recalculation and table events. */
class DataExpressionTest {
    //  ● Binding
    /** Syntax is checked before a schema is available. Constants have no dependencies. */
    @Test
    void parsesBeforeBinding() {
        assertThrows(ExpressionSyntaxException.class, () -> new DataExpression("X +", DataFieldType.Integer));
        var expression = new DataExpression("  5 / 2 ", DataFieldType.Integer);
        assertEquals("  5 / 2 ", expression.expression());
        assertFalse(expression.isBound());
        assertThrows(IllegalStateException.class, () -> expression.evaluate(col -> 1));
        try (var tbl = new DataTable()) {
            expression.bind(tbl);
            assertTrue(expression.isBound());
            assertTrue(expression.dependencies().isEmpty());
            assertEquals(2, expression.evaluate(col -> fail("Unexpected column read")));
        }
    }
    /** Every name occurrence binds, but direct dependencies appear once in source order. */
    @Test
    void bindsRepeatedNamesAndAllNodeKinds() {
        try (var tbl = new DataTable()) {
            var colPrice = new DataColumn<>("Unit Price", BigDecimal.class);
            var colQuantity = new DataColumn<>("Quantity", Integer.class);
            var colAmount = new DataColumn<>("Amount", BigDecimal.class);
            tbl.addColumn(colPrice);
            tbl.addColumn(colQuantity);
            tbl.addColumn(colAmount);
            var row = tbl.loadRow(new BigDecimal("2.50"), 3, null);
            var expression = new DataExpression(
                    "IIF(quantity IS NULL, -[Unit Price], Quantity * [UNIT PRICE])", DataFieldType.Decimal);
            expression.bind(tbl, colAmount);
            assertEquals(List.of(colQuantity, colPrice), expression.dependencies());
            assertTrue(expression.dependsOn(colPrice));
            assertFalse(expression.dependsOn(colAmount));
            assertThrows(UnsupportedOperationException.class, expression.dependencies()::clear);
            assertEquals(new BigDecimal("7.50"), expression.evaluate(row::get));
            assertNull(row.get(colAmount));
            row.set(colQuantity, null);
            assertEquals(new BigDecimal("-2.50"), expression.evaluate(row::get));
        }
    }
    /** Binding checks names in lazy branches without evaluating the branches. */
    @Test
    void checksEveryBranch() {
        try (var tbl = new DataTable()) {
            for (var text : List.of("IIF(TRUE,1,Unknown)", "ISNULL(2,Unknown)", "FALSE AND Unknown")) {
                var expression = new DataExpression(text, DataFieldType.Integer);
                var error = assertThrows(ExpressionEvaluationException.class, () -> expression.bind(tbl));
                assertEquals(text.indexOf("Unknown"), error.position());
                assertFalse(expression.isBound());
                assertTrue(expression.dependencies().isEmpty());
            }
            var expression = new DataExpression("IIF(TRUE,1,1/0)", DataFieldType.Integer);
            expression.bind(tbl);
            assertEquals(1, expression.evaluate(col -> fail()));
        }
    }
    /** Only an actual column of the requested table with the correct storage type may be a target. */
    @Test
    void checksTargetAndDirectSelfReference() {
        try (var tbl = new DataTable()) {
            var col = new DataColumn<>("Active", Integer.class);
            tbl.addColumn(col);
            var expression = new DataExpression("IIF(TRUE, 1, [active])", DataFieldType.Boolean);
            var error = assertThrows(ExpressionEvaluationException.class, () -> expression.bind(tbl, col));
            assertEquals(13, error.position());
            assertThrows(IllegalArgumentException.class,
                    () -> expression.bind(tbl, new DataColumn<>("Active", Integer.class)));
            assertThrows(IllegalArgumentException.class,
                    () -> new DataExpression("1", DataFieldType.Int64).bind(tbl, col));
            var flag = new DataExpression("-2", DataFieldType.Boolean);
            flag.bind(tbl, col);
            assertEquals(1, flag.evaluate(source -> fail()));
            tbl.removeColumn(col);
            assertFalse(flag.isBound());
        }
    }

    //  ● Value sources
    /** The same expression reads baseline, current or staged values without storing a result. */
    @Test
    void readsRowVersionsAndStagedValues() {
        try (var tbl = new DataTable()) {
            var colX = new DataColumn<>("X", Integer.class);
            var colY = new DataColumn<>("Y", Integer.class);
            tbl.addColumn(colX);
            tbl.addColumn(colY);
            var row = tbl.loadRow(6, 2);
            var expression = new DataExpression("X/Y", DataFieldType.Double);
            expression.bind(tbl);
            row.set(colX, 12);
            assertEquals(3.0, expression.evaluate(row::getOriginal));
            assertEquals(6.0, expression.evaluate(row::get));
            Object[] proposed = {20, 4};
            assertEquals(5.0, expression.evaluate(col -> proposed[tbl.indexOfColumn(col)]));
            proposed[1] = 0;
            assertThrows(ExpressionEvaluationException.class,
                    () -> expression.evaluate(col -> proposed[tbl.indexOfColumn(col)]));
            assertEquals(12, row.get(colX));
            assertEquals(2, row.get(colY));
        }
    }
    /** A shared syntax tree has independent column bindings in a cloned schema. */
    @Test
    void copiesAndRebindsIndependently() {
        try (var tbl = new DataTable()) {
            var colX = new DataColumn<>("X", Integer.class);
            tbl.addColumn(colX);
            var original = new DataExpression("X+1", DataFieldType.Integer);
            original.bind(tbl);
            var copy = original.unboundCopy();
            assertFalse(copy.isBound());
            try (var tblCopy = tbl.clone()) {
                var colCopy = tblCopy.findColumn("X");
                copy.bind(tblCopy);
                assertTrue(copy.dependsOn(colCopy));
                assertFalse(copy.dependsOn(colX));
                assertTrue(original.dependsOn(colX));
                assertFalse(original.dependsOn(colCopy));
                assertEquals(4, original.evaluate(col -> {
                    assertSame(colX, col);
                    return 3;
                }));
                assertEquals(9, copy.evaluate(col -> {
                    assertSame(colCopy, col);
                    return 8;
                }));
            }
        }
    }

    //  ● Schema changes
    /** A failure after resolving a subset of names must leave the previous binding intact. */
    @Test
    void preservesPreviousBinding() {
        try (var tbl = new DataTable(); var tblOther = new DataTable()) {
            var colX = new DataColumn<>("X", Integer.class);
            var colY = new DataColumn<>("Y", Integer.class);
            tbl.addColumn(colX);
            tbl.addColumn(colY);
            tblOther.addColumn(new DataColumn<>("X", Integer.class));
            var expression = new DataExpression("X+Y", DataFieldType.Integer);
            expression.bind(tbl);
            assertThrows(ExpressionEvaluationException.class, () -> expression.bind(tblOther));
            assertTrue(expression.isBound());
            assertEquals(List.of(colX, colY), expression.dependencies());
            assertEquals(7, expression.evaluate(col -> col == colX ? 2 : 5));
        }
    }
    /** Column insertions preserve identity. Same-name replacements require explicit rebinding. */
    @Test
    void detectsStaleColumns() {
        try (var tbl = new DataTable()) {
            var colX = new DataColumn<>("X", Integer.class);
            tbl.addColumn(colX);
            var row = tbl.loadRow(4);
            var expression = new DataExpression("X*2", DataFieldType.Integer);
            expression.bind(tbl);
            tbl.addColumn(0, new DataColumn<>("Before", String.class));
            assertEquals(8, expression.evaluate(row::get));
            tbl.removeColumn(colX);
            var colNew = new DataColumn<>("X", Integer.class);
            tbl.addColumn(colNew);
            row.set(colNew, 9);
            assertFalse(expression.isBound());
            assertThrows(IllegalStateException.class, () -> expression.evaluate(row::get));
            expression.bind(tbl);
            assertTrue(expression.dependsOn(colNew));
            assertEquals(18, expression.evaluate(row::get));
        }
    }
    /** A long chain is bound and evaluated without recursive traversal of the left branch. */
    @Test
    void handlesLongChains() {
        try (var tbl = new DataTable()) {
            var colX = new DataColumn<>("X", Integer.class);
            tbl.addColumn(colX);
            var expression = new DataExpression("X" + "+X".repeat(20000), DataFieldType.Integer);
            expression.bind(tbl);
            assertEquals(List.of(colX), expression.dependencies());
            assertEquals(20001, expression.evaluate(col -> 1));
        }
    }
}
