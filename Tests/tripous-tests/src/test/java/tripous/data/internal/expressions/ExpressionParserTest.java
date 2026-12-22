/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data.internal.expressions;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;
import static tripous.data.internal.expressions.ExpressionNode.*;
import static tripous.data.internal.expressions.ExpressionParser.parse;
import static tripous.data.internal.expressions.ExpressionTokenKind.*;

/** Checks tree structure separately from type conversion and evaluation. */
class ExpressionParserTest {
    //  ● Helpers
    /** Displays the grouping of every operator without relying on evaluation. */
    private static String tree(ExpressionNode node) {
        return switch (node) {
            case DateNode date -> date.value().toString();
            case PredicateNode test -> "(" + tree(test.operand()) + (test.negated() ? " NOT " : " ")
                    + test.token().text() + test.arguments().stream().map(ExpressionParserTest::tree).toList() + ")";
            case ConstantNode value -> value.token().text();
            case ColumnNode column -> column.token().text();
            case UnaryNode unary -> "(" + unary.token().text() + " " + tree(unary.operand()) + ")";
            case BinaryNode binary -> "(" + tree(binary.left()) + " " + binary.token().text()
                    + " " + tree(binary.right()) + ")";
            case NullTestNode test -> "(" + tree(test.operand()) + (test.negated() ? " IS NOT NULL)" : " IS NULL)");
            case FunctionNode call -> call.function().name() + call.arguments().stream()
                    .map(ExpressionParserTest::tree).toList();
        };
    }
    /** Verifies the source position of the first unexpected token. */
    private static void checkError(String text, int offset) {
        var error = assertThrows(ExpressionSyntaxException.class, () -> parse(text), text);
        assertEquals(offset, error.position(), text);
    }

    //  ● Arithmetic
    /** Matches .NET ordering for remainder, multiplication and division. */
    @Test
    void groupsArithmetic() {
        assertEquals("(X % (2 * 4))", tree(parse("X % 2 * 4")));
        assertEquals("((X % 2) * 4)", tree(parse("(X % 2) * 4")));
        assertEquals("(X + (2 % 4))", tree(parse("X + 2 % 4")));
        assertEquals("((X / 2) * 3)", tree(parse("X/2*3")));
        assertEquals("((X - Y) - Z)", tree(parse("X-Y-Z")));
        assertEquals("(A + (B * (C - D)))", tree(parse("A+B*(C-D)")));
    }
    /** Unary signs bind more tightly than arithmetic and keep exponent signs intact. */
    @Test
    void bindsSigns() {
        assertEquals("((- (- X)) * (+ 1E-2))", tree(parse("--X * +1E-2")));
        assertEquals("(X - (- (A + B)))", tree(parse("X - -(A+B)")));
    }
    /** Numeric conversion belongs to the evaluator. */
    @Test
    void preservesLiterals() {
        assertEquals(new ConstantNode(new ExpressionToken(DecimalLiteral, "0.50", 1, 5)), parse(" 0.50 "));
        assertEquals(new ConstantNode(new ExpressionToken(StringLiteral, "O'Brien", 0, 10)), parse("'O''Brien'"));
        assertEquals(RealLiteral, parse(".5").token().kind());
        assertEquals(Null, parse("NuLl").token().kind());
        assertEquals(IntegerLiteral, parse("999999999999999999999999").token().kind());
    }

