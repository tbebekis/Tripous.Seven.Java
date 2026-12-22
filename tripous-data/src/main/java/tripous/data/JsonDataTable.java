/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

import tripous.JsonProperty;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** Transfers table relationships, projected columns, active rows and deleted rows. */
public class JsonDataTable {
    private String name;
    private String keyField = "Id";
    private String masterField = "Id";
    private String detailField = "Id";
    private String masterTableName = "";
    private boolean autoGenerateGuidKeys = true;
    private boolean isOneToOne;
    private boolean isUiVisible = true;
    private List<String> details = new ArrayList<>();
    private List<String> fieldGroups = new ArrayList<>();
    private List<JsonDataColumn> columns = new ArrayList<>();
    private List<JsonDataRow> rows = new ArrayList<>();
    private List<JsonDataRow> deleted = new ArrayList<>();
    private JsonLocatorList locators = new JsonLocatorList();

    //  ● Column metadata
    /** Applies SELECT presentation overrides after resolving storage and join metadata. */
    private static JsonDataColumn createColumn(DataColumn<?> col, TableDef definition, SelectDef select) {
        var field = definition == null ? null : definition.findColumnField(col.name());
        boolean joined = field != null && definition.findField(col.name()) != field;
        var hints = select == null ? null : select.columnTypes().get(col.name());
        var packet = new JsonDataColumn(col, field, !joined, hints);
        if (joined) {
            packet.setNullable(true);
        }
        if (select != null && select.displayLabels().containsKey(col.name())) {
            String label = select.displayLabels().get(col.name());
            packet.setTitleKey(label);
            // TODO: Resolve the label through Texts.L when localization is available.
            packet.setTitle(label);
        }
        if (hints != null) {
            packet.setColumnType(DataColumnType.toMask(hints));
        }
        return packet;
    }

    //  ● Construction
    /** Creates an empty packet for JSON input. */
    public JsonDataTable() {
    }
    /** Captures a table without registry metadata. */
    public JsonDataTable(DataTable tblSource) {
        this(tblSource, null);
    }
    /** Captures the table and its field declarations. */
    public JsonDataTable(DataTable tblSource, TableDef definition) {
        this(tblSource, definition, null);
    }
    /** Prefers live relationships and uses the optional query for presentation overrides. */
    public JsonDataTable(DataTable tblSource, TableDef definition, SelectDef select) {
        name = tblSource.name();
        if (definition != null) {
            isOneToOne = definition.isOneToOne();
            isUiVisible = definition.isUiVisible();
            locators = new JsonLocatorList(definition);
            fieldGroups.addAll(definition.fieldGroups());
        }
        if (tblSource instanceof MemTable tbl) {
            keyField = tbl.keyField();
            masterField = tbl.masterField();
            detailField = tbl.detailField();
            masterTableName = tbl.master() == null ? "" : tbl.master().name();
            autoGenerateGuidKeys = tbl.autoGenerateGuidKeys();
            for (var tblDetail : tbl.details().tables()) {
                details.add(tblDetail.name());
            }
        } else if (definition != null) {
            keyField = definition.keyField();
            masterField = definition.masterField();
            detailField = definition.detailField();
            masterTableName = definition.master() == null ? "" : definition.master().name();
            for (var detail : definition.details()) {
                details.add(detail.name());
            }
        }
        for (var col : tblSource.columns()) {
            columns.add(createColumn(col, definition, select));
        }
        for (var row : tblSource.rows()) {
            rows.add(new JsonDataRow(row));
        }
        // The C# packet visits deleted rows in table order, even after reverse-order deletions.
        tblSource.deletedRows().stream().sorted(Comparator.comparingLong(DataRow::insertionOrder))
                .map(JsonDataRow::new).forEach(deleted::add);
    }

    //  ● Properties
    /** Returns the name. */
    public String name() {
        return name;
    }
    /** Sets the name. */
    public void setName(String value) {
        name = value;
    }
    /** Returns the key field. */
    public String keyField() {
        return keyField;
    }
    /** Sets the key field. */
    public void setKeyField(String value) {
        keyField = value;
    }
    /** Returns the master field. */
    public String masterField() {
        return masterField;
    }
    /** Sets the master field. */
    public void setMasterField(String value) {
        masterField = value;
    }
    /** Returns the detail field. */
    public String detailField() {
        return detailField;
    }
    /** Sets the detail field. */
    public void setDetailField(String value) {
        detailField = value;
    }
    /** Returns the master table name. */
    public String masterTableName() {
        return masterTableName;
    }
    /** Sets the master table name. */
    public void setMasterTableName(String value) {
        masterTableName = value;
    }
    /** Returns whether new rows receive generated GUID keys. */
    public boolean autoGenerateGuidKeys() {
        return autoGenerateGuidKeys;
    }
    /** Sets whether new rows receive generated GUID keys. */
    public void setAutoGenerateGuidKeys(boolean value) {
        autoGenerateGuidKeys = value;
    }
    /** Returns whether the detail has at most one row per master. */
    @JsonProperty("IsOneToOne")
    public boolean isOneToOne() {
        return isOneToOne;
    }
    /** Sets whether the detail has at most one row per master. */
    @JsonProperty("IsOneToOne")
    public void setOneToOne(boolean value) {
        isOneToOne = value;
    }
    /** Returns whether the table appears in the UI. */
    @JsonProperty("IsUiVisible")
    public boolean isUiVisible() {
        return isUiVisible;
    }
    /** Sets whether the table appears in the UI. */
    @JsonProperty("IsUiVisible")
    public void setUiVisible(boolean value) {
        isUiVisible = value;
    }
    /** Returns the details. */
    public List<String> details() {
        return details;
    }
    /** Sets the details. */
    public void setDetails(List<String> value) {
        details = value;
    }
    /** Returns the field groups. */
    public List<String> fieldGroups() {
        return fieldGroups;
    }
    /** Sets the field groups. */
    public void setFieldGroups(List<String> value) {
        fieldGroups = value;
    }
    /** Returns the columns. */
    public List<JsonDataColumn> columns() {
        return columns;
    }
    /** Sets the columns. */
    public void setColumns(List<JsonDataColumn> value) {
        columns = value;
    }
    /** Returns the rows. */
    public List<JsonDataRow> rows() {
        return rows;
    }
    /** Sets the rows. */
    public void setRows(List<JsonDataRow> value) {
        rows = value;
    }
    /** Returns the deleted rows with their original values. */
    public List<JsonDataRow> deleted() {
        return deleted;
    }
    /** Sets the deleted rows with their original values. */
    public void setDeleted(List<JsonDataRow> value) {
        deleted = value;
    }
    /** Returns the locators. */
    public JsonLocatorList locators() {
        return locators;
    }
    /** Sets the locators. */
    public void setLocators(JsonLocatorList value) {
        locators = value;
    }
}
