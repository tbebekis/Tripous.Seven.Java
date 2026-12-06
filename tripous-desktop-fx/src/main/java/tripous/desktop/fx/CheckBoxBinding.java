/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.desktop.fx;

import javafx.beans.value.ChangeListener;
import javafx.scene.control.CheckBox;
import tripous.data.DataColumn;
import tripous.data.DataSource;

/** Binds a check box to a boolean column. */
final class CheckBoxBinding extends FieldBinding<Boolean> {
    private final CheckBox ch;
    private final ChangeListener<Boolean> selectedListener = (observable, previous, selected) -> writeValue(selected);

    //  ● Construction
    /** Configures a two-state check box and listens for selection changes. */
    CheckBoxBinding(CheckBox ch, DataSource ds, DataColumn<Boolean> col) {
        super(ch, ds, col);
        this.ch = ch;
        ch.setAllowIndeterminate(false);
        initialize();
        ch.selectedProperty().addListener(selectedListener);
    }

    //  ● Synchronization
    /** Displays true as checked and false or null as unchecked. */
    @Override
    void showValue(Boolean value) {
        ch.setIndeterminate(false);
        ch.setSelected(Boolean.TRUE.equals(value));
    }

    //  ● Lifecycle
    /** Removes the check box selection listener. */
    @Override
    void detachControl() {
        ch.selectedProperty().removeListener(selectedListener);
    }
}
