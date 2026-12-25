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
import java.util.function.Predicate;

import javafx.scene.Node;
import javafx.scene.control.TextInputControl;
import tripous.data.DataColumn;
import tripous.data.DataRow;
import tripous.data.DataTable;
import tripous.data.DataTableEvent;
import tripous.data.DataView;
import tripous.data.FieldDef;
import tripous.data.LocatorDef;
import tripous.data.LocatorMapPlan;
import tripous.data.LookupSource;

/** Shares current-row synchronization and listener lifetime across field bindings. */
public abstract class FieldBinding<T> extends Binding {
    private final Node control;
    private final DataView DS;
    private final DataColumn<T> col;
    private final boolean initiallyDisabled;
    private final Predicate<DataView.PositionChangedArgs> positionChangingListener = args -> postBeforeNavigation();
    private final Consumer<DataView.PositionChangedArgs> positionListener = this::positionChanged;
    private final Consumer<DataTableEvent> dataListener = this::dataChanged;
    private DataRow displayedRow;
    private T displayedValue;
    private boolean updating;
    private boolean closed;
    private Runnable onClose;
    private boolean readOnly;
    private boolean fieldReadOnly;
    private boolean readOnlyEdit;
    private boolean restoreEditable;
    private boolean nullable = true;
    private FieldDef field;
    private ReferenceContextMenu referenceMenu;

