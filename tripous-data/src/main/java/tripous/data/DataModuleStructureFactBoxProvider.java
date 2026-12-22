/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

/** Builds a transportable description of the current module and its item tree. */
public class DataModuleStructureFactBoxProvider extends ItemFactBoxProvider {
    //  ● Structure mapping
    /** Combines the three read-only modes for presentation and retains the original flag names. */
    private static ItemStructureFieldInfo createFieldInfo(FieldDef field) {
        var result = new ItemStructureFieldInfo();
        result.setName(field.name());
        result.setTitle(field.title());
        result.setDataType(field.dataType().name());
        result.setGroup(field.group());
        result.setMaxLength(field.maxLength());
        result.setDisplayWidth(field.displayWidth());
        result.setDecimals(field.decimals());
        result.setNullable(field.isNullable());
        result.setVisible(field.isVisible());
        result.setRequired(field.isRequired());
        result.setReadOnly(field.isReadOnly() || field.isReadOnlyUI() || field.isReadOnlyEdit());
        result.setLookupSource(field.lookupSource());
        result.setLocator(field.locator());
        result.setDefaultValue(field.defaultValue());
        result.setExpression(field.expression());
        result.setSnapshotOf(field.snapshotOf());
        result.setFlags(field.jsonFlags());
        return result;
    }
    /** Visits all details, including hidden branches, and counts only item tables. */
    private static ItemStructureTableInfo createTableInfo(TableDef table, DataModuleStructureFactBoxData data) {
        var result = new ItemStructureTableInfo();
        result.setName(table.name());
        result.setTitle(table.title());
        result.setAlias(table.alias());
        result.setKeyField(table.keyField());
        result.setMasterField(table.masterField());
        result.setDetailField(table.detailField());
        result.setMasterName(table.master() == null ? null : table.master().name());
        result.setDetail(table.isDetail());
        result.setUiVisible(table.isUiVisible());
        result.setOneToOne(table.isOneToOne());
        result.setFieldCount(table.fields().size());
        result.setJoinCount(table.joins().size());
        data.setTableCount(data.tableCount() + 1);
        if (table.isUiVisible()) {
            data.setVisibleTableCount(data.visibleTableCount() + 1);
        }
        for (var field : table.fields()) {
            result.fields().add(createFieldInfo(field));
            if (field.isVisible()) {
                result.setVisibleFieldCount(result.visibleFieldCount() + 1);
            }
        }
        for (var detail : table.details()) {
            result.detailNames().add(detail.name());
            result.details().add(createTableInfo(detail, data));
        }
        return result;
    }

    //  ● Construction
    /** Creates the built-in structure provider. */
    public DataModuleStructureFactBoxProvider() {
    }

    //  ● Item data
    /** Describes the effective module definition without accessing the database. */
    @Override
    public DataModuleStructureFactBoxData getData(ItemFactBoxContext context) {
        var data = new DataModuleStructureFactBoxData();
        var module = context == null ? null : context.moduleDef();
        if (module != null) {
            data.setModuleName(module.name());
            data.setModuleTitle(module.title());
            data.setModuleGroup(module.group());
            data.setModuleClassName(module.className());
            data.setStockCount(module.stocks().size());
            if (module.table() != null) {
                data.setTable(createTableInfo(module.table(), data));
            }
        }
        return data;
    }
}
