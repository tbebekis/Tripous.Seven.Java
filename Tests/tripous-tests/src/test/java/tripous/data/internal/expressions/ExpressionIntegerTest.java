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
import java.util.Locale;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static tripous.data.internal.expressions.ExpressionParser.parse;

/** Guards exact numeric selection and integral promotion in the expression engine. */
class ExpressionIntegerTest {
    //  ● Literals and conversion
    /** The magnitude of Long.MIN_VALUE exceeds Long.MAX_VALUE before unary minus is applied. */
    @Test
    void keepsLargeIntegerLiteralsExact() {
        var evaluator = new ExpressionEvaluator(Map.of());
        assertEquals(1, evaluator.evaluate(parse("000000000000000000001")));
        assertEquals(Integer.MAX_VALUE, evaluator.evaluate(parse("2147483647")));
        assertEquals(2147483648L, evaluator.evaluate(parse("2147483648")));
        assertEquals(Long.MAX_VALUE, evaluator.evaluate(parse("9223372036854775807")));
        assertEquals(new BigDecimal("9223372036854775808"), evaluator.evaluate(parse("9223372036854775808")));
        assertEquals(BigDecimal.valueOf(Long.MIN_VALUE), evaluator.evaluate(parse("-9223372036854775808")));
        assertEquals(Long.MIN_VALUE, evaluator.evaluate(parse("-9223372036854775808"), DataFieldType.Int64));
        assertEquals(BigDecimal.ONE, evaluator.evaluate(parse("9223372036854775809 - 9223372036854775808")));
        assertEquals(false, evaluator.evaluate(parse("9223372036854775808 = 9223372036854775807")));
        assertEquals(true, evaluator.evaluate(parse("-9223372036854775809 < -9223372036854775808")));
        String digits = "9".repeat(350);
        assertEquals(new BigDecimal(digits), evaluator.evaluate(parse(digits)));
    }
    /** Exact integer tokens still obey the range of their destination and checked arithmetic. */
    @Test
    void rejectsOverflowAtConversion() {
        var evaluator = new ExpressionEvaluator(Map.of());
        for (String text : List.of("9223372036854775808", "-9223372036854775809", "9".repeat(350))) {
            var error = assertThrows(ExpressionEvaluationException.class,
                    () -> evaluator.evaluate(parse(text), DataFieldType.Int64));
            assertInstanceOf(ArithmeticException.class, error.getCause());
        }
        assertThrows(ExpressionEvaluationException.class, () -> evaluator.evaluate(parse("9223372036854775807 + 1")));
        assertInstanceOf(Double.class, evaluator.evaluate(parse("1e3")));
        assertThrows(ExpressionEvaluationException.class, () -> evaluator.evaluate(parse("1e999")));
    }

    //  ● Selection
    /** A filter must distinguish both keys regardless of source order or table culture. */
    @Test
    void separatesAdjacentKeys() {
        long limit = 1L << 53;
        long[][] pairs = {
                {Long.MIN_VALUE, Long.MIN_VALUE + 1},
                {Long.MAX_VALUE, Long.MAX_VALUE - 1},
                {limit, limit + 1},
                {-limit, -limit - 1}
        };
        for (String tag : List.of("en-US", "el-GR", "sv-SE", "ar-EG")) {
            for (long[] pair : pairs) {
                long key = pair[0];
                long neighbor = pair[1];
                try (var tbl = new DataTable()) {
                    tbl.setLocale(Locale.forLanguageTag(tag));
                    tbl.addColumn(new DataColumn<>("K", Long.class));
                    tbl.addColumn(new DataColumn<>("Zone", Integer.class));
                    var colMatch = new DataColumn<>("Matches", Integer.class);
                    colMatch.setExpression("K = " + key);
                    tbl.addColumn(colMatch);
                    var other = tbl.loadRow(neighbor, 1, null);
                    var target = tbl.loadRow(key, 1, null);
                    var secondZone = tbl.loadRow(key, 2, null);
                    assertEquals(List.of(target, secondZone), tbl.selectRows("[K] = " + key), tag + " " + key);
                    assertEquals(List.of(other), tbl.selectRows(neighbor + " = K"));
                    assertEquals(List.of(other), tbl.selectRows("K NOT IN (" + key + ")"));
                    assertEquals(List.of(target, secondZone), tbl.selectRows("K BETWEEN " + key + " AND " + key));
                    assertEquals(0, other.get(colMatch));
                    assertEquals(1, target.get(colMatch));
                    var ds = tbl.defaultView();
                    ds.setRowFilter("[K] = " + key + " AND [Zone] = 1");
                    assertEquals(List.of(target), ds.rows());
                    other.set("K", key);
                    assertEquals(List.of(other, target), ds.rows());
                    tbl.rejectChanges();
                    assertEquals(List.of(target), ds.rows());
                }
            }
        }
    }

    //  ● Narrow signed integers
    /** Widen before unary signs and arithmetic, keeping nulls and signed extrema intact. */
    @Test
    void promotesNarrowOperands() {
        var evaluator = new ExpressionEvaluator(Map.of("B", Byte.MIN_VALUE, "S", Short.MIN_VALUE));
        assertEquals(-128, evaluator.evaluate(parse("B")));
        assertEquals(-32768, evaluator.evaluate(parse("S")));
        assertEquals(128, evaluator.evaluate(parse("-B")));
        assertEquals(32768, evaluator.evaluate(parse("-S")));
        assertEquals(-32896, evaluator.evaluate(parse("B + S")));
        assertEquals(256.0, evaluator.evaluate(parse("S / B")));
        assertEquals(0, evaluator.evaluate(parse("S % B")));
        assertEquals(true, evaluator.evaluate(parse("B IN (-128, 127) AND S BETWEEN -32768 AND 32767")));
    }
    /** Filters and calculated columns read promoted values without altering the source storage. */
    @Test
    void preservesNarrowColumnStorage() {
        try (var tbl = new DataTable()) {
            var colByte = new DataColumn<>("B", Byte.class);
            var colShort = new DataColumn<>("S", Short.class);
            var colTotal = new DataColumn<>("Total", Integer.class);
            tbl.addColumn(colByte);
            tbl.addColumn(colShort);
            colTotal.setExpression("B + S");
            tbl.addColumn(colTotal);
            var match = tbl.loadRow(Byte.MAX_VALUE, Short.MAX_VALUE, null);
            tbl.loadRow((byte) 0, (short) 0, null);
            var missing = tbl.loadRow(null, null, null);
            assertEquals(32894, match.get(colTotal));
            assertNull(missing.get(colTotal));
            assertEquals(List.of(match), tbl.selectRows("B AND S"));
            var ds = tbl.defaultView();
            ds.setRowFilter("[B] = 127 AND [S] = 32767");
            assertEquals(List.of(match), ds.rows());
            match.set(colByte, (byte) -1);
            assertTrue(ds.rows().isEmpty());
            assertEquals(32766, match.get(colTotal));
            assertEquals(Byte.MAX_VALUE, match.getOriginal(colByte));
            assertEquals(Short.MAX_VALUE, match.get(colShort));
            assertEquals(List.of(match), tbl.selectRows("B AND S"));
        }
    }
}
