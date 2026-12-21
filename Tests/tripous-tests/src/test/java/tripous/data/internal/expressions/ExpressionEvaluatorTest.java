/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data.internal.expressions;

import org.junit.jupiter.api.Test;
import tripous.data.DataFieldType;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static tripous.data.internal.expressions.ExpressionParser.parse;

/** Covers .NET reference cases and deliberate Tripous expression semantics. */
class ExpressionEvaluatorTest {
    private final ExpressionEvaluator evaluator = new ExpressionEvaluator(Map.of(
            "I", 5, "L", 7L, "D", new BigDecimal("2.5"), "F", 2.5, "Z", 0,
            "Name", "Theo", "Unit Price", new BigDecimal("1.45"), "Flag", -2));

    //  ● Helpers
    /** Evaluates a parsed expression without a destination type. */
    private Object eval(String source) {
        return evaluator.evaluate(parse(source));
    }
    /** Evaluates a parsed expression with a destination type. */
    private Object eval(String source, DataFieldType target) {
        return evaluator.evaluate(parse(source), target);
    }
    /** Requires a diagnostic at the failing operator, literal or function. */
    private ExpressionEvaluationException failure(String source, int offset) {
        var error = assertThrows(ExpressionEvaluationException.class, () -> eval(source), source);
        assertEquals(offset, error.position(), source);
        assertEquals(offset, error.data().get("position"));
        assertTrue(error.getMessage().endsWith("position " + (offset + 1) + "."));
        assertNotNull(error.getCause());
        return error;
    }

    //  ● Numeric behavior
    /** Both the result and the Java wrapper class must match the promotion rules. */
    @Test
    void promotesNumbers() {
        assertEquals(10, eval("I+I"));
        assertEquals(12L, eval("I+L"));
        assertEquals(new BigDecimal("7.5"), eval("I+D"));
        assertEquals(new BigDecimal("9.5"), eval("D+L"));
        assertEquals(5.0, eval("D+F"));
        assertEquals(5.0 / 7, eval("I/L"));
        assertEquals(new BigDecimal("2"), eval("I/D"));
        assertEquals(1.0, eval("D/F"));
        assertEquals(5L, eval("I%L"));
        assertEquals(5, eval("I%2*4"));
        assertEquals(-1, eval("-I%2"));
        assertEquals(-7L, eval("-L"));
        assertEquals(-1.25, eval("-.5*D"));
        assertEquals(new BigDecimal("-1.25"), eval("-0.5*D"));
        assertEquals(2147483648L, eval("2147483648"));
        assertEquals(125.0, eval("+1.25e2"));
        assertEquals(new BigDecimal("7.25"), eval("i * [unit price]"));
    }
    /** Division uses DECIMAL128 while other operations retain all decimal digits. */
    @Test
    void keepsDecimalPrecision() {
        assertEquals(new BigDecimal("0.3333333333333333333333333333333333"), eval("1.0 / 3"));
        assertEquals(new BigDecimal("0.6666666666666666666666666666666667"), eval("2.0 / 3"));
        assertEquals(new BigDecimal("123456789012345678901234567890123456789.5"),
                eval("123456789012345678901234567890123456789.0 + 0.5"));
        assertEquals(new BigDecimal("0.02"), eval("0.1 * 0.2"));
    }
    /** Invalid operations fail before producing non-finite numbers or wrapped integers. */
    @Test
    void checksArithmetic() {
        for (String source : new String[]{"I/Z", "L/Z", "D/Z", "F/Z", "Z/Z", "I%Z", "L%Z", "I/-0.0", "F/-.0"}) {
            assertInstanceOf(ArithmeticException.class, failure(source, 1).getCause());
        }
        failure("D%I", 1);
        failure("F%I", 1);
        failure("2147483647 + 1", 11);
        failure("9223372036854775807 + 1", 20);
        failure("50000*50000", 5);
        failure("1e308 * 10", 6);
        failure("1e999", 0);
        failure("-(0-2147483647-1)", 0);
        failure("I + (D / Z) * 2", 7);
        assertNull(eval("NULL / Z"));
        assertNull(eval("I % NULL"));
    }
    /** Conversion applies HALF_EVEN once and rejects narrowing overflow. */
    @Test
    void convertsFinalResults() {
        assertEquals(2, eval("I/2", DataFieldType.Integer));
        assertEquals(4, eval("L/2", DataFieldType.Integer));
        assertEquals(-2, eval("-I/2", DataFieldType.Integer));
        assertEquals(-4L, eval("-L/2", DataFieldType.Int64));
        assertEquals(5, eval("I/2 * 2", DataFieldType.Integer));
        assertEquals(4, eval("D+1", DataFieldType.Integer));
        assertEquals(12, eval("'12'", DataFieldType.Integer));
        assertEquals(new BigDecimal("2.5"), eval("I/2", DataFieldType.Decimal));
        assertEquals(5.0, eval("I", DataFieldType.Double));
        assertEquals("5", eval("I", DataFieldType.String));
        assertEquals(1, eval("I=5", DataFieldType.Integer));
        assertEquals(0L, eval("I=6", DataFieldType.Int64));
        assertNull(eval("NULL", DataFieldType.Boolean));
        assertThrows(ExpressionEvaluationException.class, () -> eval("2147483647.5", DataFieldType.Integer));
        assertThrows(ExpressionEvaluationException.class, () -> eval("9223372036854775808.0", DataFieldType.Int64));
        assertThrows(ExpressionEvaluationException.class, () -> eval("'invalid'", DataFieldType.Integer));
    }

