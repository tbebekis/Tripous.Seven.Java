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
import tripous.data.MemTable;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;
import static tripous.data.internal.expressions.ExpressionParser.parse;

/** Exercises the System.Data predicates and the inclusive Tripous range extension. */
class ExpressionPredicateTest {
    private final ExpressionEvaluator evaluator = new ExpressionEvaluator(Map.of("X", "ABC ", "N", 2));

    //  ● Private methods
    /** Evaluates a predicate without coercing unknown to false. */
    private Object eval(String source) {
        return evaluator.evaluate(parse(source));
    }

    //  ● LIKE
    /** Checks edge wildcards, literal underscores, padding, brackets and Unicode. */
    @Test
    void matchesPatterns() {
        for (String pattern : List.of("abc", "A%", "*bc", "*b%", "**b**", "%", "a[b]c", "%c ")) {
            assertEquals(true, eval("X LIKE '" + pattern + "'"), pattern);
            assertEquals(false, eval("X NOT LIKE '" + pattern + "'"), pattern);
        }
        assertEquals(false, eval("X LIKE 'A_C'"));
        assertEquals(false, eval("X LIKE 'ABC %'"));
        assertEquals(false, eval("X LIKE '% %'"));
        assertEquals(true, eval("'a_%*[]' LIKE 'a_[%][*][[][]]'"));
        assertEquals(true, eval("'Οδυσσεύς' LIKE '*ΕΎΣ'"));
        assertEquals(true, eval("'α\u0301λφα' LIKE 'Ά%'"));
        assertEquals(false, eval("'άλφα' LIKE 'Α%'"));
        assertEquals(true, eval("X LIKE 'a' + '%'"));
        assertNull(eval("NULL NOT LIKE 'A%'"));
        assertNull(eval("NULL LIKE NULL"));
    }
    /** Reports unsupported pattern syntax and invalid types at the operator. */
    @Test
    void rejectsInvalidPatterns() {
        for (String source : List.of("X LIKE 'a%b'", "X LIKE 'a**c'", "X LIKE 'a[bc]'", "X LIKE '['",
                "X LIKE '[]'", "N LIKE '2'", "X LIKE NULL", "X LIKE 1")) {
            assertEquals(2, assertThrows(ExpressionEvaluationException.class, () -> eval(source), source).position());
        }
    }

    //  ● IN
    /** Null candidates are skipped, but a null left operand produces unknown. */
    @Test
    void matchesConstantExpressions() {
        assertEquals(true, eval("N IN (1, 1 + 1, -3)"));
        assertEquals(true, eval("N IN (NULL, LEN('xx'))"));
        assertEquals(true, eval("X IN ('abc', 'xyz')"));
        assertEquals(false, eval("N IN (1, NULL)"));
        assertEquals(true, eval("N NOT IN (1, NULL)"));
        assertEquals(true, eval("NOT N IN (NULL)"));
        assertNull(eval("NULL IN (1, 2)"));
        assertNull(eval("NULL NOT IN (1, 2)"));
        assertEquals(true, eval("N IN (2, 1 / 0)"));
        assertEquals(true, eval("N IN (IIF(1 IN (1), 2, 0))"));
    }
    /** All list entries must be constant, even inside unreachable branches. */
    @Test
    void checksListSyntax() {
        for (String source : List.of("N IN ()", "N IN 1", "N IN (1,)", "N IN (1", "N IN (N)",
                "N NOT IN (LEN(X))", "N IN (IIF(TRUE, 1, [N]))", "N IN (1 IN (2), X)", "N NOT = 2")) {
            assertThrows(ExpressionSyntaxException.class, () -> parse(source), source);
        }
        assertEquals(9, assertThrows(ExpressionSyntaxException.class, () -> parse("N IN (1, X)")).position());
    }

    //  ● BETWEEN
    /** Separates the range AND from logical AND and checks inclusive bounds. */
    @Test
    void groupsRanges() {
        assertEquals(true, eval("N BETWEEN 1+1 AND 4 AND X LIKE 'a%'"));
        assertEquals(true, eval("N BETWEEN 1 AND 2 OR FALSE"));
        assertEquals(true, eval("N NOT BETWEEN 3 AND 1"));
        assertEquals(true, eval("NOT N BETWEEN 0 AND 1"));
        assertEquals(false, eval("(N + 1) NOT BETWEEN 3 AND 3"));
        assertEquals(true, eval("X BETWEEN 'abc' AND 'z'"));
        assertEquals(true, eval("N BETWEEN 1 AND 2 IS NOT NULL"));
        for (String source : List.of("N BETWEEN", "N BETWEEN 1", "N BETWEEN 1 AND", "N BETWEEN 1,2")) {
            assertThrows(ExpressionSyntaxException.class, () -> parse(source), source);
        }
    }
    /** A decisive false comparison overrides an unknown bound and skips an unnecessary upper bound. */
    @Test
    void evaluatesOperandOnce() {
        var reads = new AtomicInteger();
        var live = new ExpressionEvaluator(name -> reads.incrementAndGet());
        assertEquals(true, live.evaluate(parse("N BETWEEN 1 AND 1")));
        assertEquals(1, reads.get());
        assertNull(eval("NULL BETWEEN 1 AND 2"));
        assertNull(eval("N NOT BETWEEN NULL AND 3"));
        assertNull(eval("N BETWEEN 1 AND NULL"));
        assertEquals(false, eval("N BETWEEN NULL AND 1"));
        assertEquals(true, eval("N NOT BETWEEN 3 AND NULL"));
        assertEquals(false, eval("N BETWEEN 3 AND 1/0"));
    }

