/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.desktop.fx;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.sql.SQLException;
import java.util.List;
import java.util.Objects;

import javafx.beans.value.ChangeListener;
import javafx.collections.FXCollections;
import javafx.scene.control.ComboBox;
import tripous.data.DataColumn;
import tripous.data.DataView;
import tripous.data.FieldDef;
import tripous.data.LookupItem;
import tripous.data.LookupSource;
import tripous.data.TableDef;

/** Displays lookup labels and posts keys and mapped snapshots to the edited row. */
final class LookupSourceBinding<T> extends FieldBinding<T> {
    private final ComboBox<LookupItem> cbo;
    private final Class<T> type;
    private final LookupSource source;
    private final List<LookupItem> items;
    private final TableDef table;
    private final String alias;
    private final ChangeListener<LookupItem> listener = (sender, previous, item) -> select(item);

    //  ● Private methods
    /** Prefers the field's direct join alias, then the lookup table or definition name. */
    private static String snapshotAlias(FieldDef field, LookupSource source) {
        if (field != null && field.tableDef() != null) {
            var join = field.tableDef().findJoinTableByMasterKeyField(field.name());
            if (join != null && join.alias() != null && !join.alias().isBlank()) {
                return join.alias();
            }
        }
        var def = source.lookupDef();
        return def.tableName() == null || def.tableName().isBlank() ? def.name() : def.tableName();
    }
    /** Converts text and numeric keys without rounding integral values. */
    private T key(Object value) {
        if (value == null || value instanceof String text && text.isBlank()) {
            return null;
        }
        if (type.isInstance(value)) {
            return type.cast(value);
        }
        if (type == String.class) {
            return type.cast(value.toString());
        }
        if (Number.class.isAssignableFrom(type)) {
            var number = new BigDecimal(value.toString().strip());
            if (type == Integer.class) {
                return type.cast(number.intValueExact());
            }
            if (type == Long.class) {
                return type.cast(number.longValueExact());
            }
            if (type == Short.class) {
                return type.cast(number.shortValueExact());
            }
            if (type == Byte.class) {
                return type.cast(number.byteValueExact());
            }
            if (type == BigInteger.class) {
                return type.cast(number.toBigIntegerExact());
            }
            if (type == BigDecimal.class) {
                return type.cast(number);
            }
        }
        throw new IllegalArgumentException("Incompatible lookup key for " + type.getName());
    }
    /** Rejects incompatible sources before exposing choices to a JavaFX selection listener. */
    private void checkKeys() {
        for (LookupItem item : items) {
            if (!item.isNullItem()) {
                try {
                    key(item.value());
                } catch (IllegalArgumentException | ArithmeticException exception) {
                    throw new IllegalArgumentException("Invalid key in lookup '" + source.lookupDef().name()
                            + "' for " + type.getSimpleName(), exception);
                }
            }
        }
    }
    /** Updates snapshots on the original edited row even if posting changes the current position. */
    private void select(LookupItem item) {
        T value = item == null || item.isNullItem() ? null : key(item.value());
        var row = writeValue(value);
        if (row != null && table != null) {
            table.assignLookupSnapshots(row, alias, value == null ? null : item.row());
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
        this.source = Objects.requireNonNull(source, "lookup source");
        type = col.type();
        table = field == null ? null : field.tableDef();
        alias = snapshotAlias(field, source);
        items = source.getList();
        checkKeys();
        cbo.setEditable(false);
        cbo.setItems(FXCollections.observableArrayList(items));
        initialize();
        cbo.valueProperty().addListener(listener);
    }

    //  ● Display
    /** Matches keys through the source and keeps missing keys intact during refresh. */
    @Override
    void showValue(T value) {
        if (choicesChanged()) {
            checkKeys();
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
