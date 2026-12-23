/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.desktop.fx;

import java.time.LocalDate;

import javafx.scene.control.DatePicker;
import tripous.Sys;
import tripous.data.DataColumn;
import tripous.data.DataView;
import tripous.data.DateTimeDisplayMode;
import tripous.data.FieldDef;

/** Binds a date picker to a LocalDate column. */
final class DatePickerBinding extends PickerBinding<LocalDate> {
    //  ● Private methods
    /** Chooses the configured date pattern for DateOnly fields without an explicit format. */
    private static String displayPattern(FieldDef field) {
        if (field == null) {
            return null;
        }
        var mode = field.dateTimeDisplayMode();
        if (mode != DateTimeDisplayMode.Default && mode != DateTimeDisplayMode.DateOnly) {
            throw new IllegalArgumentException("A LocalDate column cannot store a time.");
        }
        String pattern = field.displayFormat();
        return mode == DateTimeDisplayMode.DateOnly && (pattern == null || pattern.isBlank())
                ? Sys.settings().dateFormat() : pattern;
    }

    //  ● Construction
    /** Uses the field's display and editing patterns when specified. */
    DatePickerBinding(DatePicker picker, DataView ds, DataColumn<LocalDate> col, FieldDef field) {
        super(picker, ds, col, displayPattern(field), field == null ? null : field.editFormat());
        connect();
    }

    //  ● Synchronization
    /** Writes a selected or typed date to the current row. */
    @Override
    void dateChanged(LocalDate value) {
        writeValue(value);
    }
    /** Displays the bound date. */
    @Override
    void showValue(LocalDate value) {
        showDate(value);
    }
}
