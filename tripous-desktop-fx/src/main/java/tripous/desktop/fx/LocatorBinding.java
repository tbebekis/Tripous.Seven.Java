/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.desktop.fx;

import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import java.util.function.Consumer;

import tripous.data.DataColumn;
import tripous.data.DataRow;
import tripous.data.DataView;
import tripous.data.FieldDef;
import tripous.data.LocatorDef;
import tripous.data.LocatorMapPlan;
import tripous.data.LocatorMapper;

/** Binds a locator to one reference key and the display columns of its work row. */
final class LocatorBinding<T> extends FieldBinding<T> {
    private final LocatorBox box;
    private final boolean ownsSearch;
    private final DataView DS;
    private final DataColumn<T> col;
    private final LocatorMapper mapper = new LocatorMapper();
    private final LocatorMapPlan plan;
    private final Map<String, Object> displayed = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
    private final Consumer<DataRow> selected = this::select;

    //  ● Selection
    /** Writes the key first. Filtering may change the current row during that write. */
    private void select(DataRow source) {
        if (!canWrite() || box.isReadOnly()) {
            return;
        }
        DataRow target;
        T key;
        try {
            key = source == null ? null : LookupValues.key(col.type(), source.get(box.locatorDef().keyField()));
            target = writeValue(key);
            if (LookupValues.retainsKey(target, col, key)) {
                mapper.apply(plan, key == null ? null : source, target);
            }
        } finally {
            refresh();
        }
        // Unmapped source fields are available only for the row that accepted this selection.
        if (source != null && key != null && isManaged() && DS.current() == target
                && LookupValues.retainsKey(target, col, key)) {
            box.refreshTargetBoxes(source);
        }
    }
    /** Reads an optional mapped work column, including join aliases and snapshots. */
    private static Object value(DataRow row, String name) {
        return row != null && row.containsColumn(name) ? row.get(name) : null;
    }

    //  ● Construction
    /** Resolves the display plan once and borrows the binder's view. */
    LocatorBinding(LocatorBox box, DataView ds, DataColumn<T> col, FieldDef field, LocatorDef definition,
                   IDetailReferenceSource provider) {
        super(box, ds, col);
        ownsSearch = provider != null;
        this.box = box;
        this.DS = ds;
        this.col = col;
        plan = mapper.createPlan(definition, field.tableDef(), field);
        // The field binding validates nullability and converts the key to its actual storage type.
        plan.items().removeIf(item -> item.targetField().equalsIgnoreCase(col.name()));
        for (var item : plan.items()) {
            displayed.put(item.targetField(), null);
        }
        box.setLocatorDef(definition);
        box.setContextRowProvider(ds);
        initialize();
        box.addRowSelectedListener(selected);
        if (ownsSearch) {
            box.setRemoteSearchAsync(request -> provider.searchLocatorAsync(field, request));
        }
    }

    //  ● Reference menu
    /** Returns the definition used by the locator editor. */
    @Override
    public LocatorDef locatorDef() {
        return box.locatorDef();
    }
    /** Copies the display plan so callers cannot change the active assignment rules. */
    @Override
    public LocatorMapPlan locatorMapPlan() {
        var copy = new LocatorMapPlan();
        copy.setLocatorName(plan.locatorName());
        copy.setReferenceField(plan.referenceField());
        for (var item : plan.items()) {
            copy.add(item.sourceField(), item.targetField());
        }
        return copy;
    }
    /** Uses the same key and display plan as an ordinary locator selection. */
    @Override
    ReferenceContextMenu.Target referenceTarget() {
        return new ReferenceContextMenu.Target(this, box.menuButton(), fieldDef(), col, DS, box.locatorDef(), null,
                () -> canWrite() && !box.isReadOnly() && box.contextRowProvider() == DS, (command, selection) -> {
                    if (selection.row() == null && selection.key() != null) {
                        writeValue(LookupValues.key(col.type(), selection.key()));
                    } else {
                        select(selection.row());
                    }
                }, null);
    }

    //  ● Display
    /** Includes mapped values even when the reference key stays unchanged. */
    @Override
    boolean usesColumn(DataColumn<?> column) {
        return displayed.containsKey(column.name());
    }
    /** Detects changed mapped values without discarding search text on unrelated edits. */
    @Override
    boolean displayChanged(DataRow row) {
        for (var entry : displayed.entrySet()) {
            if (!Objects.equals(entry.getValue(), value(row, entry.getKey()))) {
                return true;
            }
        }
        return false;
    }
    /** Reads the current work row without issuing a locator request. */
    @Override
    void showValue(T key) {
        var row = DS.current();
        displayed.replaceAll((name, previous) -> value(row, name));
        box.setKeyValue(key);
        box.refreshTargetBoxes(row, plan);
    }

    //  ● Lifetime
    /** Invalidates pending searches and leaves the caller's control and view reusable. */
    @Override
    void detachControl() {
        box.removeRowSelectedListener(selected);
        if (box.contextRowProvider() == DS) {
            if (ownsSearch) {
                box.setRemoteSearchAsync(null);
            }
            box.setContextRowProvider(null);
        }
    }
}
