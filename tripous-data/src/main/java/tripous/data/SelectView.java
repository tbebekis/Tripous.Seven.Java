/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

import java.lang.reflect.Array;
import java.math.BigDecimal;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import java.util.function.ToIntFunction;

/** Executes an independent registered SELECT using only the filters declared by the application. */
public class SelectView {
    private SelectViewDef definition;

    //  ● Filter conversion
    /** Resolves a case-insensitive operator name or its numeric C# code. */
    private static <T extends Enum<T>> T filterOperator(String text, T fallback, T[] operators, ToIntFunction<T> code) {
        if (text == null || text.isBlank()) {
            return fallback;
        }
        String token = text.strip();
        for (var operator : operators) {
            if (operator.name().equalsIgnoreCase(token) || Integer.toString(code.applyAsInt(operator)).equals(token)) {
                return operator;
            }
        }
        throw new IllegalArgumentException("Invalid filter operator: " + text);
    }
    /** Reads exact decimal operands independently of the application locale. */
    private static BigDecimal filterNumber(Object value) {
        return value instanceof BigDecimal decimal ? decimal : new BigDecimal(value.toString().strip());
    }
    /** Accepts a calendar date or an ISO local timestamp supplied by a client. */
    private static LocalDateTime filterDateTime(Object value) {
        if (value instanceof LocalDateTime stamp) {
            return stamp;
        }
        if (value instanceof LocalDate date) {
            return date.atStartOfDay();
        }
        String text = value.toString().strip().replace(' ', 'T');
        return text.contains("T") ? LocalDateTime.parse(text) : LocalDate.parse(text).atStartOfDay();
    }
    /** Treats blank strings as missing operands and converts values using the registered type. */
    private static Object convertFilterValue(Object value, DataFieldType dataType) {
        if (value == null || value instanceof String text && text.isBlank()) {
            return null;
        }
        return switch (dataType) {
            case String -> value instanceof Boolean flag ? (flag ? "True" : "False") : value.toString();
            case Integer -> filterNumber(value).intValueExact();
            case Int64 -> filterNumber(value).longValueExact();
            case Decimal, Decimal_ -> filterNumber(value);
            case Double -> {
                double number = filterNumber(value).doubleValue();
                if (!Double.isFinite(number)) {
                    throw new IllegalArgumentException("Filter value exceeds the Double range.");
                }
                yield number;
            }
            case Boolean -> convertBoolean(value);
            case Date -> filterDateTime(value).toLocalDate();
            case DateTime -> filterDateTime(value);
            default -> throw new IllegalArgumentException("Unsupported filter data type: " + dataType);
        };
    }
    /** Normalizes Boolean names and integer flags to the Tripous storage values. */
    private static int convertBoolean(Object value) {
        String text = value.toString().strip();
        if ("true".equalsIgnoreCase(text)) {
            return 1;
        }
        if ("false".equalsIgnoreCase(text)) {
            return 0;
        }
        return filterNumber(value).intValueExact() == 0 ? 0 : 1;
    }
    /** Converts each member of an IN list, including primitive array elements. */
    private static Object[] convertItems(Object value, SqlFilterDef source) {
        var items = new ArrayList<>();
        if (value instanceof Iterable<?> values) {
            for (var item : values) {
                items.add(convertFilterValue(item, source.filterDataType()));
            }
        } else if (value != null && value.getClass().isArray()) {
            for (int i = 0; i < Array.getLength(value); i++) {
                items.add(convertFilterValue(Array.get(value, i), source.filterDataType()));
            }
        } else {
            throw new IllegalArgumentException("Filter '" + source.name() + "' requires a list of values.");
        }
        return items.toArray();
    }

