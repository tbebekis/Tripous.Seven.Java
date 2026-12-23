/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.desktop.fx;

import javafx.beans.value.ChangeListener;
import javafx.beans.value.ObservableValue;
import javafx.scene.control.CheckBox;
import tripous.Sys;
import tripous.data.DataColumn;
import tripous.data.DataView;
import tripous.data.FieldDef;

/** Binds a check box to a boolean or integral flag column. */
final class CheckBoxBinding<T> extends FieldBinding<T> {
    private final CheckBox ch;
    private final T checked;
    private final T unchecked;
    private final ChangeListener<Boolean> selectedListener = this::selectionChanged;

    //  ● Private methods
    /** Writes the selected state using the column's storage type. */
    private void selectionChanged(ObservableValue<? extends Boolean> source,
                                  Boolean previous, Boolean selected) {
        writeValue(selected ? checked : unchecked);
    }

    //  ● Construction
    /** Configures a two-state check box and listens for selection changes. */
    CheckBoxBinding(CheckBox ch, DataView ds, DataColumn<T> col, FieldDef field) {
        super(ch, ds, col);
        if (col.type() != Boolean.class && !col.isCheckBox() && (field == null || !field.isBoolean())) {
            throw new IllegalArgumentException("An integral check box requires Boolean field metadata.");
        }
        checked = FieldFormats.flag(col.type(), true);
        unchecked = FieldFormats.flag(col.type(), false);
        this.ch = ch;
        ch.setAllowIndeterminate(false);
        initialize();
        ch.selectedProperty().addListener(selectedListener);
    }

    //  ● Synchronization
    /** Displays true as checked and false or null as unchecked. */
    @Override
    void showValue(T value) {
        ch.setIndeterminate(false);
        ch.setSelected(Sys.toBoolean(value));
    }

    //  ● Lifecycle
    /** Removes the check box selection listener. */
    @Override
    void detachControl() {
        ch.selectedProperty().removeListener(selectedListener);
    }
}
