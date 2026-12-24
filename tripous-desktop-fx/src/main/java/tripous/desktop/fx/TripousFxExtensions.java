/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.desktop.fx;

import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.TextInputControl;
import javafx.scene.text.TextAlignment;
import tripous.data.DataFieldType;

/** Common text, value and alignment operations for JavaFX controls. */
public final class TripousFxExtensions {
    //  ● Private methods
    /** Normalizes missing and whitespace-only text to an empty string. */
    private static String trimmed(String text) {
        return text == null ? "" : text.strip();
    }
    /** Reads the selected value through the same converter used for display. */
    private static <T> String selectedText(ComboBox<T> cbo) {
        T value = cbo.getValue();
        if (value == null) {
            return "";
        }
        var converter = cbo.getConverter();
        return trimmed(converter == null ? value.toString() : converter.toString(value));
    }

    //  ● Construction
    /** Prevents construction of this utility class. */
    private TripousFxExtensions() {
    }

    //  ● Values
    /** Returns trimmed editor text or an empty string. */
    public static String getText(TextInputControl edt) {
        return edt == null ? "" : trimmed(edt.getText());
    }
    /** Reads pending edits for editable combos and the displayed value otherwise. */
    public static String getText(ComboBox<?> cbo) {
        if (cbo == null) {
            return "";
        }
        return cbo.isEditable() ? getText(cbo.getEditor()) : selectedText(cbo);
    }
    /** Parses a signed decimal integer, returning zero on failure. */
    public static int asInt(TextInputControl edt) {
        return asInt(edt, 0);
    }
    /** Returns the fallback for missing, invalid or out-of-range input. */
    public static int asInt(TextInputControl edt, int fallback) {
        try {
            return Integer.parseInt(getText(edt));
        } catch (NumberFormatException ignored) {
            return fallback;
        }
    }
    /** Only a determinate, selected check box represents true. */
    public static boolean getValue(CheckBox ch) {
        return ch != null && !ch.isIndeterminate() && ch.isSelected();
    }
    /** Returns nonempty trimmed lines in their original order. */
    public static String[] getTextAsLines(TextInputControl edt) {
        return getText(edt).lines().map(String::strip).filter(line -> !line.isEmpty()).toArray(String[]::new);
    }

    //  ● Alignment
    /** Resolves the Java type through the shared field mapping. */
    public static TextAlignment getTextAlignment(Class<?> type) {
        return getTextAlignment(DataFieldType.getDataFieldType(type));
    }
    /** Centers numbers, dates and Boolean values and left-aligns other fields. */
    public static TextAlignment getTextAlignment(DataFieldType type) {
        return type != null && (type.isNumeric() || type.isDateTime() || type == DataFieldType.Boolean)
                ? TextAlignment.CENTER : TextAlignment.LEFT;
    }
}
