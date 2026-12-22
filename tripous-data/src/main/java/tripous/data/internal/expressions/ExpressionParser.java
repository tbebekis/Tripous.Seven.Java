/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data.internal.expressions;

import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.time.format.ResolverStyle;
import java.util.ArrayList;
import java.util.Locale;

import static tripous.data.internal.expressions.ExpressionNode.*;
import static tripous.data.internal.expressions.ExpressionTokenKind.*;

/** Recursive descent parser with precedence climbing for left-associative infix operators. */
final class ExpressionParser {
    private static final int maxNesting = 128;
    private static final int notPrecedence = 3;
    private static final int signPrecedence = 9;
    private static final DateTimeFormatter isoDate = DateTimeFormatter.ofPattern("uuuu-MM-dd", Locale.ROOT)
            .withResolverStyle(ResolverStyle.STRICT);
    private static final DateTimeFormatter usDate = DateTimeFormatter.ofPattern("M/d/uuuu", Locale.ROOT)
            .withResolverStyle(ResolverStyle.STRICT);
    private static final DateTimeFormatter time = DateTimeFormatter.ofPattern("HH:mm[:ss]", Locale.ROOT)
            .withResolverStyle(ResolverStyle.STRICT);
    private final ExpressionLexer lexer;
    private boolean constantOnly;
    private ExpressionToken current;

    //  ● Private methods
    /** Matches .NET DataColumn precedence. Remainder binds less tightly than multiplication. */
    private static int precedence(ExpressionTokenKind kind) {
        return switch (kind) {
            case Or -> 1;
            case And -> 2;
            case Is -> 4;
            case Like, In, Between, Not, Equal, NotEqual, Less, LessOrEqual, Greater, GreaterOrEqual -> 5;
            case Plus, Minus -> 6;
            case Modulo -> 7;
            case Multiply, Divide -> 8;
            default -> 0;
        };
    }
    /** Consumes the current token and reads the next one. */
    private ExpressionToken advance() {
        var previous = current;
        current = lexer.next();
        return previous;
    }
    /** Consumes a token only if its kind matches. */
    private boolean take(ExpressionTokenKind kind) {
        if (current.kind() != kind) {
            return false;
        }
        advance();
        return true;
    }
    /** Requires a delimiter or keyword at the current position. */
    private void expect(ExpressionTokenKind kind, String message) {
        if (!take(kind)) {
            throw new ExpressionSyntaxException(message, current.start());
        }
    }
    /** Parses operators at or above the specified precedence without recursing for equal precedence. */
    private ExpressionNode expression(int minimum, int depth) {
        if (depth > maxNesting) {
            throw new ExpressionSyntaxException("Expression nesting is too deep", current.start());
        }
        var left = operand(depth);
        while (precedence(current.kind()) >= minimum) {
            boolean infixNot = take(Not);
            var operator = advance();
            if (infixNot && operator.kind() != Like && operator.kind() != In && operator.kind() != Between) {
                throw new ExpressionSyntaxException("Expected LIKE, IN or BETWEEN after NOT", operator.start());
            }
            int priority = precedence(operator.kind());
            if (operator.kind() == In || operator.kind() == Like || operator.kind() == Between) {
                left = predicate(operator, left, infixNot, depth);
            } else if (operator.kind() == Is) {
                boolean negated = take(Not);
                expect(Null, "Expected NULL after IS or IS NOT");
                left = new NullTestNode(operator, left, negated);
                if (precedence(current.kind()) > priority) {
                    throw new ExpressionSyntaxException("Expected a logical operator after NULL", current.start());
                }
            } else {
                var right = expression(priority + 1, depth + 1);
                left = new BinaryNode(operator, left, right);
            }
        }
        return left;
    }
    /** Consumes the range separator without consuming an enclosing logical AND. */
    private PredicateNode predicate(ExpressionToken operator, ExpressionNode left, boolean negated, int depth) {
        var arguments = new ArrayList<ExpressionNode>();
        if (operator.kind() == In) {
            expect(OpenParen, "Expected '(' after IN");
            boolean previous = constantOnly;
            constantOnly = true;
            do {
                arguments.add(expression(1, depth + 1));
            } while (take(Comma));
            constantOnly = previous;
            expect(CloseParen, "Expected ')' after IN list");
        } else {
            int minimum = precedence(operator.kind()) + 1;
            arguments.add(expression(minimum, depth + 1));
            if (operator.kind() == Between) {
                expect(And, "Expected AND between bounds");
                arguments.add(expression(minimum, depth + 1));
            }
        }
        return new PredicateNode(operator, left, negated, arguments);
    }
    /** Reads an invariant calendar date with an optional local time, independent of the table locale. */
    private static DateNode date(ExpressionToken token) {
        String text = token.text();
        int separator = text.indexOf('T');
        if (separator < 0) {
            separator = text.indexOf(' ');
        }
        String day = separator < 0 ? text : text.substring(0, separator);
        try {
            var date = LocalDate.parse(day, day.contains("/") ? usDate : isoDate);
            if (date.getYear() > 0 && date.getYear() <= 9999) {
                if (separator < 0) {
                    return new DateNode(token, date);
                }
                return new DateNode(token, date.atTime(LocalTime.parse(text.substring(separator + 1), time)));
            }
        } catch (DateTimeException ex) {
            // Keep the source position without exposing literal text in diagnostics.
        }
        throw new ExpressionSyntaxException("Invalid date literal", token.start());
    }
    /** Parses a literal, name, call, prefix operator or parenthesized expression. */
    private ExpressionNode operand(int depth) {
        return switch (current.kind()) {
            case DateLiteral -> date(advance());
            case IntegerLiteral, DecimalLiteral, RealLiteral, StringLiteral, True, False, Null ->
                    new ConstantNode(advance());
            case Identifier, QuotedIdentifier -> {
                var name = advance();
                if (take(OpenParen)) {
                    yield function(name, depth);
                }
                if (constantOnly) {
                    throw new ExpressionSyntaxException("IN requires constant expressions", name.start());
                }
                yield new ColumnNode(name);
            }
            case Plus, Minus -> new UnaryNode(advance(), expression(signPrecedence, depth + 1));
            case Not -> new UnaryNode(advance(), expression(notPrecedence, depth + 1));
            case OpenParen -> {
                advance();
                var nested = expression(1, depth + 1);
                expect(CloseParen, "Expected ')' after expression");
                yield nested;
            }
            default -> throw new ExpressionSyntaxException("Expected an expression operand", current.start());
        };
    }
    /** Parses and validates a call after the opening parenthesis. */
    private ExpressionNode function(ExpressionToken name, int depth) {
        var function = ExpressionFunction.resolve(name);
        var arguments = new ArrayList<ExpressionNode>(function.arity());
        for (int i = 0; i < function.arity(); i++) {
            if (i > 0) {
                expect(Comma, "Expected ',' before argument " + (i + 1) + " of " + name.text());
            }
            arguments.add(expression(1, depth + 1));
        }
        expect(CloseParen, "Expected ')' after " + function.arity() + " argument(s) of " + name.text());
        return new FunctionNode(name, function, arguments);
    }

    //  ● Construction
    /** Initializes the single-token lookahead. */
    private ExpressionParser(String source) {
        lexer = new ExpressionLexer(source);
        current = lexer.next();
    }

    //  ● Parsing
    /** Parses exactly one complete expression without accessing a table or executing a function. */
    static ExpressionNode parse(String source) {
        var parser = new ExpressionParser(source);
        var result = parser.expression(1, 0);
        parser.expect(End, "Unexpected token after expression");
        return result;
    }
}