    //  ● Conditions
    /** Verifies all nine pairs for both operators, including both orders of unknown operands. */
    @Test
    void usesThreeValuedLogic() {
        String[] inputs = {"TRUE", "FALSE", "NULL"};
        Boolean[][] and = {{true, false, null}, {false, false, false}, {null, false, null}};
        Boolean[][] or = {{true, true, true}, {true, false, null}, {true, null, null}};
        for (int i = 0; i < inputs.length; i++) {
            for (int j = 0; j < inputs.length; j++) {
                assertEquals(and[i][j], eval(inputs[i] + " AND " + inputs[j]));
                assertEquals(or[i][j], eval(inputs[i] + " OR " + inputs[j]));
            }
        }
        assertNull(eval("NOT NULL"));
        assertEquals(false, eval("FALSE AND (1/0=0)"));
        assertEquals(true, eval("TRUE OR (1/0=0)"));
    }
    /** Comparisons preserve unknown and handle decimal scales, signed zero and mixed types. */
    @Test
    void comparesValues() {
        assertNull(eval("NULL = NULL"));
        assertNull(eval("NULL <> 5"));
        assertNull(eval("NULL + Name"));
        assertEquals(true, eval("NULL IS NULL"));
        assertEquals(false, eval("NULL IS NOT NULL"));
        assertEquals(true, eval("I IS NOT NULL"));
        assertEquals(true, eval("D = 2.50 AND F >= D AND I < L AND L <= 7"));
        assertEquals(true, eval("Name = 'theo' AND I <> '6' AND I > 3"));
        assertEquals(true, eval("-0e0 = 0.0"));
        assertEquals(true, eval("9007199254740993 > 9007199254740992"));
    }
    /** Nonzero integral flags are true in conditions and use canonical Boolean column storage. */
    @Test
    void convertsFlags() {
        assertEquals("Active", eval("IIF(Flag,'Active','Inactive')"));
        assertEquals("Inactive", eval("IIF(Z,'Active','Inactive')"));
        assertEquals(1, eval("Flag", DataFieldType.Boolean));
        assertEquals(0, eval("Z", DataFieldType.Boolean));
        assertEquals(1, eval("NOT Z", DataFieldType.Boolean));
        assertEquals(true, eval("Flag AND L"));
        failure("IIF(D,1,2)", 0);
    }

    //  ● Functions
    /** Branches with constant failures or unreadable columns must never run when not selected. */
    @Test
    void evaluatesOnlyNeededBranches() {
        assertEquals(1, eval("IIF(TRUE,1,1.0/0)"));
        assertEquals(2, eval("IIF(NULL,1/0,2)"));
        assertEquals(5, eval("ISNULL(I,D/Z)"));
        assertEquals(0, eval("IIF(Z<>0,D/Z,0)"));
        assertEquals(new BigDecimal("2.5"), eval("ISNULL(NULL,D)"));
        assertNull(eval("ISNULL(NULL,NULL)"));
        var unused = new ExpressionEvaluator(name -> fail("Unexpected read of " + name));
        assertEquals(1, unused.evaluate(parse("IIF(TRUE,ISNULL(1,X),Y)")));
        failure("IIF(FALSE,1,1/0)", 13);
    }
    /** SUBSTRING follows one-based .NET positions and clips at the end of the string. */
    @Test
    void handlesText() {
        assertEquals(4, eval("LEN(Name)"));
        assertEquals("Theo 5", eval("TRIM('  ' + Name + ' ') + ' ' + I"));
        assertEquals("he", eval("SUBSTRING(Name,2,2)"));
        assertEquals("eo", eval("SUBSTRING(Name,3,2147483647)"));
        assertEquals("", eval("SUBSTRING(Name,5,1)"));
        assertNull(eval("SUBSTRING(Name,6,1)"));
        assertNull(eval("SUBSTRING(Name,NULL,1)"));
        assertNull(eval("TRIM(NULL)"));
        assertNull(eval("LEN(NULL)"));
        failure("SUBSTRING(Name,0,1)", 0);
        failure("SUBSTRING(Name,1,-1)", 0);
        failure("LEN(I)", 0);
    }

    //  ● Value sources
    /** Reuses an AST with changing input and distinguishes absent names from null values. */
    @Test
    void resolvesColumns() {
        var values = new HashMap<String, Object>();
        values.put("Price", null);
        var live = new ExpressionEvaluator(values::get);
        var snapshot = new ExpressionEvaluator(values);
        var node = parse("ISNULL(Price,0) * 2");
        assertEquals(0, live.evaluate(node));
        values.put("Price", 3);
        assertEquals(6, live.evaluate(node));
        assertEquals(0, snapshot.evaluate(node));
        failure("I + Missing", 4);
        assertThrows(IllegalArgumentException.class, () -> new ExpressionEvaluator(Map.of("A", 1, "a", 2)));
        var date = LocalDate.of(2026, 12, 21);
        var dates = new ExpressionEvaluator(Map.of("Today", date, "Tomorrow", date.plusDays(1),
                "Time", LocalDateTime.of(2026, 12, 21, 12, 0)));
        assertEquals(true, dates.evaluate(parse("Today < Tomorrow")));
        assertEquals(date, dates.evaluate(parse("Today"), DataFieldType.Date));
        assertEquals(date.atTime(12, 0), dates.evaluate(parse("Time"), DataFieldType.DateTime));
    }
    /** Iterative left-chain evaluation avoids recursion proportional to the number of additions. */
    @Test
    void handlesLongChains() {
        assertEquals(20001, eval("1" + "+1".repeat(20000)));
    }
}
