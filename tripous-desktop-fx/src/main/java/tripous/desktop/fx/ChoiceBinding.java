/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.desktop.fx;

import java.util.List;

import javafx.beans.value.ChangeListener;
import javafx.beans.value.ObservableValue;
import javafx.collections.FXCollections;
import javafx.scene.control.ComboBox;
import javafx.scene.control.ListView;
import javafx.scene.control.SelectionMode;
import tripous.data.DataColumn;
import tripous.data.DataView;

/** Binds a single selection directly to a column of the same type. */
final class ChoiceBinding<T> extends FieldBinding<T> {
    private final ComboBox<T> cbo;
    private final ListView<T> lbo;
    private final ObservableValue<T> selection;
    private final ChangeListener<T> listener = (source, previous, value) -> writeValue(value);

    //  ● Construction
    /** Displays a fixed set of values in a list-only combo box. */
    ChoiceBinding(ComboBox<T> cbo, DataView ds, DataColumn<T> col, List<? extends T> items) {
        super(cbo, ds, col);
        this.cbo = cbo;
        lbo = null;
        cbo.setItems(FXCollections.observableArrayList(items));
        cbo.setEditable(false);
        selection = cbo.valueProperty();
        initialize();
        selection.addListener(listener);
    }
    /** Displays a fixed set of values in a single-selection list. */
    ChoiceBinding(ListView<T> lbo, DataView ds, DataColumn<T> col, List<? extends T> items) {
        super(lbo, ds, col);
        this.lbo = lbo;
        cbo = null;
        lbo.setItems(FXCollections.observableArrayList(items));
        lbo.getSelectionModel().setSelectionMode(SelectionMode.SINGLE);
        selection = lbo.getSelectionModel().selectedItemProperty();
        initialize();
        selection.addListener(listener);
    }

    //  ● Display
    /** Leaves unmatched model values intact while clearing the visible selection. */
    @Override
    void showValue(T value) {
        if (cbo != null) {
            cbo.setValue(value != null && cbo.getItems().contains(value) ? value : null);
        } else {
            int index = value == null ? -1 : lbo.getItems().indexOf(value);
            if (index < 0) {
                lbo.getSelectionModel().clearSelection();
            } else {
                lbo.getSelectionModel().select(index);
            }
        }
    }

    //  ● Lifecycle
    /** Stops posting selections to the row. */
    @Override
    void detachControl() {
        selection.removeListener(listener);
    }
}
