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
import tripous.data.DataRowState;
import tripous.data.DataTable;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises immutable graph changes and staged recalculation independently of table events. */
class ExpressionManagerTest {
    //  ● Helpers
    /** Registers an integer column and returns the actual schema object. */
    private static DataColumn<Integer> add(DataTable tbl, String name) {
        var col = new DataColumn<>(name, Integer.class);
        tbl.addColumn(col);
        return col;
    }
    /** Declares an integer result with checked conversion after evaluation. */
    private static DataExpression integer(String text) {
        return new DataExpression(text, DataFieldType.Integer);
    }

    //  ● Ordering and evaluation
    /** A ratio must see both new operands, regardless of the declaration or registration order. */
    @Test
    void avoidsTransientDivisionByZero() {
        try (var tbl = new DataTable()) {
            var colRatio = new DataColumn<>("Ratio", BigDecimal.class);
            tbl.addColumn(colRatio);
            var colX = add(tbl, "X");
            var colA = add(tbl, "A");
            var colB = add(tbl, "B");
            var row = tbl.loadRow(BigDecimal.ONE, 3, 3, 4);
            var base = new ExpressionManager(tbl).withExpression(colRatio,
                    new DataExpression("1.0 / (B - A)", DataFieldType.Decimal));
            var first = base.withExpression(colA, integer("X")).withExpression(colB, integer("X+1"));
            var second = base.withExpression(colB, integer("X+1")).withExpression(colA, integer("X"));
            for (var plan : List.of(first, second)) {
                assertEquals(List.of(colA, colB, colRatio), plan.evaluationOrder());
                var results = plan.evaluateAffected(colX, col -> col == colX ? Integer.valueOf(4) : row.get(col));
                assertEquals(plan.evaluationOrder(), List.copyOf(results.keySet()));
                assertEquals(4, results.get(colA));
                assertEquals(5, results.get(colB));
                assertEquals(new BigDecimal("1.0"), results.get(colRatio));
                assertEquals(3, row.get(colX));
                assertEquals(3, row.get(colA));
                assertEquals(4, row.get(colB));
                assertEquals(DataRowState.Unchanged, row.state());
            }
        }
    }
    /** Several changed inputs and repeated references still compute a shared consumer only once. */
    @Test
    void limitsEvaluationToAffectedColumns() {
        try (var tbl = new DataTable()) {
            var colX = add(tbl, "X");
            var colY = add(tbl, "Y");
            var colA = add(tbl, "A");
            var colB = add(tbl, "B");
            var colSum = add(tbl, "Total");
            var colProbe = add(tbl, "Probe");
            var colOther = add(tbl, "Other");
            var plan = new ExpressionManager(tbl)
                    .withExpression(colSum, integer("A+B+Probe"))
                    .withExpression(colA, integer("X+X"))
                    .withExpression(colB, integer("X+Y"))
                    .withExpression(colOther, integer("1/0"));
            assertEquals(List.of(colA, colB), plan.getDependents(colX));
            assertEquals(List.of(colSum), plan.getDependents(colA));
            assertTrue(plan.hasDependents(colY));
            assertFalse(plan.hasDependents(colSum));
            var reads = new AtomicInteger();
            var results = plan.evaluateAffected(List.of(colX, colY, colX), col -> {
                if (col == colProbe) {
                    reads.incrementAndGet();
                    return 1;
                }
                if (col == colX || col == colY) {
                    return 2;
                }
                return fail("Read a stale computed value");
            });
            assertEquals(1, reads.get());
            assertEquals(Map.of(colA, 4, colB, 4, colSum, 9), results);
            assertTrue(plan.evaluateAffected(colOther, col -> fail()).isEmpty());
            assertTrue(plan.evaluateAffected(List.of(), col -> fail()).isEmpty());
        }
    }
    /** A fresh null masks the old stored value. Downstream reads see converted values. */
    @Test
    void stagesNullsAndConvertedValues() {
        try (var tbl = new DataTable()) {
            var colX = add(tbl, "X");
            var colA = add(tbl, "A");
            var colB = add(tbl, "B");
            var colC = add(tbl, "C");
            var plan = new ExpressionManager(tbl)
                    .withExpression(colA, integer("NULL"))
                    .withExpression(colB, integer("X / 2"))
                    .withExpression(colC, integer("ISNULL(A, 10) + B * 2"));
            var row = tbl.loadRow(5, 9, 8, 7);
            var results = plan.evaluateAll(row::get);
            assertTrue(results.containsKey(colA));
            assertNull(results.get(colA));
            assertEquals(2, results.get(colB));
            assertEquals(14, results.get(colC));
            assertEquals(9, row.get(colA));
            assertEquals(Map.of(colB, 2, colC, 13), plan.evaluateAffected(colX, row::get));
            assertThrows(UnsupportedOperationException.class, results::clear);
        }
    }
    /** No partial values are published or applied on failure, and subsequent evaluations still work. */
    @Test
    void leavesRowUntouchedOnFailure() {
        try (var tbl = new DataTable()) {
            var colX = add(tbl, "X");
            var colA = add(tbl, "A");
            var colB = add(tbl, "B");
            var row = tbl.loadRow(3, 2, 5);
            var plan = new ExpressionManager(tbl)
                    .withExpression(colA, integer("X-1"))
                    .withExpression(colB, integer("10/A"));
            var error = assertThrows(ExpressionEvaluationException.class,
                    () -> plan.evaluateAffected(colX, col -> 1));
            assertEquals("B", error.data().get("column"));
            assertEquals(2, error.position());
            assertEquals(3, row.get(colX));
            assertEquals(2, row.get(colA));
            assertEquals(5, row.get(colB));
            assertEquals(DataRowState.Unchanged, row.state());
            assertEquals(Map.of(colA, 2, colB, 5), plan.evaluateAll(row::get));
        }
    }

