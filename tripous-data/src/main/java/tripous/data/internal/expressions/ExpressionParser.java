/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data.internal.expressions;

import java.util.ArrayList;

import static tripous.data.internal.expressions.ExpressionNode.*;
import static tripous.data.internal.expressions.ExpressionTokenKind.*;

/** Recursive descent parser with precedence climbing for left-associative infix operators. */
final class ExpressionParser {
    private static final int maxNesting = 128;
    private static final int notPrecedence = 3;
    private static final int signPrecedence = 9;
    private final ExpressionLexer lexer;
    private ExpressionToken current;

    //  ● Private methods
    /** Matches .NET DataColumn precedence. Remainder binds less tightly than multiplication. */
    private static int precedence(ExpressionTokenKind kind) {
        return switch (kind) {
            case Or -> 1;
            case And -> 2;
            case Is -> 4;
            case Equal, NotEqual, Less, LessOrEqual, Greater, GreaterOrEqual -> 5;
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
            var operator = advance();
            int priority = precedence(operator.kind());
            if (operator.kind() == Is) {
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
    /** Parses a literal, name, call, prefix operator or parenthesized expression. */
    private ExpressionNode operand(int depth) {
        return switch (current.kind()) {
            case IntegerLiteral, DecimalLiteral, RealLiteral, StringLiteral, True, False, Null ->
                    new ConstantNode(advance());
            case Identifier, QuotedIdentifier -> {
                var name = advance();
                yield take(OpenParen) ? function(name, depth) : new ColumnNode(name);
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
