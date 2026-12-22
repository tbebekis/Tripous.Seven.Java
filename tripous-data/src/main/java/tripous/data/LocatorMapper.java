/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

/** Plans and applies assignments from a locator result to an item row. */
public class LocatorMapper {
    //  ● Field matching
    /** Returns the first declared name or alias match in this table alone. */
    private static FieldDef findDeclaredField(TableDef table, String name) {
        for (var field : table.fields()) {
            if (name.equalsIgnoreCase(field.name()) || name.equalsIgnoreCase(field.alias())) {
                return field;
            }
        }
        return null;
    }

    //  ● Construction
    /** Creates a mapper for local selections and packet generation. */
    public LocatorMapper() {
    }

    //  ● Row access
    /** Writes a value when the destination exists, is writable and allows the supplied null. */
    protected void setTargetRowValue(DataRow targetRow, String targetField, Object value) {
        if (targetRow == null || targetField == null || targetField.isBlank()) {
            return;
        }
        var col = targetRow.findColumn(targetField);
        if (col != null && !col.readOnly() && (value != null || col.allowDbNull())) {
            targetRow.set(col.name(), value);
        }
    }
    /** Returns the selected value or null for a cleared selection or absent column. */
    protected Object getSourceRowValue(DataRow sourceRow, String sourceField) {
        if (sourceRow == null || sourceField == null || sourceField.isBlank()) {
            return null;
        }
        var col = sourceRow.findColumn(sourceField);
        return col == null ? null : sourceRow.get(col);
    }

    //  ● Target resolution
    /** Returns the first local snapshot of the joined column, or null. */
    protected FieldDef findSnapshotField(TableDef targetTable, TableDef joinTable, FieldDef joinField) {
        if (targetTable == null || joinTable == null || joinField == null) {
            return null;
        }
        for (var field : targetTable.fields()) {
            if (field.snapshotOf() != null && !field.snapshotOf().isBlank()) {
                var source = field.getSnapshotSource();
                if (source.alias().equalsIgnoreCase(joinTable.alias())
                        && source.column().equalsIgnoreCase(joinField.name())) {
                    return field;
                }
            }
        }
        return null;
    }
    /** Prefers a snapshot, then the direct join field, then a local field. */
    protected FieldDef findTargetField(TableDef targetTable, FieldDef referenceField, String sourceField) {
        if (targetTable == null || referenceField == null || sourceField == null || sourceField.isBlank()) {
            return null;
        }
        var join = targetTable.findJoinTableByMasterKeyField(referenceField.name());
        var joined = join == null ? null : findDeclaredField(join, sourceField);
        if (joined != null) {
            var snapshot = findSnapshotField(targetTable, join, joined);
            return snapshot == null ? joined : snapshot;
        }
        return findDeclaredField(targetTable, sourceField);
    }

    //  ● Mapping
    /** Maps the key first and keeps the first result for each destination column. */
    public LocatorMapPlan createPlan(LocatorDef locatorDef, TableDef targetTable, FieldDef referenceField) {
        var plan = new LocatorMapPlan();
        plan.setLocatorName(locatorDef == null ? null : locatorDef.name());
        plan.setReferenceField(referenceField == null ? null : referenceField.name());
        if (locatorDef == null || targetTable == null || referenceField == null) {
            return plan;
        }
        plan.add(locatorDef.keyField(), referenceField.name());
        var join = targetTable.findJoinTableByMasterKeyField(referenceField.name());
        for (var source : locatorDef.getResultFields()) {
            if (locatorDef.keyField().equalsIgnoreCase(source)) {
                continue;
            }
            var target = findTargetField(targetTable, referenceField, source);
            if (target == null) {
                continue;
            }
            String column = join != null && join.fields().contains(target)
                    ? TableDef.joinColumnName(join, target) : target.name();
            if (plan.items().stream().noneMatch(item -> column.equalsIgnoreCase(item.targetField()))) {
                plan.add(source, column);
            }
        }
        return plan;
    }
    /** Applies assignments in order. A null source clears eligible targets and a missing source column leaves its target intact. */
    public void apply(LocatorMapPlan plan, DataRow sourceRow, DataRow targetRow) {
        if (plan == null || targetRow == null) {
            return;
        }
        for (var item : plan.items()) {
            if (sourceRow != null && sourceRow.findColumn(item.sourceField()) == null) {
                continue;
            }
            setTargetRowValue(targetRow, item.targetField(), getSourceRowValue(sourceRow, item.sourceField()));
        }
    }
}
