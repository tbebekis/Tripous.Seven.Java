/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

import tripous.BaseDef;
import tripous.JsonIgnore;
import tripous.JsonProperty;

import java.math.BigInteger;
import java.sql.SQLException;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;

/** Describes a named SELECT, its output presentation and the filters offered to callers. */
public class SelectDef extends BaseDef {
    private static final List<String> filterNames = List.of("Code", "Name", "Description", "LastName", "FirstName",
            "Product", "Customer", "Country", "City", "Date", "Amount", "Price");

    private ModuleDef owner;
    private String sqlText;
    private boolean useFilters = true;
    private SqlFilterDefs filterDefs = new SqlFilterDefs();
    private final Map<String, String> displayLabels = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
    private final Map<String, EnumSet<DataColumnType>> columnTypes = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);

    //  ● Private methods
    /** Applies the Avalon naming convention and excludes unsupported types and long strings. */
    private static boolean suggestFilter(SqlResultColumn col) {
        if (filterNames.stream().noneMatch(col.name()::equalsIgnoreCase)) {
            return false;
        }
        var type = DataFieldType.getDataFieldType(col.dataType());
        return type != DataFieldType.None && !type.isBlob() && !(type == DataFieldType.String && col.columnSize() > 256);
    }
    /** Includes the BigInteger mapping used for unsigned MySQL BIGINT columns. */
    private static boolean isIntegerColumn(Class<?> type) {
        return DataFieldType.getDataFieldType(type).isInteger() || type == BigInteger.class;
    }

    //  ● Construction
    /** Creates a SELECT with filters enabled and no SQL statement. */
    public SelectDef() {
    }

    //  ● Module references
    /** Returns the owning module or null for an independent SELECT. */
    @JsonIgnore
    public ModuleDef owner() {
        return owner;
    }
    /** Links a list or stock SELECT to its module. */
    void setOwner(ModuleDef value) {
        owner = value;
    }

    //  ● Descriptors
    /** Validates declarations in memory. A consumer may supply the SQL later. */
    @Override
    public void checkDescriptor() {
        super.checkDescriptor();
        filterDefs.checkDescriptors();
    }
    /** Copies presentation settings and filters without their runtime search values. */
    @Override
    public SelectDef clone() {
        return (SelectDef) super.clone();
    }

    //  ● Filter registration
    /** Adds a string equality filter on the named column using And. */
    public SqlFilterDef addFilter(String name) {
        return filterDefs.add(name);
    }
    /** Adds a string equality filter using And. */
    public SqlFilterDef addFilter(String name, String fieldName) {
        return filterDefs.add(name, fieldName);
    }
    /** Adds a typed equality filter using And. */
    public SqlFilterDef addFilter(String name, String fieldName, DataFieldType filterDataType) {
        return filterDefs.add(name, fieldName, filterDataType);
    }
    /** Adds a typed equality filter with the specified connecting operator. */
    public SqlFilterDef addFilter(String name, String fieldName, DataFieldType filterDataType, BoolOp boolOp) {
        return filterDefs.add(name, fieldName, filterDataType, boolOp);
    }
    /** Adds a filter using its name as the title key. */
    public SqlFilterDef addFilter(String name, String fieldName, DataFieldType filterDataType, BoolOp boolOp,
                                  ConditionOp conditionOp) {
        return filterDefs.add(name, fieldName, filterDataType, boolOp, conditionOp);
    }
    /** Creates, registers and returns a filter with an optional title key. */
    public SqlFilterDef addFilter(String name, String fieldName, DataFieldType filterDataType, BoolOp boolOp,
                                  ConditionOp conditionOp, String titleKey) {
        return filterDefs.add(name, fieldName, filterDataType, boolOp, conditionOp, titleKey);
    }
    /** Uses the field's logical Boolean flag, name and title key. */
    public SqlFilterDef addFilter(FieldDef field) {
        Objects.requireNonNull(field, "field");
        var type = field.isBoolean() ? DataFieldType.Boolean : field.dataType();
        return addFilter(field.name(), field.name(), type, BoolOp.And, ConditionOp.Equal, field.titleKey());
    }

    //  ● Filter suggestions
    /** Suggests filters for a parameterless SELECT without changing the registered filters. */
    public SqlFilterDefs defineFilters(SqlStore store) throws SQLException {
        return defineFilters(store, null);
    }
    /** Suggests filters from output metadata, putting Name first and sorting the rest by output name. */
    public SqlFilterDefs defineFilters(SqlStore store, SqlParams params) throws SQLException {
        Objects.requireNonNull(store, "store");
        var columns = store.getSelectSqlSchema(sqlText, params == null ? new SqlParams() : params);
        var order = Comparator.comparing((SqlResultColumn col) -> !col.name().equalsIgnoreCase("Name"))
                .thenComparing(SqlResultColumn::name, String.CASE_INSENSITIVE_ORDER);
        var result = new SqlFilterDefs();
        columns.stream().filter(SelectDef::suggestFilter).sorted(order).forEachOrdered(col ->
                result.add(col.name(), col.name(), DataFieldType.getDataFieldType(col.dataType()),
                        BoolOp.And, ConditionOp.Equal, col.name()));
        return result;
    }

    //  ● Boolean filter validation
    /** Checks the registered Boolean filters against the SELECT output. */
    public void validateBooleanFilterTypes(SqlStore store) throws SQLException {
        validateBooleanFilterTypes(store, null, null);
    }
    /** Checks the supplied filters, defaulting to the registered filters. */
    public void validateBooleanFilterTypes(SqlStore store, SqlFilterDefs filters) throws SQLException {
        validateBooleanFilterTypes(store, filters, null);
    }
    /** Requires integer output columns for Boolean filters. Skips metadata access when there are none. */
    public void validateBooleanFilterTypes(SqlStore store, SqlFilterDefs filters, SqlParams params) throws SQLException {
        Objects.requireNonNull(store, "store");
        var booleanFilters = (filters == null ? filterDefs : filters).stream()
                .filter(filter -> filter.filterDataType() == DataFieldType.Boolean).toList();
        if (booleanFilters.isEmpty()) {
            return;
        }
        var columns = store.getSelectSqlSchema(sqlText, params == null ? new SqlParams() : params);
        for (var filter : booleanFilters) {
            String field = filter.fieldName();
            String output = field.substring(field.lastIndexOf('.') + 1);
            var col = columns.stream().filter(item -> output.equalsIgnoreCase(item.name())).findFirst()
                    .orElseThrow(() -> new IllegalStateException("Boolean filter '" + filter.name()
                            + "' refers to column '" + output + "', which is absent from SELECT '" + name() + "'."));
            if (!isIntegerColumn(col.dataType())) {
                throw new IllegalStateException("Boolean filter '" + filter.name() + "' requires an integer column. "
                        + "Column '" + output + "' in SELECT '" + name() + "' returns '"
                        + col.dataType().getSimpleName() + "'.");
            }
        }
    }

    //  ● Properties
    /** Returns the SQL statement, if supplied. */
    public String sqlText() {
        return sqlText;
    }
    /** Sets the SQL statement without parsing or executing it. */
    public SelectDef setSqlText(String value) {
        if (!Objects.equals(sqlText, value)) {
            sqlText = value;
            notifyPropertyChanged("sqlText");
        }
        return this;
    }
    /** Returns whether the client offers filters for this SELECT. */
    public boolean useFilters() {
        return useFilters;
    }
    /** Controls filter availability without discarding declarations. */
    public SelectDef setUseFilters(boolean value) {
        useFilters = value;
        return this;
    }
    /** Returns the live collection of registered filters. */
    public SqlFilterDefs filterDefs() {
        return filterDefs;
    }
    /** Replaces the filter collection, restoring an empty list for null. */
    public SelectDef setFilterDefs(SqlFilterDefs value) {
        if (filterDefs != value) {
            filterDefs = value == null ? new SqlFilterDefs() : value;
            notifyPropertyChanged("filterDefs");
        }
        return this;
    }

    //  ● Column presentation
    /** Returns the live caption keys indexed by case-insensitive output name. */
    public Map<String, String> displayLabels() {
        return displayLabels;
    }
    /** Replaces the caption keys while retaining case-insensitive lookup. */
    public SelectDef setDisplayLabels(Map<String, String> value) {
        if (displayLabels != value) {
            displayLabels.clear();
            if (value != null) {
                displayLabels.putAll(value);
            }
        }
        return this;
    }
    /** Returns the live presentation flags indexed by case-insensitive output name. */
    @JsonIgnore
    public Map<String, EnumSet<DataColumnType>> columnTypes() {
        return columnTypes;
    }
    /** Copies presentation flags into this definition. */
    @JsonIgnore
    public SelectDef setColumnTypes(Map<String, EnumSet<DataColumnType>> value) {
        if (columnTypes != value) {
            columnTypes.clear();
            if (value != null) {
                value.forEach((name, types) -> columnTypes.put(name, types.clone()));
            }
        }
        return this;
    }
    /** Replaces all presentation flags for one output column with a single type. */
    public SelectDef setColumnType(String name, DataColumnType type) {
        columnTypes.put(name, EnumSet.of(type));
        return this;
    }

    //  ● JSON
    /** Writes each column's flags as a single C# enum string. */
    @JsonProperty("ColumnTypes")
    public Map<String, String> jsonColumnTypes() {
        var result = new TreeMap<String, String>(String.CASE_INSENSITIVE_ORDER);
        columnTypes.forEach((name, types) -> result.put(name, DataColumnType.format(types)));
        return result;
    }
    /** Parses all flag names before replacing the current column settings. */
    public void setJsonColumnTypes(Map<String, String> value) {
        var parsed = new TreeMap<String, EnumSet<DataColumnType>>(String.CASE_INSENSITIVE_ORDER);
        if (value != null) {
            value.forEach((name, text) -> parsed.put(name, DataColumnType.parse(text)));
        }
        columnTypes.clear();
        columnTypes.putAll(parsed);
    }
}
