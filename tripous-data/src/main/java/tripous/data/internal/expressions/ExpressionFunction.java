/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data.internal.expressions;

/** Supported functions and the number of arguments each accepts. */
enum ExpressionFunction {
    Len(1), Trim(1), Substring(3), IsNull(2), Iif(3);

    private final int arity;

    //  ● Construction
    /** Defines the number of arguments required by this function. */
    ExpressionFunction(int arity) {
        this.arity = arity;
    }

    //  ● Function signatures
    /** Returns the required argument count. */
    int arity() {
        return arity;
    }
    /** Resolves a function at its call site independently of the current locale. */
    static ExpressionFunction resolve(ExpressionToken name) {
        for (var function : values()) {
            if (function.name().equalsIgnoreCase(name.text())) {
                return function;
            }
        }
        throw new ExpressionSyntaxException("Unknown expression function " + name.text(), name.start());
    }
}