    //  ● Private methods
    /** Updates the control when the current row changes. */
    private void positionChanged(DataView.PositionChangedArgs args) {
        if (!closed && args.previousRow() != args.row()) {
            refresh(false);
        }
    }
    /** Updates the control for relevant edits or a table-wide change. */
    private void dataChanged(DataTableEvent event) {
        if (closed) {
            return;
        }
        if (event.kind() == DataTableEvent.Kind.ColumnChanged) {
            var changed = event.column();
            if (event.row() != DS.current() || (changed != null
                    && !changed.name().equalsIgnoreCase(col.name()) && !usesColumn(changed))) {
                return;
            }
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
        if (forced || displayedRow != row || !Objects.equals(displayedValue, value) || displayChanged(row)) {
            displayedRow = row;
            displayedValue = value;
            runRefreshing(() -> {
                showValue(value);
                if (!isDisplayOnly()) {
                    boolean disable = readOnly && !(control instanceof TextInputControl) && !(control instanceof LocatorBox);
                    control.setDisable(initiallyDisabled || row == null || disable);
                }
            });
        }
    }

    //  ● Construction
    /** Stores the control and column before a concrete binding installs its handlers. */
    FieldBinding(Node control, DataView ds, DataColumn<T> col) {
        this.control = Objects.requireNonNull(control, "control");
        this.DS = Objects.requireNonNull(ds, "data source");
        this.col = Objects.requireNonNull(col, "column");
        initiallyDisabled = control.isDisable();
    }

    //  ● Properties
    /** Returns the bound JavaFX node, including image views and composite editors. */
    public final Node control() {
        return control;
    }
    /** Returns the bound column name. */
    public final String fieldName() {
        return col.name();
    }
    /** Returns the column supplied at binding time. */
    public final DataColumn<T> dataColumn() {
        return col;
    }
    /** Returns the work table backing this binding's view. */
    public final DataTable table() {
        return DS.table();
    }
    /** Returns the storage type of the bound column. */
    public final Class<T> dataType() {
        return col.type();
    }
    /** Returns the optional field definition supplied by the item binder. */
    public final FieldDef fieldDef() {
        return field;
    }
    /** Returns the current lookup source, or null for other editors. */
    public LookupSource lookupSource() {
        return null;
    }
    /** Returns the locator definition, or null for other editors. */
    public LocatorDef locatorDef() {
        return null;
    }
    /** Returns a copy of the locator display mappings, or null for other editors. */
    public LocatorMapPlan locatorMapPlan() {
        return null;
    }
    /** Returns the attached reference menu, or null when none is attached. */
    public final ReferenceContextMenu referenceContextMenu() {
        return referenceMenu;
    }

    //  ● Initialization
    /** Initializes the control and subscribes to the data source. */
    final void initialize() {
        refresh(true);
        DS.addPositionChangingListener(positionChangingListener);
        DS.addPositionListener(positionListener);
        DS.addDataListener(dataListener);
    }
    /** Combines storage nullability with the independent business requirement for a value. */
    static boolean allowsNull(DataColumn<?> col, FieldDef field) {
        return col.allowDbNull() && (field == null || field.isNullable() && !field.isRequired());
    }
    /** Applies the field constraints once when the item binder takes ownership. */
    final void manage(FieldDef field, Runnable action, boolean pageReadOnly, boolean inserting) {
        onClose = action;
        this.field = field;
        if (isDisplayOnly()) {
            readOnly = true;
            return;
        }
        fieldReadOnly = field != null && (field.isReadOnly() || field.isReadOnlyUI());
        readOnlyEdit = field != null && field.isReadOnlyEdit();
        nullable = allowsNull(col, field);
        setPageReadOnly(pageReadOnly, inserting);
    }
    /** Applies a temporary restriction without relaxing field or storage constraints. */
    final void setPageReadOnly(boolean value, boolean inserting) {
        if (closed || isDisplayOnly()) {
            return;
        }
        boolean locked = value || fieldReadOnly || col.readOnly() || col.isComputed() || (readOnlyEdit && !inserting);
        if (locked == readOnly) {
            return;
        }
        readOnly = locked;
        if (control instanceof LocatorBox box) {
            if (locked) {
                restoreEditable = !box.isReadOnly();
                box.setReadOnly(true);
            } else if (restoreEditable) {
                box.setReadOnly(false);
                restoreEditable = false;
            }
        } else if (control instanceof TextInputControl edt) {
            if (locked) {
                restoreEditable = edt.isEditable();
                if (restoreEditable) {
                    edt.setEditable(false);
                    if (edt.isFocused()) {
                        refresh(true);
                    }
                }
            } else if (restoreEditable) {
                edt.setEditable(true);
                restoreEditable = false;
            }
        } else {
            control.setDisable(initiallyDisabled || locked || boundRow() == null);
        }
    }
    /** Returns whether both the column and the field permit null edits. */
    final boolean isNullable() {
        return nullable;
    }
    /** Reports an unposted editor value without validating it. */
    boolean hasPendingEdit() {
        return false;
    }
    /** Validates required fields even when their initial value was null. */
    final boolean applyItemEdit() {
        if (closed || readOnly || control.isDisabled()
                || (control instanceof TextInputControl edt && !edt.isEditable())) {
            return true;
        }
        if (!postBeforeNavigation()) {
            return false;
        }
        DataRow row = boundRow();
        return nullable || row == null || !row.isNullOrEmpty(col);
    }
    /** Reports whether a form will validate pending input before saving. */
    final boolean isManaged() {
        return onClose != null;
    }

    //  ● Event handling
    /** Reports whether an editor change can be applied to the displayed row. */
    final boolean canWrite() {
        return !updating && !closed && !readOnly && !control.isDisabled() && displayedRow == DS.current();
    }
    /** Returns the row that accepted a user edit, or null when the edit was suppressed. */
    final DataRow writeValue(T value) {
        if (canWrite()) {
            if (!nullable && (value == null || value instanceof String text && text.isBlank())) {
                refresh(true);
                return null;
            }
            DataRow row = boundRow();
            if (row != null) {
                row.set(col, value);
                return row;
            }
        }
        return null;
    }
    /** Posts any pending edit and reports whether navigation may continue. */
    boolean postBeforeNavigation() {
        return true;
    }

    //  ● Display
    /** Reports whether a secondary column contributes to the displayed value. */
    boolean usesColumn(DataColumn<?> column) {
        return false;
    }
    /** Checks additional display values after a column or batch update. */
    boolean displayChanged(DataRow row) {
        return false;
    }
    /** Reports whether the node only renders data and has no editor state to manage. */
    boolean isDisplayOnly() {
        return false;
    }
    /** Reports whether this binding is suppressing writes during a control update. */
    public final boolean isRefreshing() {
        return updating;
    }
    /**
     * Runs a synchronous editor update without posting changes through this binding.
     * Nested calls restore the previous state even when the action throws.
     */
    public final void runRefreshing(Runnable action) {
        Objects.requireNonNull(action, "action");
        boolean previous = updating;
        updating = true;
        try {
            action.run();
        } finally {
            updating = previous;
        }
    }
    /** Reloads the current value even if only the editor contents have changed. */
    public final void refresh() {
        if (!closed) {
            refresh(true);
        }
    }
    /** Re-renders the current value after a change to the control's choices. */
    final void refreshChoices(Runnable replaceChoices) {
        runRefreshing(() -> {
            replaceChoices.run();
            refresh(true);
        });
    }
    /** Displays a model value in the bound control. */
    abstract void showValue(T value);

    //  ● Reference editors
    /** Provides the reference metadata only for supported controls. */
    ReferenceContextMenu.Target referenceTarget() {
        return null;
    }
    /** Owns the editor menu until the binding is released. */
    final void attachMenu(ReferenceContextMenu menu) {
        if (closed || referenceMenu != null) {
            throw new IllegalStateException("Binding is closed or already has a reference menu.");
        }
        referenceMenu = menu;
    }

    //  ● Lifecycle
    /** Removes the installed control and data listeners once. */
    @Override
    public final void close() {
        if (!closed) {
            closed = true;
            DS.removePositionChangingListener(positionChangingListener);
            DS.removePositionListener(positionListener);
            DS.removeDataListener(dataListener);
            if (onClose != null) {
                onClose.run();
                onClose = null;
            }
            if (referenceMenu != null) {
                referenceMenu.close();
                referenceMenu = null;
            }
            detachControl();
            if (restoreEditable && control instanceof LocatorBox box) {
                box.setReadOnly(false);
            }
            if (restoreEditable && control instanceof TextInputControl edt) {
                edt.setEditable(true);
            }
            if (!isDisplayOnly()) {
                control.setDisable(initiallyDisabled);
            }
        }
    }
    /** Removes listeners installed by the concrete control binding. */
    abstract void detachControl();
}