    //  ● Date literals
    /** Date-only values compare at midnight against a local timestamp in either direction. */
    @Test
    void parsesInvariantDates() {
        var day = LocalDate.of(2026, 12, 22);
        assertEquals(day, eval("#2026-12-22#"));
        assertEquals(day, eval("#12/22/2026#"));
        assertEquals(day.atTime(14, 30), eval("#2026-12-22 14:30#"));
        assertEquals(day.atTime(14, 30, 45), eval("#2026-12-22T14:30:45#"));
        assertEquals(day.atStartOfDay(), evaluator.evaluate(parse("#2026-12-22#"), DataFieldType.DateTime));
        assertEquals(true, eval("#01/02/2026# = #2026-01-02 00:00#"));
        assertEquals(true, eval("#2026-01-02 00:01# > #1/2/2026#"));
        assertEquals(true, eval("#2024-02-29# IN (#02/29/2024 00:00#)"));
        assertEquals(false, eval("#2026-12-22 01:00# BETWEEN #2026-01-01# AND #2026-12-22#"));
        assertThrows(ExpressionEvaluationException.class, () -> eval("#2026-12-22# = '2026-12-22'"));
    }
    /** Invalid dates are rejected before evaluating a row, including in an unused branch. */
    @Test
    void rejectsInvalidDates() {
        for (String value : List.of("##", "#2026-02-29#", "#0000-01-01#", "#22/12/2026#", "#2026-12-22 24:00#",
                "#2026-12-22T10:00Z#", "#2026-12-22 10:60#", "#2026-12-22")) {
            var error = assertThrows(ExpressionSyntaxException.class, () -> parse("IIF(TRUE, 1, " + value + ")"), value);
            assertEquals(13, error.position());
        }
    }

    //  ● Table evaluation
    /** Date columns can supply constants to dependent timestamp calculations. */
    @Test
    void computesTypedDates() {
        try (var tbl = new MemTable()) {
            tbl.setLocale(Locale.forLanguageTag("el-GR"));
            var colDay = new DataColumn<>("Day", LocalDate.class);
            colDay.setExpression("#01/02/2026#");
            tbl.addColumn(colDay);
            var colTime = new DataColumn<>("Stamp", LocalDateTime.class);
            colTime.setExpression("Day");
            tbl.addColumn(colTime);
            var row = tbl.loadRow(null, null);
            assertEquals(LocalDate.of(2026, 1, 2), row.get(colDay));
            assertEquals(row.get(colDay).atStartOfDay(), row.get(colTime));
            colTime.setExpression("#2026-01-02 12:34:56#");
            assertEquals(row.get(colDay).atTime(12, 34, 56), row.getOriginal(colTime));
            assertThrows(ExpressionSyntaxException.class, () -> colTime.setExpression("#2026-02-29#"));
            assertEquals(row.getOriginal(colTime), row.get(colTime));
        }
    }
    /** Rebinds both bounds and the pattern on copy, with incremental edits and staged locale changes. */
    @Test
    void tracksAllDependencies() {
        try (var tbl = new MemTable()) {
            tbl.addColumn(new DataColumn<>("Name", String.class));
            tbl.addColumn(new DataColumn<>("Pattern", String.class));
            tbl.addColumn(new DataColumn<>("StartDate", LocalDate.class));
            tbl.addColumn(new DataColumn<>("EndDate", LocalDateTime.class));
            var colMatch = new DataColumn<>("Match", Integer.class);
            colMatch.setExpression("Name LIKE Pattern AND #2026-12-22# BETWEEN StartDate AND EndDate");
            tbl.addColumn(colMatch);
            var day = LocalDate.of(2026, 12, 22);
            var row = tbl.loadRow("Istanbul", "i%", day, day.atStartOfDay(), null);
            assertEquals(1, row.get(colMatch));
            row.set("StartDate", day.plusDays(1));
            assertEquals(0, row.get(colMatch));
            row.set("StartDate", day);
            row.set("EndDate", day.atStartOfDay().minusSeconds(1));
            assertEquals(0, row.get(colMatch));
            row.set("EndDate", day.atStartOfDay());
            assertEquals(1, row.get(colMatch));
            tbl.setLocale(Locale.forLanguageTag("tr-TR"));
            assertEquals(0, row.getOriginal(colMatch));
            assertEquals(0, row.get(colMatch));
            row.set("Pattern", "ı%");
            assertEquals(1, row.get(colMatch));
            assertThrows(ExpressionEvaluationException.class, () -> row.set("Pattern", "ı%l"));
            assertEquals("ı%", row.get("Pattern"));
            try (var tblCopy = tbl.copy()) {
                tblCopy.setCaseSensitive(true);
                assertEquals(0, tblCopy.rows().getFirst().get("Match"));
                assertEquals(1, row.get(colMatch));
            }
        }
    }
}
