/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data.internal.expressions;

import java.math.BigDecimal;
import java.math.MathContext;

import static tripous.data.internal.expressions.ExpressionTokenKind.*;

/** Checked arithmetic and common numeric promotion for expressions. */
final class ExpressionNumbers {
    private static final BigDecimal maxLong = BigDecimal.valueOf(Long.MAX_VALUE);

    //  ● Private methods
    /** Preserves the unsigned magnitude until unary minus can produce Long.MIN_VALUE exactly. */
    private static Number integerLiteral(String text) {
        long value;
        if (text.length() < maxLong.precision()) {
            value = Long.parseLong(text);
        } else {
            var magnitude = new BigDecimal(text);
            if (magnitude.compareTo(maxLong) > 0) {
                return magnitude;
            }
            value = magnitude.longValueExact();
        }
        if (value <= Integer.MAX_VALUE) {
            return (int) value;
        }
        return value;
    }
    /** Applies a checked 32-bit operation. Integer division is promoted before dispatch. */
    private static int integers(ExpressionTokenKind op, int a, int b) {
        return switch (op) {
            case Plus -> Math.addExact(a, b);
            case Minus -> Math.subtractExact(a, b);
            case Multiply -> Math.multiplyExact(a, b);
            case Modulo -> a % b;
            default -> throw new IllegalArgumentException("Invalid integer operation");
        };
    }
    /** Applies a checked 64-bit operation. */
    private static long longs(ExpressionTokenKind op, long a, long b) {
        return switch (op) {
            case Plus -> Math.addExact(a, b);
            case Minus -> Math.subtractExact(a, b);
            case Multiply -> Math.multiplyExact(a, b);
            case Modulo -> a % b;
            default -> throw new IllegalArgumentException("Invalid integer operation");
        };
    }
    /** Rounds only division, keeping other decimal operations exact. */
    private static BigDecimal decimals(ExpressionTokenKind op, BigDecimal a, BigDecimal b) {
        return switch (op) {
            case Plus -> a.add(b);
            case Minus -> a.subtract(b);
            case Multiply -> a.multiply(b);
            case Divide -> a.divide(b, MathContext.DECIMAL128);
            default -> throw new IllegalArgumentException("Expected integer operands for remainder");
        };
    }
    /** Rejects both signs of floating-point zero as divisors. */
    private static double doubles(ExpressionTokenKind op, double a, double b) {
        if (op == Divide && b == 0.0) {
            throw new ArithmeticException("Division by zero");
        }
        return finite(switch (op) {
            case Plus -> a + b;
            case Minus -> a - b;
            case Multiply -> a * b;
            case Divide -> a / b;
            default -> throw new IllegalArgumentException("Expected integer operands for remainder");
        });
    }

    //  ● Construction
    /** Prevents instantiation. */
    private ExpressionNumbers() {
    }

    //  ● Numeric values
    /** Rejects non-finite floating-point inputs and results. */
    static double finite(double value) {
        if (!Double.isFinite(value)) {
            throw new ArithmeticException("Non-finite number");
        }
        return value;
    }
    /** Converts an unsigned numeric token using invariant syntax. */
    static Number literal(ExpressionToken token) {
        return switch (token.kind()) {
            case IntegerLiteral -> integerLiteral(token.text());
            case DecimalLiteral -> new BigDecimal(token.text());
            case RealLiteral -> finite(Double.parseDouble(token.text()));
            default -> throw new IllegalArgumentException("Expected a numeric literal");
        };
    }
    /** Accepts only numeric storage types supported by Tripous. */
    static Number require(Object value) {
        return switch (value) {
            case Integer i -> i;
            case Long l -> l;
            case BigDecimal d -> d;
            case Double d -> finite(d);
            default -> throw new IllegalArgumentException("Expected a number");
        };
    }
    /** Preserves integer precision when promoting to a decimal. */
    static BigDecimal decimal(Number number) {
        return switch (number) {
            case BigDecimal d -> d;
            case Double d -> BigDecimal.valueOf(finite(d));
            default -> BigDecimal.valueOf(number.longValue());
        };
    }
    /** Negates a numeric value without silent integer overflow. */
    static Number negate(Number value) {
        return switch (value) {
            case Integer i -> Math.negateExact(i);
            case Long l -> Math.negateExact(l);
            case BigDecimal d -> d.negate();
            case Double d -> -d;
            default -> throw new IllegalArgumentException("Expected a number");
        };
    }

    //  ● Binary operations
    /** Promotes both operands before arithmetic. Integer division produces Double. */
    static Number calculate(ExpressionTokenKind op, Number a, Number b) {
        if (a instanceof Double || b instanceof Double) {
            return doubles(op, finite(a.doubleValue()), finite(b.doubleValue()));
        }
        if (a instanceof BigDecimal || b instanceof BigDecimal) {
            return decimals(op, decimal(a), decimal(b));
        }
        if (op == Divide) {
            return doubles(op, a.doubleValue(), b.doubleValue());
        }
        if (a instanceof Long || b instanceof Long) {
            return longs(op, a.longValue(), b.longValue());
        }
        return integers(op, a.intValue(), b.intValue());
    }
    /** Compares promoted values independently of decimal scale and the sign of zero. */
    static int compare(Number a, Number b) {
        if (a instanceof Double || b instanceof Double) {
            double left = finite(a.doubleValue());
            double right = finite(b.doubleValue());
            return left == right ? 0 : Double.compare(left, right);
        }
        if (a instanceof BigDecimal || b instanceof BigDecimal) {
            return decimal(a).compareTo(decimal(b));
        }
        return Long.compare(a.longValue(), b.longValue());
    }
}
