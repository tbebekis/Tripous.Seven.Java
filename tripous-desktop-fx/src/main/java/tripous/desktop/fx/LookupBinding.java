/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.desktop.fx;

import java.util.Objects;
import java.util.function.Consumer;

import javafx.beans.value.ChangeListener;
import javafx.beans.value.ObservableValue;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Control;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.SelectionMode;
import tripous.data.DataColumn;
import tripous.data.DataRow;
import tripous.data.DataSource;

/** Displays lookup rows while storing their key in the bound column. */
final class LookupBinding<T> extends FieldBinding<T> {
    private final DataSource dsChoices;
    private final DataColumn<T> colValue;
    private final ObservableList<DataRow> choices = FXCollections.observableArrayList();
    private final ObservableValue<DataRow> selection;
    private final Consumer<DataRow> select;
    private final Runnable refreshLabels;
    private final Runnable choicesListener = this::reloadChoices;
    private final ChangeListener<DataRow> selectionListener = this::selectionChanged;

    //  ● Private methods
    /** Loads the choices and subscribes to changes from both sources. */
    private void connect() {
        choices.setAll(dsChoices.rows());
        refreshLabels.run();
        initialize();
        selection.addListener(selectionListener);
        dsChoices.addChangeListener(choicesListener);
    }
    /** Writes the selected lookup key to the edited row. */
    private void selectionChanged(ObservableValue<? extends DataRow> observable, DataRow previous, DataRow row) {
        writeValue(row == null ? null : row.get(colValue));
    }
    /** Refreshes the choices while preserving the field's stored key. */
    private void reloadChoices() {
        refreshChoices(() -> {
            choices.setAll(dsChoices.rows());
            refreshLabels.run();
        });
    }

    //  ● Construction
    /** Binds a list-only combo box to the lookup rows. */
    LookupBinding(ComboBox<DataRow> cbo, DataSource ds, DataColumn<T> col,
                  DataSource dsChoices, DataColumn<T> colValue, DataColumn<String> colDisplay) {
        this(cbo, ds, col, dsChoices, colValue, colDisplay, cbo.valueProperty(), cbo::setValue,
                () -> cbo.setButtonCell(new DisplayCell(colDisplay)));
        cbo.setEditable(false);
        cbo.setCellFactory(view -> new DisplayCell(colDisplay));
        cbo.setItems(choices);
        connect();
    }
    /** Binds a single-selection list box to the lookup rows. */
    LookupBinding(ListView<DataRow> lbo, DataSource ds, DataColumn<T> col,
                  DataSource dsChoices, DataColumn<T> colValue, DataColumn<String> colDisplay) {
        this(lbo, ds, col, dsChoices, colValue, colDisplay, lbo.getSelectionModel().selectedItemProperty(),
                row -> {
                    if (row == null) {
                        lbo.getSelectionModel().clearSelection();
                    } else {
                        lbo.getSelectionModel().select(row);
                    }
                }, lbo::refresh);
        lbo.getSelectionModel().setSelectionMode(SelectionMode.SINGLE);
        lbo.setCellFactory(view -> new DisplayCell(colDisplay));
        lbo.setItems(choices);
        connect();
    }
    /** Stores the control-specific selection and rendering operations. */
    private LookupBinding(Control control, DataSource ds, DataColumn<T> col,
                          DataSource dsChoices, DataColumn<T> colValue, DataColumn<String> colDisplay,
                          ObservableValue<DataRow> selection, Consumer<DataRow> select, Runnable refreshLabels) {
        super(control, ds, col);
        this.dsChoices = Objects.requireNonNull(dsChoices, "lookup source");
        this.colValue = Objects.requireNonNull(colValue, "lookup value column");
        Objects.requireNonNull(colDisplay, "lookup display column");
        this.selection = selection;
        this.select = select;
        this.refreshLabels = refreshLabels;
    }

    //  ● Synchronization
    /** Selects the lookup row for the stored key, or clears an unmatched selection. */
    @Override
    void showValue(T value) {
        DataRow match = null;
        if (value != null) {
            for (DataRow row : choices) {
                if (Objects.equals(value, row.get(colValue))) {
                    match = row;
                    break;
                }
            }
        }
        select.accept(match);
    }

    //  ● Lifecycle
    /** Removes the control and lookup source listeners. */
    @Override
    void detachControl() {
        selection.removeListener(selectionListener);
        dsChoices.removeChangeListener(choicesListener);
    }

    /** Renders a lookup row using its configured display column. */
    private static final class DisplayCell extends ListCell<DataRow> {
        private final DataColumn<String> colDisplay;

        //  ● Construction
        /** Creates a cell for the lookup label. */
        DisplayCell(DataColumn<String> colDisplay) {
            this.colDisplay = colDisplay;
        }

        //  ● Display
        /** Shows the display column for nonempty cells. */
        @Override
        protected void updateItem(DataRow row, boolean empty) {
            super.updateItem(row, empty);
            setText(empty || row == null ? null : row.get(colDisplay));
        }
    }
}
