/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

import tripous.JsonProperty;
import tripous.Texts;

import java.math.BigDecimal;
import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

/** Transfers table relationships, projected columns, active rows and deleted rows. */
public class JsonDataTable {
    private String name;
    private String keyField = "Id";
    private String masterField = "Id";
    private String detailField = "";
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
            packet.setTitle(Texts.L(label));
        }
        if (hints != null) {
            packet.setColumnType(DataColumnType.toMask(hints));
        }
        return packet;
    }

    //  ● Packet values
    /** Holds one validated row until both packet lists have been converted. */
    private record PreparedRow(DataRowState state, Object[] values) {
    }

    /** Converts numeric operands without truncating fractions or wrapping integers. */
    private static Object convertNumber(Object value, Class<?> type) {
        var number = value instanceof BigDecimal decimal ? decimal : new BigDecimal(value.toString().strip());
        if (type == Long.class) {
            return number.longValueExact();
        }
        if (type == Integer.class) {
            return number.intValueExact();
        }
        if (type == Short.class) {
            return number.shortValueExact();
        }
        if (type == Byte.class) {
            return number.byteValueExact();
        }
        if (type == BigDecimal.class) {
            return number;
        }
        if (type == Double.class && Double.isFinite(number.doubleValue())) {
            return number.doubleValue();
        }
        if (type == Float.class && Float.isFinite(number.floatValue())) {
            return number.floatValue();
        }
        throw new IllegalArgumentException("Invalid numeric conversion to " + type.getSimpleName());
    }
    /** Converts a packet value using the actual destination column type. */
    private static Object convertValue(Object value, Class<?> type) {
        if (value == null || type.isInstance(value)) {
            return value;
        }
        if (type == String.class) {
            if (value instanceof Boolean flag) {
                return flag ? "True" : "False";
            }
            return value.toString();
        }
        if (value instanceof Boolean flag) {
            if (type == Integer.class) {
                return flag ? 1 : 0;
            }
            if (type == Long.class) {
                return flag ? 1L : 0L;
            }
        }
        if (type == Boolean.class && value instanceof Number number) {
            return new BigDecimal(number.toString()).longValueExact() != 0;
        }
        if (value instanceof String text) {
            if (type == byte[].class) {
                return Base64.getDecoder().decode(text);
            }
            if (type == Boolean.class) {
                String flag = text.strip();
                if ("true".equalsIgnoreCase(flag) || "false".equalsIgnoreCase(flag)) {
                    return Boolean.valueOf(flag);
                }
                throw new IllegalArgumentException("Expected a Boolean value.");
            }
            if (type == LocalDate.class || type == LocalDateTime.class) {
                if (text.indexOf('T') >= 0) {
                    var dateTime = LocalDateTime.parse(text);
                    return type == LocalDate.class ? dateTime.toLocalDate() : dateTime;
                }
                var date = LocalDate.parse(text);
                return type == LocalDate.class ? date : date.atStartOfDay();
            }
        }
        if (value instanceof LocalDate date && type == LocalDateTime.class) {
            return date.atStartOfDay();
        }
        if (value instanceof LocalDateTime dateTime && type == LocalDate.class) {
            return dateTime.toLocalDate();
        }
        if (value instanceof Number || value instanceof String) {
            return convertNumber(value, type);
        }
        throw new IllegalArgumentException("Cannot convert " + value.getClass().getName() + " to " + type.getName());
    }
    /** Checks row state and width and ignores incoming values for calculated columns. */
    private static PreparedRow prepareRow(DataTable tbl, JsonDataRow packet, boolean deletion) {
        if (packet == null || packet.data() == null || packet.data().length != tbl.columnCount()) {
            throw new IllegalArgumentException("Table '" + tbl.name() + "' requires exactly "
                    + tbl.columnCount() + " values per row.");
        }
        DataRowState state;
        if (deletion && packet.state() == DataRowState.Deleted.value()) {
            state = DataRowState.Deleted;
        } else if (!deletion && packet.state() == DataRowState.Added.value()) {
            state = DataRowState.Added;
        } else if (!deletion && packet.state() == DataRowState.Modified.value()) {
            state = DataRowState.Modified;
        } else if (!deletion && packet.state() == DataRowState.Unchanged.value()) {
            state = DataRowState.Unchanged;
        } else {
            throw new IllegalArgumentException("Invalid state " + packet.state() + " in "
                    + (deletion ? "Deleted" : "Rows") + " for table '" + tbl.name() + "'.");
        }
        var values = new Object[tbl.columnCount()];
        for (int i = 0; i < values.length; i++) {
            var col = tbl.findColumn(i);
            if (!col.isComputed()) {
                try {
                    values[i] = convertValue(packet.data()[i], col.type());
                } catch (IllegalArgumentException | ArithmeticException | DateTimeException ex) {
                    throw new IllegalArgumentException("Cannot convert column '" + col.name()
                            + "' in table '" + tbl.name() + "' to " + col.type().getSimpleName(), ex);
                }
            }
        }
        return new PreparedRow(state, values);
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
            var pair = tbl.explicitRelation();
            masterField = pair == null ? tbl.masterField() : pair.parent().getFirst().name();
            detailField = pair == null ? tbl.detailField() : pair.child().getFirst().name();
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

    //  ● Row restoration
    /**
     * Appends the packet in destination column order. State, width and type errors are
     * reported before insertion. Later constraint failures can leave earlier rows in place.
     * Modified rows use the supplied values as their baseline.
     */
    public void rowsTo(DataTable tbl) {
        if (tbl instanceof MemTable tblTarget && !tblTarget.isLoadingData()) {
            tblTarget.beginDataLoad();
            try {
                rowsTo(tbl, null);
            } finally {
                tblTarget.endDataLoad();
            }
        } else {
            rowsTo(tbl, null);
        }
    }
    /** Optionally leaves deleted rows unchanged for later deletion after the tree is complete. */
    void rowsTo(DataTable tbl, List<DataRow> deferredDeletes) {
        Objects.requireNonNull(tbl, "tbl");
        var prepared = new ArrayList<PreparedRow>();
        if (rows != null) {
            for (var packet : rows) {
                prepared.add(prepareRow(tbl, packet, false));
            }
        }
        if (deleted != null) {
            for (var packet : deleted) {
                prepared.add(prepareRow(tbl, packet, true));
            }
        }
        for (var item : prepared) {
            var row = tbl.addRow(item.values());
            if (item.state() == DataRowState.Added) {
                continue;
            }
            row.acceptChanges();
            if (item.state() == DataRowState.Modified) {
                row.setModified();
            } else if (item.state() == DataRowState.Deleted) {
                if (deferredDeletes == null) {
                    row.remove();
                } else {
                    deferredDeletes.add(row);
                }
            }
        }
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
