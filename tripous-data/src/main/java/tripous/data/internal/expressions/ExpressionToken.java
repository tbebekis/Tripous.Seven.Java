/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data.internal.expressions;

/**
 * One expression token with a zero-based, half-open UTF-16 source range.
 * Strings, dates and quoted names omit their delimiters. Numbers retain their original spelling.
 */
record ExpressionToken(ExpressionTokenKind kind, String text, int start, int end) {
}
