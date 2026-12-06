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

import javafx.scene.control.Control;
import tripous.data.DataColumn;
import tripous.data.DataRow;
import tripous.data.DataSource;
import tripous.data.DataTableEvent;

/** Shares current-row synchronization and listener lifetime across field bindings. */
abstract class FieldBinding<T> extends Binding {
    private final Control control;
    private final DataSource DS;
    private final DataColumn<T> col;
    private final boolean initiallyDisabled;
    private final Consumer<DataSource.PositionChangedArgs> positionListener = this::positionChanged;
    private final Consumer<DataTableEvent> dataListener = this::dataChanged;
    private DataRow displayedRow;
    private T displayedValue;
    private boolean updating;
    private boolean closed;

    //  ● Private methods
    /** Updates the control when the current row changes. */
    private void positionChanged(DataSource.PositionChangedArgs args) {
        if (args.previousRow() != args.row()) {
            refresh(false);
        }
    }
    /** Updates the control for relevant edits or a table-wide change. */
    private void dataChanged(DataTableEvent event) {
        if (event.kind() == DataTableEvent.Kind.RowModified
                && (event.row() != DS.current()
                || (event.column() != null
                && !event.column().name().equalsIgnoreCase(col.name())))) {
            return;
        }
        refresh(false);
    }
    /** Returns the current row if it has a compatible column. */
    private DataRow boundRow() {
        DataRow row = DS.current();
        DataColumn<?> actual = row == null ? null : row.findColumn(col.name());
        return actual != null && actual.type() == col.type() ? row : null;
    }
    /** Renders the field when its backing row or value changes. */
    private void refresh(boolean forced) {
        DataRow row = boundRow();
        T value = row == null ? null : row.get(col);
        if (forced || displayedRow != row || !Objects.equals(displayedValue, value)) {
            displayedRow = row;
            displayedValue = value;
            updateControl(() -> {
                showValue(value);
                control.setDisable(initiallyDisabled || row == null);
            });
        }
    }
    /** Suppresses writes while the binding updates the control. */
    private void updateControl(Runnable update) {
        boolean alreadyUpdating = updating;
        updating = true;
        try {
            update.run();
        } finally {
            updating = alreadyUpdating;
        }
    }

    //  ● Construction
    /** Stores the control and column before a concrete binding installs its handlers. */
    FieldBinding(Control control, DataSource ds, DataColumn<T> col) {
        this.control = Objects.requireNonNull(control, "control");
        this.DS = Objects.requireNonNull(ds, "data source");
        this.col = Objects.requireNonNull(col, "column");
        initiallyDisabled = control.isDisable();
    }

    //  ● Initialization
    /** Initializes the control and subscribes to the data source. */
    final void initialize() {
        refresh(true);
        DS.addPositionListener(positionListener);
        DS.addDataListener(dataListener);
    }

    //  ● Event handling
    /** Writes a user edit to the current row. */
    final void writeValue(T value) {
        if (!updating && !closed && !control.isDisabled()) {
            DataRow row = boundRow();
            if (row != null) {
                row.set(col, value);
            }
        }
    }

    //  ● Display
    /** Re-renders the current value after a change to the control's choices. */
    final void refreshChoices(Runnable replaceChoices) {
        updateControl(() -> {
            replaceChoices.run();
            refresh(true);
        });
    }
    /** Displays a model value in the bound control. */
    abstract void showValue(T value);

    //  ● Lifecycle
    /** Removes the installed control and data listeners once. */
    @Override
    public final void close() {
        if (!closed) {
            closed = true;
            DS.removePositionListener(positionListener);
            DS.removeDataListener(dataListener);
            detachControl();
            control.setDisable(initiallyDisabled);
        }
    }
    /** Removes listeners installed by the concrete control binding. */
    abstract void detachControl();
}