    //  ● Configuration
    /** Replacing and removing formulas only changes the new plan. */
    @Test
    void replacesAndRemovesExpressions() {
        try (var tbl = new DataTable()) {
            var colX = add(tbl, "X");
            var colY = add(tbl, "Y");
            var colA = add(tbl, "A");
            var colB = add(tbl, "B");
            var empty = new ExpressionManager(tbl);
            var old = empty.withExpression(colA, integer("X+1")).withExpression(colB, integer("A*2"));
            var next = old.withExpression(colA, integer("Y+2"));
            var removed = next.withoutExpression(colA);
            assertFalse(empty.hasExpressions());
            assertTrue(empty.evaluateAll(col -> fail()).isEmpty());
            assertTrue(old.isComputed(colA));
            assertTrue(old.hasDependents(colX));
            assertFalse(next.hasDependents(colX));
            assertTrue(next.hasDependents(colY));
            assertFalse(removed.isComputed(colA));
            assertTrue(removed.hasDependents(colA));
            assertFalse(removed.hasDependents(colY));
            assertEquals(Map.of(colA, 4, colB, 8), old.evaluateAll(col -> 3));
            assertEquals(Map.of(colA, 5, colB, 10), next.evaluateAll(col -> 3));
            assertEquals(Map.of(colB, 6), removed.evaluateAffected(colA, col -> 3));
            assertFalse(removed.withoutExpression(colB).hasExpressions());
            assertSame(removed, removed.withoutExpression(colA));
            assertThrows(UnsupportedOperationException.class, old.evaluationOrder()::clear);
            assertThrows(UnsupportedOperationException.class, old.getDependents(colX)::clear);
        }
    }
    /** Reports only the cycle, excluding a dependent column that appears earlier in the schema. */
    @Test
    void rejectsIndirectCycles() {
        try (var tbl = new DataTable()) {
            var colResult = add(tbl, "Result");
            var colA = add(tbl, "A");
            var colB = add(tbl, "B");
            var colC = add(tbl, "C");
            var plan = new ExpressionManager(tbl)
                    .withExpression(colResult, integer("A*2"))
                    .withExpression(colA, integer("B+1"))
                    .withExpression(colB, integer("C+1"))
                    .withExpression(colC, integer("1"));
            var error = assertThrows(ExpressionCycleException.class,
                    () -> plan.withExpression(colC, integer("IIF(TRUE,1,A)")));
            assertEquals(List.of("A", "B", "C", "A"), error.path());
            assertTrue(error.getMessage().contains("A -> B -> C -> A"));
            assertThrows(UnsupportedOperationException.class, error.path()::clear);
            assertThrows(ExpressionCycleException.class, () -> plan.withExpression(colB, integer("A")));
            assertThrows(ExpressionEvaluationException.class, () -> plan.withExpression(colC, integer("c")));
            assertThrows(ExpressionEvaluationException.class, () -> plan.withExpression(colC, integer("Missing")));
            assertEquals(6, plan.evaluateAll(col -> fail()).get(colResult));
        }
    }
    /** Caller-owned bindings cannot alter the manager, even if rebound to another table. */
    @Test
    void isolatesBindingsAndChecksOwnership() {
        try (var tbl = new DataTable(); var tblOther = new DataTable()) {
            var colX = add(tbl, "X");
            var colA = add(tbl, "A");
            var colOther = add(tblOther, "X");
            var expression = integer("X");
            var plan = new ExpressionManager(tbl).withExpression(colA, expression);
            assertFalse(expression.isBound());
            expression.bind(tblOther);
            assertEquals(4, plan.evaluateAll(col -> col == colX ? 4 : fail()).get(colA));
            assertThrows(IllegalArgumentException.class, () -> plan.withExpression(colOther, integer("1")));
            assertThrows(IllegalArgumentException.class, () -> plan.withoutExpression(colOther));
            assertThrows(IllegalArgumentException.class, () -> plan.evaluateAffected(colOther, col -> 1));
            tbl.removeColumn(colX);
            add(tbl, "X");
            assertThrows(IllegalStateException.class, () -> plan.evaluateAll(col -> 1));
        }
    }
}
