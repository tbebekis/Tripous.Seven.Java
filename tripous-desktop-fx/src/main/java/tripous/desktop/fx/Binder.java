/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.desktop.fx;

import java.math.BigDecimal;
import java.text.Collator;
import java.text.DecimalFormatSymbols;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.FormatStyle;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.DatePicker;
import javafx.scene.control.ListView;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.image.ImageView;
import javafx.util.Callback;
import tripous.NumberTextConverter;
import tripous.data.DataColumn;
import tripous.data.DataRow;
import tripous.data.DataView;

/** Creates bindings between JavaFX controls and Tripous data sources. */
public final class Binder {
    //  ● Construction
    /** Keeps construction on the static binding methods. */
    private Binder() {
    }

    //  ● Control binding
    /** Binds a text field to a string column and applies edits on focus loss. */
    public static Binding bind(TextField edt, DataView ds, DataColumn<String> col) {
        return new TextBinding<>(edt, ds, col, text -> text, value -> value);
    }
    /** Binds a numeric editor using the application locale's decimal separator. */
    public static <T extends Number> Binding bindNumber(TextField edt, DataView ds, DataColumn<T> col, Locale locale) {
        NumberTextConverter<T> converter = new NumberTextConverter<>(col.type(), locale);
        return new TextBinding<>(edt, ds, col, converter::parse, converter::format);
    }
    /** Binds a multiline editor. Focus loss applies edits, and Shift+Enter inserts a newline. */
    public static Binding bind(TextArea edt, DataView ds, DataColumn<String> col) {
        return new TextBinding<>(edt, ds, col, text -> text, value -> value);
    }
    /** Binds a check box to a boolean column. */
    public static Binding bind(CheckBox ch, DataView ds, DataColumn<Boolean> col) {
        return new CheckBoxBinding<>(ch, ds, col, null);
    }
    /** Binds a date picker to a date column and normalizes partial date input. */
    public static Binding bind(DatePicker picker, DataView ds, DataColumn<LocalDate> col) {
        return new DatePickerBinding(picker, ds, col, null);
    }
    /** Binds a list-only combo box to a copy of the supplied values. */
    public static <T> Binding bind(ComboBox<T> cbo, DataView ds, DataColumn<T> col, List<? extends T> items) {
        return new ChoiceBinding<>(cbo, ds, col, items);
    }
    /** Binds a single-selection list to a copy of the supplied values. */
    public static <T> Binding bind(ListView<T> lbo, DataView ds, DataColumn<T> col, List<? extends T> items) {
        return new ChoiceBinding<>(lbo, ds, col, items);
    }
    /** Displays a byte array or local file path without editing the column. */
    public static Binding bindImage(ImageView view, DataView ds, DataColumn<?> col) {
        return new ImageBinding<>(view, ds, col);
    }
    /** Shows lookup labels in a combo box and stores the selected lookup key. */
    public static <T> Binding bind(ComboBox<DataRow> cbo, DataView ds, DataColumn<T> col,
                                   DataView dsChoices, DataColumn<T> colValue, DataColumn<String> colDisplay) {
        return new LookupBinding<>(cbo, ds, col, dsChoices, colValue, colDisplay);
    }
    /** Shows lookup labels in a single-selection list and stores the selected lookup key. */
    public static <T> Binding bind(ListView<DataRow> lbo, DataView ds, DataColumn<T> col,
                                   DataView dsChoices, DataColumn<T> colValue, DataColumn<String> colDisplay) {
        return new LookupBinding<>(lbo, ds, col, dsChoices, colValue, colDisplay);
    }
    /** Binds a grid and optionally creates its columns from the table schema. */
    public static Binding bind(TableView<DataRow> grid, DataView ds, boolean autoCreateColumns) {
        return new GridBinding(grid, ds, autoCreateColumns);
    }

    //  ● Grid editors
    /** Creates text cells that follow the Tripous grid keyboard rules. */
    public static Callback<TableColumn<DataRow, String>, TableCell<DataRow, String>> textCell() {
        return col -> new GridTextCell<>(text -> text, value -> value, "Enter valid text.");
    }
    /** Creates numeric cells that format and parse values using the application locale. */
    public static <T extends Number> Callback<TableColumn<DataRow, T>, TableCell<DataRow, T>> numberCell(
            Class<T> type, Locale locale) {
        NumberTextConverter<T> converter = new NumberTextConverter<>(type, locale);
        char separator = DecimalFormatSymbols.getInstance(locale).getDecimalSeparator();
        String message = type == BigDecimal.class
                ? "Enter a number. Use '" + separator + "' as the decimal separator."
                : "Enter a whole number within the allowed range.";
        return col -> new GridTextCell<>(converter::parse, converter::format, message);
    }
    /** Creates date cells with localized display and partial date completion. */
    public static Callback<TableColumn<DataRow, LocalDate>, TableCell<DataRow, LocalDate>> dateCell(Locale locale) {
        DateTimeFormatter formatter = DateTimeFormatter.ofLocalizedDate(FormatStyle.SHORT).withLocale(locale);
        String message = "Enter a valid date, for example " + formatter.format(LocalDate.of(2026, 12, 31)) + ".";
        return col -> new GridTextCell<>(text -> DateInput.parse(text, locale),
                date -> date == null ? "" : formatter.format(date), message);
    }
    /** Creates a boolean column that toggles directly on a click or Space. */
    public static TableColumn<DataRow, Boolean> booleanColumn(DataColumn<Boolean> col) {
        return new GridBooleanColumn(col);
    }
    /** Creates lookup cells that display labels and commit keys. */
    public static <T> Callback<TableColumn<DataRow, T>, TableCell<DataRow, T>> lookupCell(
            DataView dsChoices, DataColumn<T> colValue, DataColumn<String> colDisplay) {
        return col -> GridLookupCell.forRows(dsChoices, colValue, colDisplay);
    }
    /** Compares lookup keys by the text shown in their grid cells. */
    public static <T> Comparator<T> lookupComparator(DataView dsChoices, DataColumn<T> colValue,
                                                     DataColumn<String> colDisplay, Locale locale) {
        Collator collator = Collator.getInstance(locale);
        return Comparator.comparing(key -> GridLookupCell.displayText(dsChoices, colValue, colDisplay, key), collator);
    }
}
