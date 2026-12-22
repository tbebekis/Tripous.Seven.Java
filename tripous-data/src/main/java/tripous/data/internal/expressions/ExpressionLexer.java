/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data.internal.expressions;

import java.util.Locale;
import java.util.Objects;

import static tripous.data.internal.expressions.ExpressionTokenKind.*;

/** Reads one token at a time without resolving column names or evaluating literals. */
final class ExpressionLexer {
    private final String source;
    private int start;
    private int offset;

    //  ● Private methods
    /** Tests the next character without advancing beyond the source. */
    private boolean at(char ch) {
        return offset < source.length() && source.charAt(offset) == ch;
    }
    /** Consumes an optional character. */
    private boolean take(char ch) {
        if (!at(ch)) {
            return false;
        }
        offset++;
        return true;
    }
    /** Tests for an invariant decimal digit. */
    private boolean digit() {
        return offset < source.length() && source.charAt(offset) >= '0' && source.charAt(offset) <= '9';
    }
    /** Consumes a sequence of decimal digits. */
    private void digits() {
        while (digit()) {
            offset++;
        }
    }
    /** Retains the exact spelling and source range of an unquoted token. */
    private ExpressionToken token(ExpressionTokenKind kind) {
        return new ExpressionToken(kind, source.substring(start, offset), start, offset);
    }
    /** Scans an unsigned literal. Only an exponent may contain a sign. */
    private ExpressionToken number() {
        digits();
        var kind = IntegerLiteral;
        if (take('.')) {
            boolean leadingPoint = start + 1 == offset;
            if (leadingPoint && !digit()) {
                throw new ExpressionSyntaxException("Expected a digit after the decimal point", start);
            }
            digits();
            // .NET DataColumn evaluates .5 as Double and 0.5 as Decimal.
            kind = leadingPoint ? RealLiteral : DecimalLiteral;
        }
        if (take('e') || take('E')) {
            if (!take('+')) {
                take('-');
            }
            if (!digit()) {
                throw new ExpressionSyntaxException("Expected an exponent digit", offset);
            }
            digits();
            kind = RealLiteral;
        }
        if (at('.')) {
            throw new ExpressionSyntaxException("Unexpected decimal point", offset);
        }
        return token(kind);
    }
    /** Tests an unquoted identifier's first Unicode code point. */
    private static boolean nameStart(int ch) {
        return ch == '_' || ch == '$' || Character.isLetter(ch);
    }
    /** Distinguishes reserved words from names. Function names remain identifiers. */
    private ExpressionToken word() {
        while (offset < source.length()) {
            int ch = source.codePointAt(offset);
            if (!nameStart(ch) && !Character.isDigit(ch) && Character.getType(ch) != Character.NON_SPACING_MARK) {
                break;
            }
            offset += Character.charCount(ch);
        }
        String text = source.substring(start, offset);
        var kind = switch (text.toUpperCase(Locale.ROOT)) {
            case "TRUE" -> True;
            case "FALSE" -> False;
            case "NULL" -> Null;
            case "AND" -> And;
            case "OR" -> Or;
            case "NOT" -> Not;
            case "IS" -> Is;
            case "LIKE" -> Like;
            case "IN" -> In;
            case "BETWEEN" -> Between;
            case "PARENT", "CHILD" ->
                    throw new ExpressionSyntaxException("Unsupported reserved word " + text, start);
            default -> Identifier;
        };
        return new ExpressionToken(kind, text, start, offset);
    }
    /** Reads the invariant date or timestamp between two hash marks. */
    private ExpressionToken dateLiteral() {
        int end = source.indexOf('#', offset);
        if (end < 0) {
            throw new ExpressionSyntaxException("Unterminated date literal", start);
        }
        String text = source.substring(offset, end);
        offset = end + 1;
        return new ExpressionToken(DateLiteral, text, start, offset);
    }
    /** Decodes doubled apostrophes inside a single-quoted string. */
    private ExpressionToken stringLiteral() {
        var text = new StringBuilder();
        while (offset < source.length()) {
            char ch = source.charAt(offset++);
            if (ch == '\'' && !take('\'')) {
                return new ExpressionToken(StringLiteral, text.toString(), start, offset);
            }
            text.append(ch);
        }
        throw new ExpressionSyntaxException("Unterminated string literal", start);
    }
    /** Decodes escaped closing brackets and backslashes, preserving other backslashes. */
    private ExpressionToken quotedName() {
        var text = new StringBuilder();
        while (offset < source.length()) {
            char ch = source.charAt(offset++);
            if (ch == ']') {
                if (text.isEmpty()) {
                    throw new ExpressionSyntaxException("Empty column name", start);
                }
                return new ExpressionToken(QuotedIdentifier, text.toString(), start, offset);
            }
            if (ch == '\\' && (at(']') || at('\\'))) {
                ch = source.charAt(offset++);
            }
            text.append(ch);
        }
        throw new ExpressionSyntaxException("Unterminated column name", start);
    }

    //  ● Construction
    /** Starts at the beginning of a non-null expression. */
    ExpressionLexer(String source) {
        this.source = Objects.requireNonNull(source, "source");
    }

    //  ● Tokenization
    /** Returns the next token or a stable zero-length End token at the end of the source. */
    ExpressionToken next() {
        while (offset < source.length() && Character.isWhitespace(source.charAt(offset))) {
            offset++;
        }
        start = offset;
        if (offset == source.length()) {
            return token(End);
        }
        if (digit() || at('.')) {
            return number();
        }
        if (nameStart(source.codePointAt(offset))) {
            return word();
        }
        return switch (source.charAt(offset++)) {
            case '\'' -> stringLiteral();
            case '#' -> dateLiteral();
            case '[' -> quotedName();
            case '(' -> token(OpenParen);
            case ')' -> token(CloseParen);
            case ',' -> token(Comma);
            case '+' -> token(Plus);
            case '-' -> token(Minus);
            case '*' -> token(Multiply);
            case '/' -> token(Divide);
            case '%' -> token(Modulo);
            case '<' -> token(take('=') ? LessOrEqual : take('>') ? NotEqual : Less);
            case '>' -> token(take('=') ? GreaterOrEqual : Greater);
            case '=' -> {
                if (at('=') || at('>') || at('<')) {
                    throw new ExpressionSyntaxException("Invalid comparison operator", start);
                }
                yield token(Equal);
            }
            default -> throw new ExpressionSyntaxException("Unexpected character", start);
        };
    }
}
