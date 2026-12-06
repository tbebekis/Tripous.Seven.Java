/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous;

import java.math.BigDecimal;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.text.ParsePosition;
import java.util.Locale;
import java.util.Objects;

/** Converts localized numeric text without floating-point values. Instances are not thread-safe. */
public final class NumberTextConverter<T extends Number> {
    private final Class<T> type;
    private final DecimalFormat format;

    //  ● Construction
    /** Configures a locale-specific format without digit grouping. */
    public NumberTextConverter(Class<T> type, Locale locale) {
        this.type = Objects.requireNonNull(type, "column type");
        if (type != BigDecimal.class && type != Integer.class && type != Long.class) {
            throw new IllegalArgumentException("Expected a BigDecimal, Integer, or Long column");
        }
        format = new DecimalFormat("0", DecimalFormatSymbols.getInstance(locale));
        format.setParseBigDecimal(true);
        format.setGroupingUsed(false);
    }

    //  ● Text conversion
    /** Formats a number using the locale without rounding away fractional digits. */
    public String format(T value) {
        if (value == null) {
            return "";
        }
        int scale = value instanceof BigDecimal decimal ? Math.max(0, decimal.scale()) : 0;
        format.setMaximumFractionDigits(scale);
        format.setMinimumFractionDigits(scale);
        return format.format(value);
    }
    /** Parses the entire field and checks exact conversion for integral columns. */
    public T parse(String text) {
        String input = text.strip();
        if (input.isEmpty()) {
            return null;
        }
        ParsePosition position = new ParsePosition(0);
        Number value = format.parse(input, position);
        if (!(value instanceof BigDecimal decimal) || position.getIndex() != input.length()) {
            throw new NumberFormatException("Invalid number: " + input);
        }
        if (type == BigDecimal.class) {
            return type.cast(decimal);
        }
        if (type == Integer.class) {
            return type.cast(decimal.intValueExact());
        }
        return type.cast(decimal.longValueExact());
    }
}
