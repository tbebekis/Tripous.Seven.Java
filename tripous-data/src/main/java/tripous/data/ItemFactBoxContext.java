/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

import tripous.JsonIgnore;
import tripous.JsonProperty;

/** Describes the selected item or a standalone definition for a FactBox request. */
public final class ItemFactBoxContext {
    private final ItemFactBoxDef factBoxDef;
    private final DataModule module;
    private final ModuleDef moduleDef;
    private final DataRow row;

    //  ● Construction
    /** Captures the module and its selected row for this request. */
    public ItemFactBoxContext(ItemFactBoxDef factBoxDef, DataModule module, DataRow row) {
        this(factBoxDef, module, null, row);
    }
    /** Supplies a fallback definition for requests without an initialized module. */
    public ItemFactBoxContext(ItemFactBoxDef factBoxDef, DataModule module, ModuleDef moduleDef, DataRow row) {
        this.factBoxDef = factBoxDef;
        this.module = module;
        this.moduleDef = moduleDef;
        this.row = row;
    }

    //  ● Properties
    /** Returns the requested FactBox declaration. */
    @JsonProperty
    public ItemFactBoxDef factBoxDef() {
        return factBoxDef;
    }
    /** Returns the local editing session, if available. */
    @JsonIgnore
    public DataModule module() {
        return module;
    }
    /** Prefers the effective module definition over the supplied fallback. */
    @JsonIgnore
    public ModuleDef moduleDef() {
        var effective = module == null ? null : module.moduleDef();
        return effective == null ? moduleDef : effective;
    }
    /** Returns the main table definition, if available. */
    @JsonIgnore
    public TableDef tableDef() {
        var definition = moduleDef();
        return definition == null ? null : definition.table();
    }
    /** Returns the row selected when the request started. */
    @JsonIgnore
    public DataRow row() {
        return row;
    }
    /** Returns the row state name, or null without a row. */
    @JsonProperty
    public String rowState() {
        return row == null ? null : row.state().name();
    }
    /** Preserves the key type and reads the original value for a deleted row. */
    @JsonProperty
    public Object keyValue() {
        var table = tableDef();
        String key = table == null ? null : table.keyField();
        if (row == null || key == null || key.isBlank()) {
            return null;
        }
        return row.state() == DataRowState.Deleted ? row.getOriginal(row.findColumn(key)) : row.get(key);
    }
}
