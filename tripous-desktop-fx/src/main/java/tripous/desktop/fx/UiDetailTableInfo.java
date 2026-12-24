/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.desktop.fx;

import javafx.scene.control.TableView;
import tripous.data.DataRow;
import tripous.data.MemTable;
import tripous.data.TableDef;

/** Describes a detail grid and its immediate master definition. */
public class UiDetailTableInfo {
    private TableDef tableDef;
    private MemTable tbl;
    private TableDef parentTableDef;
    private TableView<DataRow> grid;

    //  ● Construction
    /** Creates an empty entry for UiItemInfo to populate. */
    public UiDetailTableInfo() {
    }

    //  ● Properties
    /** Returns the table definition. */
    public TableDef tableDef() {
        return tableDef;
    }
    /** Sets the table definition. */
    public void setTableDef(TableDef value) {
        tableDef = value;
    }
    /** Returns the item table. */
    public MemTable table() {
        return tbl;
    }
    /** Sets the item table. */
    public void setTable(MemTable value) {
        tbl = value;
    }
    /** Returns the immediate master definition. */
    public TableDef parentTableDef() {
        return parentTableDef;
    }
    /** Sets the immediate master definition. */
    public void setParentTableDef(TableDef value) {
        parentTableDef = value;
    }
    /** Returns the detail grid. */
    public TableView<DataRow> grid() {
        return grid;
    }
    /** Sets the detail grid. */
    public void setGrid(TableView<DataRow> value) {
        grid = value;
    }
}