    //  ● Predicates
    /** Comparisons precede IS, followed by NOT, AND and OR. */
    @Test
    void groupsConditions() {
        assertEquals("((NOT (X = 5)) OR (Y AND (NOT (Z IS NULL))))",
                tree(parse("NOT X=5 OR Y AND NOT Z IS NULL")));
        assertEquals("((X = 5) IS NOT NULL)", tree(parse("X = 5 is not null")));
        assertEquals("((X IS NULL) = TRUE)", tree(parse("(X IS NULL) = TRUE")));
        assertEquals("((X = 5) = TRUE)", tree(parse("X=5=TRUE")));
        assertEquals("(NOT (NOT TRUE))", tree(parse("NOT NOT TRUE")));
        assertInstanceOf(BinaryNode.class, parse("X = NULL"));
        assertInstanceOf(NullTestNode.class, parse("X IS NULL"));
    }
    /** Infix NOT belongs to the predicate and a range consumes exactly one separator. */
    @Test
    void groupsPredicates() {
        assertEquals("(((X + 1) NOT BETWEEN[2, (Y * 3)]) AND (Z IN[1, 2]))",
                tree(parse("X + 1 NOT BETWEEN 2 AND Y * 3 AND Z IN (1, 2)")));
        assertEquals("(NOT (Name LIKE[(Code + %)]))", tree(parse("NOT Name LIKE Code + '%'")));
        assertEquals("(D IN[2026-01-02, 2026-01-03])", tree(parse("D IN (#1/2/2026#, #2026-01-03#)")));
    }
    /** Unresolved column names survive parsing with their exact source coordinates. */
    @Test
    void retainsSourceLocations() {
        var binary = assertInstanceOf(BinaryNode.class, parse("  [Unit Price] * Quantity"));
        assertEquals(new ExpressionToken(Multiply, "*", 15, 16), binary.token());
        assertEquals(new ColumnNode(new ExpressionToken(QuotedIdentifier, "Unit Price", 2, 14)), binary.left());
        assertEquals(new ColumnNode(new ExpressionToken(Identifier, "Quantity", 17, 25)), binary.right());
        assertInstanceOf(ColumnNode.class, parse("LEN"));
        assertInstanceOf(ColumnNode.class, parse("[NULL]"));
    }

    //  ● Functions
    /** Nested calls retain argument order and cannot be mutated after construction. */
    @Test
    void buildsNestedCalls() {
        var call = assertInstanceOf(FunctionNode.class,
                parse("iIf(LEN(trim(Name))>0, SUBSTRING(Name,1,2), IsNull(Code,'?'))"));
        assertEquals(ExpressionFunction.Iif, call.function());
        assertEquals("Iif[(Len[Trim[Name]] > 0), Substring[Name, 1, 2], IsNull[Code, ?]]", tree(call));
        assertThrows(UnsupportedOperationException.class, () -> call.arguments().clear());
        assertEquals("Len[Name]", tree(parse("[LEN](Name)")));
        assertEquals("Iif[(Quantity > 10), 0.15, 0]", tree(parse("IIF(Quantity > 10, 0.15, 0)")));
    }
    /** A call must have a supported name, separators and the exact argument count. */
    @Test
    void rejectsInvalidCalls() {
        checkError("  SUM(X)", 2);
        checkError("LEN()", 4);
        checkError("LEN(X,Y)", 5);
        checkError("TRIM(X", 6);
        checkError("ISNULL(X)", 8);
        checkError("IIF(A,,C)", 6);
        checkError("IIF(A,B,)", 8);
        checkError("SUBSTRING(X 1,2)", 12);
    }

    //  ● Diagnostics
    /** No partial expression is accepted. */
    @Test
    void rejectsIncompleteOrTrailingInput() {
        checkError("", 0);
        checkError("  ", 2);
        checkError("()", 1);
        checkError("X + ", 4);
        checkError("X + * Y", 4);
        checkError("(X + Y", 6);
        checkError("X)", 1);
        checkError("X Y", 2);
        checkError("1,5", 1);
        checkError("X IS TRUE", 5);
        checkError("X IS NOT", 8);
        checkError("X IS (NULL)", 5);
        checkError("X IS NULL = TRUE", 10);
        checkError("X + 'bad", 4);
    }
    /** Excessive recursion produces a syntax diagnostic before the Java stack is exhausted. */
    @Test
    void limitsRecursiveNesting() {
        assertThrows(ExpressionSyntaxException.class, () -> parse("(".repeat(2000) + "X" + ")".repeat(2000)));
        assertThrows(ExpressionSyntaxException.class, () -> parse("-".repeat(2000) + "X"));
        assertThrows(ExpressionSyntaxException.class, () -> parse("LEN(".repeat(2000) + "X" + ")".repeat(2000)));
    }
}
