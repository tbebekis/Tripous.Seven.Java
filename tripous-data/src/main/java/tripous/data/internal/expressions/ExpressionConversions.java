/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data.internal.expressions;

import tripous.data.internal.DataValueComparer;
import tripous.data.DataFieldType;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;

/** Converts expression operands and final results independently of the application locale. */
final class ExpressionConversions {
    //  ● Private methods
    /** Accepts invariant numeric text without exposing the source value on failure. */
    private static BigDecimal parseNumber(String text) {
        try {
            return new BigDecimal(text.strip());
        } catch (NumberFormatException ex) {
            throw new IllegalArgumentException("Invalid numeric text");
        }
    }
    /** Converts Boolean and numeric text for a numeric destination. */
    private static Number number(Object value) {
        return switch (value) {
            case Boolean b -> b ? 1 : 0;
            case String s -> parseNumber(s);
            default -> ExpressionNumbers.require(value);
        };
    }
    /** Bounds the magnitude before rounding, including values with large exponents. */
    private static BigDecimal rounded(Number value) {
        var decimal = ExpressionNumbers.decimal(value);
        long digits = (long) decimal.precision() - decimal.scale();
        if (decimal.signum() == 0 || digits < 0) {
            return BigDecimal.ZERO;
        }
        if (digits > 19) {
            throw new ArithmeticException("Integer overflow");
        }
        return decimal.setScale(0, RoundingMode.HALF_EVEN);
    }

    //  ● Construction
    /** Prevents instantiation. */
    private ExpressionConversions() {
    }

    //  ● Operands
    /** Interprets an integral flag using the Tripous zero convention and preserves unknown. */
    static Boolean condition(Object value) {
        return switch (value) {
            case null -> null;
            case Boolean b -> b;
            case Integer i -> i != 0;
            case Long l -> l != 0;
            default -> throw new IllegalArgumentException("Expected a Boolean or integer condition");
        };
    }
    /** Produces stable text for concatenation or a string column. */
    static String text(Object value) {
        return switch (value) {
            case Boolean b -> b ? "True" : "False";
            case String s -> s;
            case Number n -> ExpressionNumbers.require(n).toString();
            case LocalDate date -> date.toString();
            case LocalDateTime dateTime -> dateTime.toString();
            default -> throw new IllegalArgumentException("Cannot convert expression value to text");
        };
    }
    /** Compares compatible values, including numeric columns compared with numeric text. */
    static int compare(Object left, Object right, DataValueComparer comparer) {
        if (left instanceof String a && right instanceof String b) {
            return comparer.compare(a, b);
        }
        if (left instanceof LocalDate a && right instanceof LocalDate b) {
            return a.compareTo(b);
        }
        if (left instanceof LocalDate a && right instanceof LocalDateTime b) {
            return a.atStartOfDay().compareTo(b);
        }
        if (left instanceof LocalDateTime a && right instanceof LocalDate b) {
            return a.compareTo(b.atStartOfDay());
        }
        if (left instanceof LocalDateTime a && right instanceof LocalDateTime b) {
            return a.compareTo(b);
        }
        if (left instanceof Boolean || right instanceof Boolean) {
            return Boolean.compare(condition(left), condition(right));
        }
        return ExpressionNumbers.compare(number(left), number(right));
    }

    //  ● Destination conversion
    /** Converts once after evaluation. Tripous Boolean columns store integer flags. */
    static Object convert(Object value, DataFieldType target) {
        if (value == null) {
            return null;
        }
        if (target == DataFieldType.DateTime && value instanceof LocalDate day) {
            return day.atStartOfDay();
        }
        return switch (target) {
            case Boolean -> condition(value) ? 1 : 0;
            case Integer -> rounded(number(value)).intValueExact();
            case Int64 -> rounded(number(value)).longValueExact();
            case Double -> ExpressionNumbers.finite(number(value).doubleValue());
            case Decimal, Decimal_ -> ExpressionNumbers.decimal(number(value));
            case String, TextBlob -> text(value);
            default -> {
                if (target.getJavaType() == null || !target.getJavaType().isInstance(value)) {
                    throw new IllegalArgumentException("Cannot convert expression result to " + target);
                }
                yield value;
            }
        };
    }
}
