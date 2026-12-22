/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data.internal.expressions;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static tripous.data.internal.expressions.ExpressionTokenKind.*;

/** Checks the lexical subset shared with .NET DataColumn expressions. */
class ExpressionLexerTest {
    //  ● Helpers
    /** Collects tokens through the end marker. */
    private static List<ExpressionToken> scan(String source) {
        var lexer = new ExpressionLexer(source);
        var tokens = new ArrayList<ExpressionToken>();
        ExpressionToken token;
        do {
            token = lexer.next();
            tokens.add(token);
        } while (token.kind() != End);
        return tokens;
    }
    /** Checks the full sequence including end of input. */
    private static void checkKinds(String source, ExpressionTokenKind... expected) {
        assertEquals(List.of(expected), scan(source).stream().map(ExpressionToken::kind).toList());
    }
    /** Checks machine-readable and displayed positions. */
    private static void checkError(String source, int offset) {
        var error = assertThrows(ExpressionSyntaxException.class, () -> scan(source), source);
        assertEquals(offset, error.position());
        assertEquals(offset, error.data().get("position"));
        assertTrue(error.getMessage().endsWith("position " + (offset + 1) + "."));
    }

    //  ● Expressions
    /** Examples from the book and the C# data module tests. */
    @Test
    void scansCalculations() {
        checkKinds("Quantity * UnitPrice", Identifier, Multiply, Identifier, End);
        checkKinds("LEN(Name)", Identifier, OpenParen, Identifier, CloseParen, End);
        checkKinds("IIF([Unit Price] IS NOT NULL, Quantity * [Unit Price], 0)",
                Identifier, OpenParen, QuotedIdentifier, Is, Not, Null, Comma,
                Identifier, Multiply, QuotedIdentifier, Comma, IntegerLiteral, CloseParen, End);
    }
    /** A sign outside an exponent is an independent operator. */
    @Test
    void scansInvariantNumbers() {
        checkKinds("-12 + .5 / 1. % 1.e2 - 2E+3 * 1.5e-2", Minus, IntegerLiteral, Plus,
                RealLiteral, Divide, DecimalLiteral, Modulo, RealLiteral, Minus, RealLiteral,
                Multiply, RealLiteral, End);
        checkKinds(".5 * Price", RealLiteral, Multiply, Identifier, End);
        checkKinds("0.5 * Price", DecimalLiteral, Multiply, Identifier, End);
        checkKinds("1,5", IntegerLiteral, Comma, IntegerLiteral, End);
        assertEquals("001.50E-2", scan("001.50E-2").getFirst().text());
    }
    /** Comparisons prefer the longest supported operator. */
    @Test
    void scansOperatorsAndKeywords() {
        checkKinds("= <> < <= > >=", Equal, NotEqual, Less, LessOrEqual, Greater, GreaterOrEqual, End);
        checkKinds("IsNull(x,0)<>0 aNd nOt FaLsE or TRUE", Identifier, OpenParen, Identifier,
                Comma, IntegerLiteral, CloseParen, NotEqual, IntegerLiteral, And, Not, False, Or, True, End);
        checkKinds("order IsActive _X $Code Τιμή2 [and] [Parent]", Identifier, Identifier,
                Identifier, Identifier, Identifier, QuotedIdentifier, QuotedIdentifier, End);
    }
    /** Strings and bracketed names retain source ranges independent of their decoded length. */
    @Test
    void decodesEscapes() {
        var tokens = scan("  'O''Brien' + [A\\]B\\\\C]");
        assertEquals(new ExpressionToken(StringLiteral, "O'Brien", 2, 12), tokens.get(0));
        assertEquals(new ExpressionToken(Plus, "+", 13, 14), tokens.get(1));
        assertEquals(new ExpressionToken(QuotedIdentifier, "A]B\\C", 15, 24), tokens.get(2));
        assertEquals("", scan("''").getFirst().text());
        assertEquals("'", scan("''''").getFirst().text());
        assertEquals("A\\B", scan("[A\\B]").getFirst().text());
    }
    /** Offsets use the same indexing as Java substring, including supplementary code points. */
    @Test
    void preservesSourceOffsets() {
        String source = "\t𐐀2 +\n'😀' ";
        for (var token : scan(source)) {
            if (token.kind() == StringLiteral) {
                assertEquals("'😀'", source.substring(token.start(), token.end()));
            } else {
                assertEquals(token.text(), source.substring(token.start(), token.end()));
            }
        }
        var lexer = new ExpressionLexer(" \r\n");
        assertEquals(new ExpressionToken(End, "", 3, 3), lexer.next());
        assertEquals(lexer.next(), lexer.next());
        checkKinds("", End);
    }

    //  ● Diagnostics
    /** Unterminated input points at the opening delimiter. */
    @Test
    void rejectsUnclosedLiterals() {
        checkError("x + 'invalid''", 4);
        checkError("  [A\\]", 2);
        checkError("[]", 0);
        checkError("X + \u0000", 4);
    }
    /** Invalid numeric syntax is rejected before conversion to a numeric type. */
    @Test
    void rejectsMalformedNumbers() {
        checkError(".", 0);
        checkError("1e+", 3);
        checkError("  1E-x", 5);
        checkError("X + 2.3.4", 7);
        checkError("1e3.2", 3);
    }
    /** Unsupported constructs cannot masquerade as ordinary identifiers. */
    @Test
    void rejectsUnsupportedSyntax() {
        for (String op : List.of("==", "!=", "=>", "=<", "^", "&&", "||")) {
            checkError("X " + op + " 1", 2);
        }
        checkError("Parent.Id", 0);
        checkError("#2026-01-01", 0);
    }
    /** Predicate keywords remain available as bracketed names and dates retain their source span. */
    @Test
    void scansPredicates() {
        checkKinds("Like iN BETWEEN #2026-01-01#", Like, In, Between, DateLiteral, End);
        checkKinds("[Like] [IN] [Between]", QuotedIdentifier, QuotedIdentifier, QuotedIdentifier, End);
        assertEquals(new ExpressionToken(DateLiteral, "2026-01-01", 2, 14), scan("  #2026-01-01#").getFirst());
    }
}
