/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.desktop.fx;

import java.math.BigDecimal;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.text.ParsePosition;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeFormatterBuilder;
import java.time.format.ResolverStyle;
import java.time.temporal.ChronoField;
import java.util.Locale;

import javafx.scene.control.TextField;
import tripous.NumberTextConverter;
import tripous.data.DataColumn;
import tripous.data.DataView;
import tripous.data.FieldDef;

/** Converts explicit field patterns to localized editor formats. */
final class FieldFormats {
    //  ● Private methods
    /** Supports Tripous standard numeric formats and custom decimal patterns. */
    private static DecimalFormat number(String pattern, Locale locale) {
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
    /** Parses the whole edit pattern and retains exact integer range checks. */
    private static <T extends Number> T parse(String text, Class<T> type, DecimalFormat edit,
                                               NumberTextConverter<T> plain) {
        if (edit == null || text.isBlank()) {
            return plain.parse(text);
        }
        String input = text.strip();
        var position = new ParsePosition(0);
        Number parsed = edit.parse(input, position);
        if (parsed instanceof BigDecimal value && position.getIndex() == input.length()) {
            if (type == Integer.class) {
                return type.cast(value.intValueExact());
            }
            if (type == Long.class) {
                return type.cast(value.longValueExact());
            }
            return type.cast(value);
        }
        throw new NumberFormatException("Invalid number: " + input);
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
        return new TextBinding<>(edt, ds, col, text -> parse(text, col.type(), edit, plain),
                value -> display == null || value == null ? plain.format(value) : display.format(value),
                value -> edit == null || value == null ? plain.format(value) : edit.format(value));
    }
    /** Parses dates strictly, interpreting years of era as modern calendar years. */
    static DateTimeFormatter date(String pattern) {
        if (pattern == null || pattern.isBlank()) {
            return null;
        }
        return new DateTimeFormatterBuilder().appendPattern(pattern).parseDefaulting(ChronoField.ERA, 1)
                .toFormatter(Locale.getDefault(Locale.Category.FORMAT)).withResolverStyle(ResolverStyle.STRICT);
    }
}
