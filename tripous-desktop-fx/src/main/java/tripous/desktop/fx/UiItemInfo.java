/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.desktop.fx;

import javafx.scene.Node;
import tripous.data.DataModule;
import tripous.data.FieldDef;
import tripous.data.IDataModule;
import tripous.data.TableDef;

/** Builds item page metadata from the visible part of a module's table tree. */
public final class UiItemInfo {
    //  ● Construction
    /** Prevents construction of this utility class. */
    private UiItemInfo() {
    }

    //  ● Tables
    /** Builds the complete item page description for a local module. */
    public static UiTableInfo createTopTableUiInfo(DataModule module) {
        return createTopTableUiInfo(module.moduleDef().table(), module);
    }
    /** Resolves visible definitions against the supplied item data source. */
    static UiTableInfo createTopTableUiInfo(TableDef definition, IDataModule source) {
        var root = createUiTableInfo(definition, source);
        addDetailUiInfo(root, definition, source);
        return root;
    }
    /** Resolves a single table without visiting its children. */
    public static UiTableInfo createUiTableInfo(TableDef definition, IDataModule source) {
        var info = new UiTableInfo();
        info.setTableDef(definition);
        info.setTable(source.getTable(definition.name()));
        return info;
    }
    /** Appends visible descendants to the two flat lists on the root. */
    public static void addDetailUiInfo(UiTableInfo root, TableDef parent, IDataModule source) {
        for (var detail : parent.details()) {
            if (!detail.isUiVisible()) {
                continue;
            }
            if (detail.isOneToOne()) {
                root.oneToOneList().add(createUiTableInfo(detail, source));
            } else {
                root.detailList().add(createDetailTableUiInfo(parent, detail, source));
            }
            addDetailUiInfo(root, detail, source);
        }
    }
    /** Resolves a detail grid while preserving its immediate parent. */
    public static UiDetailTableInfo createDetailTableUiInfo(TableDef parent, TableDef definition, IDataModule source) {
        var info = new UiDetailTableInfo();
        info.setParentTableDef(parent);
        info.setTableDef(definition);
        info.setTable(source.getTable(definition.name()));
        return info;
    }

    //  ● Editors
    /** Records a generated editor on its owning table. */
    public static void addFieldUiInfo(UiTableInfo tableInfo, FieldDef field, Node control) {
        var info = new UiFieldInfo();
        info.setTableDef(tableInfo.tableDef());
        info.setTable(tableInfo.table());
        info.setFieldDef(field);
        info.setFieldName(field.name());
        info.setControl(control);
        tableInfo.fieldList().add(info);
    }
}
