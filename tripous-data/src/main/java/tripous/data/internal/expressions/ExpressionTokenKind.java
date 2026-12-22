/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data.internal.expressions;

/** Lexical categories. The parser distinguishes unary signs from binary operators. */
enum ExpressionTokenKind {
    End,
    Identifier, QuotedIdentifier,
    IntegerLiteral, DecimalLiteral, RealLiteral, StringLiteral, DateLiteral,
    True, False, Null,
    And, Or, Not, Is, Like, In, Between,
    Plus, Minus, Multiply, Divide, Modulo,
    Equal, NotEqual, Less, LessOrEqual, Greater, GreaterOrEqual,
    OpenParen, CloseParen, Comma
}
