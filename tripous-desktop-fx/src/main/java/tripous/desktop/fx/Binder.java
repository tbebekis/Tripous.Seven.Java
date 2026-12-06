/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.desktop.fx;

import java.time.LocalDate;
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
import javafx.util.Callback;
import tripous.NumberTextConverter;
import tripous.data.DataColumn;
import tripous.data.DataRow;
import tripous.data.DataSource;

/** Creates bindings between JavaFX controls and Tripous data sources. */
public final class Binder {
    //  ● Construction
    /** Keeps construction on the static binding methods. */
    private Binder() {
    }

    //  ● Control binding
    /** Binds a text field to a string column and applies edits on focus loss. */
    public static Binding Bind(TextField edt, DataSource ds, DataColumn<String> col) {
        return new TextBinding<>(edt, ds, col, text -> text, value -> value);
    }
    /** Binds a numeric editor using the application locale's decimal separator. */
    public static <T extends Number> Binding BindNumber(TextField edt, DataSource ds, DataColumn<T> col, Locale locale) {
        NumberTextConverter<T> converter = new NumberTextConverter<>(col.type(), locale);
        return new TextBinding<>(edt, ds, col, converter::parse, converter::format);
    }
    /** Binds a multiline editor. Focus loss applies edits, and Shift+Enter inserts a newline. */
    public static Binding Bind(TextArea edt, DataSource ds, DataColumn<String> col) {
        return new TextBinding<>(edt, ds, col, text -> text, value -> value);
    }
    /** Binds a check box to a boolean column. */
    public static Binding Bind(CheckBox ch, DataSource ds, DataColumn<Boolean> col) {
        return new CheckBoxBinding(ch, ds, col);
    }
    /** Binds a date picker to a date column and normalizes partial date input. */
    public static Binding Bind(DatePicker picker, DataSource ds, DataColumn<LocalDate> col) {
        return new DatePickerBinding(picker, ds, col);
    }
    /** Shows lookup labels in a combo box and stores the selected lookup key. */
    public static <T> Binding Bind(ComboBox<DataRow> cbo, DataSource ds, DataColumn<T> col,
                                   DataSource dsChoices, DataColumn<T> colValue, DataColumn<String> colDisplay) {
        return new LookupBinding<>(cbo, ds, col, dsChoices, colValue, colDisplay);
    }
    /** Shows lookup labels in a single-selection list and stores the selected lookup key. */
    public static <T> Binding Bind(ListView<DataRow> lbo, DataSource ds, DataColumn<T> col,
                                   DataSource dsChoices, DataColumn<T> colValue, DataColumn<String> colDisplay) {
        return new LookupBinding<>(lbo, ds, col, dsChoices, colValue, colDisplay);
    }
    /** Binds a grid and optionally creates its columns from the table schema. */
    public static Binding Bind(TableView<DataRow> grid, DataSource ds, boolean autoCreateColumns) {
        return new GridBinding(grid, ds, autoCreateColumns);
    }

    //  ● Grid editors
    /** Creates text cells that follow the Tripous grid keyboard rules. */
    public static Callback<TableColumn<DataRow, String>, TableCell<DataRow, String>> TextCell() {
        return col -> new GridTextCell();
    }
    /** Creates lookup cells that display labels and commit keys. */
    public static <T> Callback<TableColumn<DataRow, T>, TableCell<DataRow, T>> LookupCell(
            DataSource dsChoices, DataColumn<T> colValue, DataColumn<String> colDisplay) {
        return col -> new GridLookupCell<>(dsChoices, colValue, colDisplay);
    }
}
