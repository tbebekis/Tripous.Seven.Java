/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.desktop.fx;

import java.util.ArrayList;
import java.util.List;
import tripous.data.MemTable;
import tripous.data.TableDef;

/** Describes a table and the fields displayed on its item page. */
public class UiTableInfo {
    private TableDef tableDef;
    private MemTable tbl;
    private final List<UiFieldInfo> fieldList = new ArrayList<>();
    private final List<UiTableInfo> oneToOneList = new ArrayList<>();
    private final List<UiDetailTableInfo> detailList = new ArrayList<>();

    //  ● Construction
    /** Creates an empty entry for UiItemInfo to populate. */
    public UiTableInfo() {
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
    /** Returns the generated field editors. */
    public List<UiFieldInfo> fieldList() {
        return fieldList;
    }
    /** Returns the visible one-to-one tables in traversal order. */
    public List<UiTableInfo> oneToOneList() {
        return oneToOneList;
    }
    /** Returns the visible detail grids in traversal order. */
    public List<UiDetailTableInfo> detailList() {
        return detailList;
    }
}
