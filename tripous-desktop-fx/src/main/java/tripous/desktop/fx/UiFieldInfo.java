/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.desktop.fx;

import javafx.scene.Node;
import tripous.data.FieldDef;
import tripous.data.MemTable;
import tripous.data.TableDef;

/** Associates a generated editor with its field and table. */
public class UiFieldInfo {
    private TableDef tableDef;
    private MemTable tbl;
    private FieldDef fieldDef;
    private String fieldName;
    private Node control;

    //  ● Construction
    /** Creates an empty entry for UiItemInfo to populate. */
    public UiFieldInfo() {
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
    /** Returns the field definition. */
    public FieldDef fieldDef() {
        return fieldDef;
    }
    /** Sets the field definition. */
    public void setFieldDef(FieldDef value) {
        fieldDef = value;
    }
    /** Returns the original field name. */
    public String fieldName() {
        return fieldName;
    }
    /** Sets the original field name. */
    public void setFieldName(String value) {
        fieldName = value;
    }
    /** Returns the editor node. */
    public Node control() {
        return control;
    }
    /** Sets the editor node. */
    public void setControl(Node value) {
        control = value;
    }
}