    //  ● Filter binding
    /** Accepts the declared comparison in addition to the alternatives for its type. */
    private static boolean allowsCondition(SqlFilterDef source, ConditionOp condition) {
        if (condition == source.conditionOp()) {
            return true;
        }
        return switch (source.filterDataType()) {
            case Boolean -> condition == ConditionOp.Equal;
            case String -> condition == ConditionOp.Equal || condition == ConditionOp.Contains
                    || condition == ConditionOp.StartsWith || condition == ConditionOp.EndsWith;
            default -> condition == ConditionOp.Equal || condition == ConditionOp.GreaterOrEqual
                    || condition == ConditionOp.LessOrEqual || condition == ConditionOp.Between;
        };
    }
    /** Resolves client input by name and binds active filters in declaration order. */
    private static SqlFilterDefs bindFilters(SelectDef select, JsonSelectFilters values) {
        var filters = new SqlFilterDefs();
        if (!select.useFilters() || values.isEmpty()) {
            return filters;
        }
        var active = new TreeMap<String, JsonSelectFilter>(String.CASE_INSENSITIVE_ORDER);
        for (var filter : values) {
            Objects.requireNonNull(filter, "filter");
            var source = select.filterDefs().get(filter.name());
            if (active.put(source.name(), filter) != null) {
                throw new IllegalArgumentException("Duplicate filter: " + source.name());
            }
        }
        for (var source : select.filterDefs()) {
            var input = active.get(source.name());
            if (input == null) {
                continue;
            }
            if (input.selectName() != null && !input.selectName().isEmpty()
                    && !input.selectName().equalsIgnoreCase(select.name())) {
                throw new IllegalArgumentException("Filter SELECT does not match '" + select.name() + "'.");
            }
            var condition = filterOperator(input.conditionOp(), source.conditionOp(), ConditionOp.values(), ConditionOp::value);
            if (!allowsCondition(source, condition)) {
                throw new IllegalArgumentException("Unsupported condition for filter '" + source.name() + "'.");
            }
            var connector = filterOperator(input.boolOp(), source.boolOp(), BoolOp.values(), BoolOp::value);
            if (input.boolOp() != null && !input.boolOp().isBlank() && connector != BoolOp.And && connector != BoolOp.Or) {
                throw new IllegalArgumentException("Unsupported connector for filter '" + source.name() + "'.");
            }
            Object value = null;
            Object value2 = null;
            if (condition == ConditionOp.In) {
                value = convertItems(input.value(), source);
            } else if (condition != ConditionOp.Null) {
                value = convertFilterValue(input.value(), source.filterDataType());
                if (condition == ConditionOp.Between) {
                    value2 = convertFilterValue(input.value2(), source.filterDataType());
                }
                if (value == null && value2 == null) {
                    continue;
                }
            }
            filters.add(source.name(), source.fieldName(), source.filterDataType(), connector, condition)
                    .setValue(value).setValue2(value2);
        }
        return filters;
    }

    //  ● Construction
    /** Creates a view that must be attached by a SelectViewDef before execution. */
    public SelectView() {
    }

    //  ● Result preparation
    /** Allows a specialized view to transform or replace the source table. */
    protected DataTable prepareResult(DataTable tblSource) {
        return tblSource;
    }

    //  ● Execution
    /** Executes the original SELECT without filter values. */
    public DataTable execute() throws SQLException {
        return execute(null);
    }
    /** Uses the declared operators for the supplied text values. */
    public DataTable execute(Map<String, String> values) throws SQLException {
        var filters = new JsonSelectFilters();
        if (values != null) {
            values.forEach((name, value) -> {
                var filter = new JsonSelectFilter();
                filter.setName(name);
                filter.setValue(value);
                filters.add(filter);
            });
        }
        return executeFiltered(filters);
    }
    /** Returns a named table owned by the caller. Only limits in the registered SQL apply. */
    public DataTable executeFiltered(JsonSelectFilters values) throws SQLException {
        Objects.requireNonNull(values, "values");
        if (definition == null) {
            throw new IllegalStateException("Create the view through its SelectViewDef before executing it.");
        }
        var select = definition.select();
        String connection = definition.connectionName();
        var store = SqlStores.createSqlStore(connection == null || connection.isBlank()
                ? DbConfig.defaultConnectionName() : connection);
        var filters = bindFilters(select, values);
        var params = new SqlParams();
        String sql = SqlWhereFilterFormatter.applyFilters(select.sqlText(), filters, params, store.serverType());
        var tblSource = store.select(sql, params);
        boolean keepSource = false;
        try {
            var tblResult = prepareResult(tblSource);
            if (tblResult == null) {
                throw new IllegalStateException("Select view '" + definition.name() + "' returned no table.");
            }
            tblResult.setName(definition.name());
            keepSource = tblSource == tblResult;
            return tblResult;
        } finally {
            if (!keepSource) {
                tblSource.close();
            }
        }
    }

    //  ● Definition
    /** Returns the definition used to create this view. */
    public SelectViewDef definition() {
        return definition;
    }
    /** Attaches the validated definition after construction. */
    void setDefinition(SelectViewDef value) {
        definition = value;
    }
}
