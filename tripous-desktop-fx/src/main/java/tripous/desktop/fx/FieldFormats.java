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
import java.text.DecimalFormatSymbols;
import java.text.ParsePosition;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeFormatterBuilder;
import java.time.format.ResolverStyle;
import java.time.temporal.ChronoField;
import java.util.Locale;

import javafx.scene.control.TextField;
import tripous.NumberTextConverter;
import tripous.Sys;
import tripous.data.DataColumn;
import tripous.data.DataView;
import tripous.data.DateTimeDisplayMode;
import tripous.data.FieldDef;

/** Converts explicit field patterns to localized editor formats. */
final class FieldFormats {
    static final DateTimeFormatter timeDisplay = DateTimeFormatter.ofPattern("HH:mm", Locale.ROOT);
    private static final DateTimeFormatter timeEdit = DateTimeFormatter.ofPattern("HH:mm[:ss]", Locale.ROOT)
            .withResolverStyle(ResolverStyle.STRICT);

    //  ● Value conversion
    /** Preserves the declared integral type when writing zero or one. */
    static <T> T flag(Class<T> type, boolean selected) {
        int value = selected ? 1 : 0;
        if (type == Boolean.class) {
            return type.cast(selected);
        }
        if (type == Integer.class) {
            return type.cast(value);
        }
        if (type == Long.class) {
            return type.cast((long) value);
        }
        if (type == Short.class) {
            return type.cast((short) value);
        }
        if (type == Byte.class) {
            return type.cast((byte) value);
        }
        if (type == BigInteger.class) {
            return type.cast(BigInteger.valueOf(value));
        }
        throw new IllegalArgumentException("Expected a boolean or integral column.");
    }

    //  ● Numeric patterns
    /** Supports Tripous standard numeric formats and custom decimal patterns. */
    static DecimalFormat number(String pattern, Locale locale) {
        if (pattern == null || pattern.isBlank()) {
            return null;
        }
        if (pattern.matches("[NnFfDd][0-9]{0,2}")) {
            char kind = Character.toUpperCase(pattern.charAt(0));
            int digits = pattern.length() == 1 ? 2 : Integer.parseInt(pattern.substring(1));
            if (kind == 'D') {
                pattern = "0".repeat(pattern.length() == 1 ? 1 : Math.max(1, digits));
            } else {
                pattern = (kind == 'N' ? "#,##0" : "0") + (digits == 0 ? "" : "." + "0".repeat(digits));
            }
        }
        var format = new DecimalFormat(pattern, DecimalFormatSymbols.getInstance(locale));
        format.setParseBigDecimal(true);
        format.setStrict(true);
        return format;
    }
    /** Parses the complete localized input and checks the exact range of integral columns. */
    static Number parseNumber(String text, Class<?> type, DecimalFormat number) {
        var position = new ParsePosition(0);
        Number parsed = number.parse(text, position);
        if (!(parsed instanceof BigDecimal value) || position.getIndex() != text.length()) {
            throw new NumberFormatException("Invalid number.");
        }
        if (type == Integer.class) {
            return value.intValueExact();
        }
        if (type == Long.class) {
            return value.longValueExact();
        }
        if (type == Short.class) {
            return value.shortValueExact();
        }
        if (type == Byte.class) {
            return value.byteValueExact();
        }
        if (type == BigInteger.class) {
            return value.toBigIntegerExact();
        }
        if (type == BigDecimal.class) {
            return value;
        }
        if (type == Double.class && Double.isFinite(value.doubleValue())) {
            return value.doubleValue();
        }
        if (type == Float.class && Float.isFinite(value.floatValue())) {
            return value.floatValue();
        }
        throw new ArithmeticException("Number outside the column range.");
    }

    //  ● Construction
    /** Keeps construction on the static conversion methods. */
    private FieldFormats() {
    }

    //  ● Field formats
    /** Uses full precision for editing unless the field explicitly supplies an edit pattern. */
    static <T extends Number> Binding bindNumber(TextField edt, DataView ds, DataColumn<T> col,
                                                  Locale locale, FieldDef field) {
        if (field == null) {
            return Binder.bindNumber(edt, ds, col, locale);
        }
        var plain = new NumberTextConverter<>(col.type(), locale);
        var display = number(field.displayFormat(), locale);
        var edit = number(field.editFormat(), locale);
        return new TextBinding<>(edt, ds, col, text -> edit == null || text.isBlank()
                ? plain.parse(text) : col.type().cast(parseNumber(text.strip(), col.type(), edit)),
                value -> display == null || value == null ? plain.format(value) : display.format(value),
                value -> edit == null || value == null ? plain.format(value) : edit.format(value));
    }
    /** Parses the two supported time forms without accepting a rollover to the next day. */
    static LocalTime parseTime(String text) {
        return LocalTime.parse(text.strip(), timeEdit);
    }
    /** Binds a full date-time or a time with the Tripous reference date. */
    static Binding bindDateTime(TextField edt, DataView ds, DataColumn<LocalDateTime> col, FieldDef field) {
        var mode = field == null ? DateTimeDisplayMode.Default : field.dateTimeDisplayMode();
        if (mode == DateTimeDisplayMode.TimeOnly) {
            return new TextBinding<>(edt, ds, col,
                    text -> text.isBlank() ? null : LocalDate.of(2000, 1, 1).atTime(parseTime(text)),
                    value -> value == null ? "" : timeDisplay.format(value));
        }
        if (mode != DateTimeDisplayMode.Default) {
            throw new IllegalArgumentException("The selected mode requires a date picker.");
        }
        String pattern = field == null ? null : field.editFormat();
        var edit = date(pattern == null || pattern.isBlank() ? Sys.settings().dateTimeFormat() : pattern);
        var display = field == null ? null : date(field.displayFormat());
        return new TextBinding<>(edt, ds, col,
                text -> text.isBlank() ? null : LocalDateTime.parse(text.strip(), edit),
                value -> value == null ? "" : (display == null ? edit : display).format(value),
                value -> value == null ? "" : edit.format(value));
    }
    /** Parses dates strictly, interpreting years of era as modern calendar years. */
    static DateTimeFormatter date(String pattern) {
        return date(pattern, Locale.getDefault(Locale.Category.FORMAT));
    }
    /** Applies a form-specific formatting locale. */
    static DateTimeFormatter date(String pattern, Locale locale) {
        if (pattern == null || pattern.isBlank()) {
            return null;
        }
        return new DateTimeFormatterBuilder().appendPattern(pattern).parseDefaulting(ChronoField.ERA, 1)
                .toFormatter(locale).withResolverStyle(ResolverStyle.STRICT);
    }
}
