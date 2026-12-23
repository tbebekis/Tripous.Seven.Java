/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.desktop.fx;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.text.DecimalFormat;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.temporal.TemporalAccessor;
import java.util.Locale;

import tripous.Types;
import tripous.data.DataColumn;
import tripous.data.DateTimeDisplayMode;
import tripous.data.FieldDef;

/** Converts a grid editor's draft to the column type before posting it. */
final class GridValueEditor {
    private final DataColumn<?> col;
    private final boolean nullable;
    private final int maxLength;
    private final Locale locale;
    private final DecimalFormat number;
    private final DateTimeFormatter date;
    private final Class<?> part;
    private final boolean split;

    //  ● Construction
    /** Captures the column restrictions and creates a locale-specific edit formatter. */
    GridValueEditor(DataColumn<?> col, FieldDef field, GridColumnDef def, Locale locale) {
        this.col = col;
        this.locale = locale;
        nullable = col.allowDbNull() && (field == null || field.isNullable() && !field.isRequired());
        int limit = field == null ? -1 : field.maxLength();
        maxLength = limit < 0 ? col.maxLength() : col.maxLength() < 0 ? limit : Math.min(limit, col.maxLength());
        part = col.type() == LocalDateTime.class && def.dataType() != String.class ? def.dataType() : col.type();
        split = field != null && field.dateTimeDisplayMode() == DateTimeDisplayMode.SeparateDateAndTime;
        date = part == LocalDate.class || part == LocalDateTime.class
                ? FieldFormats.date(def.hasEditFormat() ? def.editFormat() : Types.getDefaultFormat(part), locale) : null;
        if (Number.class.isAssignableFrom(col.type())) {
            number = FieldFormats.number(def.hasEditFormat() ? def.editFormat() : "0", locale);
            if (!def.hasEditFormat()) {
                number.setMaximumFractionDigits(Integer.MAX_VALUE);
            }
        } else {
            number = null;
        }
    }

    //  ● Supported types
    /** Limits automatic number editing to types with a checked conversion. */
    static boolean integral(Class<?> type) {
        return type == Byte.class || type == Short.class || type == Integer.class
                || type == Long.class || type == BigInteger.class;
    }
    /** Returns whether the source has a supported text-based editor. */
    static boolean supports(Class<?> type) {
        return type == String.class || type == LocalDate.class || type == LocalDateTime.class || integral(type)
                || type == BigDecimal.class || type == Double.class || type == Float.class;
    }

    //  ● Conversion
    /** Displays the edit pattern independently of the cell's display pattern. */
    String format(Object value) {
        if (value == null) {
            return "";
        }
        if (date != null) {
            return date.format((TemporalAccessor) value);
        }
        if (part == LocalTime.class) {
            return FieldFormats.timeDisplay.format((LocalTime) value);
        }
        return number == null ? value.toString() : number.format(value);
    }
    /** Rejects invalid input before the JavaFX commit event is raised. */
    Object parse(String text) {
        if (text == null || text.isBlank()) {
            if (!nullable) {
                throw new IllegalArgumentException("A value is required.");
            }
            return null;
        }
        if (number != null) {
            return FieldFormats.parseNumber(text.strip(), col.type(), number);
        }
        if (part == LocalTime.class) {
            return FieldFormats.parseTime(text);
        }
        if (part == LocalDateTime.class) {
            return LocalDateTime.parse(text.strip(), date);
        }
        if (date != null) {
            try {
                return LocalDate.parse(text.strip(), date);
            } catch (DateTimeParseException ignored) {
                return DateInput.parse(text, locale);
            }
        }
        if (maxLength >= 0 && text.length() > maxLength) {
            throw new IllegalArgumentException("Text exceeds the field length.");
        }
        return text;
    }
    /** Recombines a projected part with the original timestamp from the edited row. */
    Object sourceValue(Object value, Object current) {
        if (value == null || col.type() != LocalDateTime.class) {
            return value;
        }
        LocalDateTime previous = split ? (LocalDateTime) current : null;
        if (value instanceof LocalDate day) {
            return day.atTime(previous == null ? LocalTime.MIDNIGHT : previous.toLocalTime());
        }
        if (value instanceof LocalTime time) {
            return time.atDate(previous == null ? LocalDate.of(2000, 1, 1) : previous.toLocalDate());
        }
        return value;
    }
}
