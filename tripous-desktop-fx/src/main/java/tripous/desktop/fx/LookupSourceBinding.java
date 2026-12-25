/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.desktop.fx;

import java.sql.SQLException;
import java.util.List;
import java.util.Objects;

import javafx.beans.value.ChangeListener;
import javafx.collections.FXCollections;
import javafx.scene.control.ComboBox;
import tripous.data.DataColumn;
import tripous.data.DataRow;
import tripous.data.DataView;
import tripous.data.FieldDef;
import tripous.data.LookupItem;
import tripous.data.LookupSource;
import tripous.data.TableDef;

/** Displays lookup labels and posts keys and mapped snapshots to the edited row. */
final class LookupSourceBinding<T> extends FieldBinding<T> {
    private final ComboBox<LookupItem> cbo;
    private final DataView DS;
    private final DataColumn<T> col;
    private LookupSource source;
    private List<LookupItem> items;
    private final TableDef table;
    private final String alias;
    private final ChangeListener<LookupItem> listener = (sender, previous, item) -> select(item);

    //  ● Private methods
    /** Rejects incompatible sources before exposing choices to a JavaFX selection listener. */
    private void checkKeys(LookupSource source, List<LookupItem> items) {
        for (LookupItem item : items) {
            if (!item.isNullItem()) {
                try {
                    LookupValues.key(col.type(), item.value());
                } catch (IllegalArgumentException | ArithmeticException exception) {
                    throw new IllegalArgumentException("Invalid key in lookup '" + source.lookupDef().name()
                            + "' for " + col.type().getSimpleName(), exception);
                }
            }
        }
    }
    /** Validates replacement choices before exposing them or notifying selection listeners. */
    private void replaceSource(LookupSource replacement) {
        try {
            var choices = replacement.getList();
            checkKeys(replacement, choices);
            source = replacement;
            items = choices;
            refresh();
        } catch (SQLException failure) {
            throw new IllegalStateException("Cannot load replacement choices for " + col.name(), failure);
        }
    }
    /** Updates snapshots on the original edited row even if posting changes the current position. */
    private void select(LookupItem item) {
        if (isRefreshing()) {
            return;
        }
        T value = item == null || item.isNullItem() ? null : LookupValues.key(col.type(), item.value());
        assign(value, value == null ? null : item.row());
    }
    /** Applies a dropdown or dialog selection to the same original row. */
    private void assign(T value, DataRow sourceRow) {
        var row = writeValue(value);
        if (table != null && LookupValues.retainsKey(row, col, value)) {
            table.assignLookupSnapshots(row, alias, sourceRow);
        }
    }
    /** Detects reloaded choices, including equal items backed by new source rows. */
    private boolean choicesChanged() {
        if (items.size() != cbo.getItems().size()) {
            return true;
        }
        for (int i = 0; i < items.size(); i++) {
            if (items.get(i) != cbo.getItems().get(i)) {
                return true;
            }
        }
        return false;
    }

    //  ● Construction
    /** Loads the source before installing any listeners or changing the combo box. */
    LookupSourceBinding(ComboBox<LookupItem> cbo, DataView ds, DataColumn<T> col,
                        LookupSource source, FieldDef field) throws SQLException {
        super(cbo, ds, col);
        this.cbo = cbo;
        DS = ds;
        this.source = Objects.requireNonNull(source, "lookup source");
        this.col = col;
        table = field == null ? null : field.tableDef();
        alias = LookupValues.snapshotAlias(field, source);
        items = source.getList();
        checkKeys(source, items);
        cbo.setEditable(false);
        cbo.setItems(FXCollections.observableArrayList(items));
        initialize();
        cbo.valueProperty().addListener(listener);
    }

    //  ● Reference menu
    /** Returns the active source, including replacements supplied by a remote reload. */
    @Override
    public LookupSource lookupSource() {
        return source;
    }
    /** Reuses the selection path so clearing also clears the original row's snapshots. */
    @Override
    ReferenceContextMenu.Target referenceTarget() {
        return new ReferenceContextMenu.Target(this, cbo, fieldDef(), col, DS, null, () -> source,
                this::canWrite, (command, selection) -> assign(LookupValues.key(col.type(), selection.key()), selection.row()),
                (replacement, keepEditor) -> replaceSource(replacement));
    }

    //  ● Display
    /** Matches keys through the source and keeps missing keys intact during refresh. */
    @Override
    void showValue(T value) {
        if (choicesChanged()) {
            checkKeys(source, items);
            cbo.getItems().setAll(items);
        }
        try {
            cbo.setValue(source.findItem(value));
        } catch (SQLException exception) {
            throw new IllegalStateException("Cannot match a key in the loaded lookup.", exception);
        }
    }

    //  ● Lifecycle
    /** Detaches the editor without clearing the caller's source. */
    @Override
    void detachControl() {
        cbo.valueProperty().removeListener(listener);
    }
}
