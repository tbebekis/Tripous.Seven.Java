/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

import tripous.Sys;

import java.lang.reflect.Array;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.StringJoiner;
import java.util.TreeSet;

/** Formats application-defined SQL conditions and binds their runtime values. */
public final class SqlWhereFilterFormatter {
    /** Reserves parameter names and stages new bindings until every condition succeeds. */
    private static final class Bindings {
        private final Set<String> names = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        private final List<SqlParam> pending = new ArrayList<>();
        private int index;

        //  ● Construction
        /** Reserves names from both the supplied bindings and the original SQL. */
        private Bindings(SqlParams params, String sql, DbServerType type) {
            for (var param : params) {
                names.add(param.name());
            }
            if (sql != null && !sql.isEmpty()) {
                for (var ref : SqlParamScanner.scan(sql, SqlProvider.GlobalPrefix, type)) {
                    names.add(ref.name());
                }
            }
        }

        //  ● Parameters
        /** Returns a new placeholder for a single value. */
        private String bind(Object value) {
            String name;
            do {
                name = "Filter" + ++index;
            } while (!names.add(name));
            pending.add(new SqlParam(name, value));
            return SqlProvider.GlobalPrefix + name;
        }
        /** Expands an iterable or array, including primitive arrays, in input order. */
        private String bindItems(SqlFilterDef filter) {
            var items = new StringJoiner(", ");
            Object values = filter.value();
            if (values instanceof Iterable<?> iterable) {
                for (Object value : iterable) {
                    items.add(bind(value));
                }
            } else {
                int count = Array.getLength(values);
                for (int i = 0; i < count; i++) {
                    items.add(bind(Array.get(values, i)));
                }
            }
            if (items.length() == 0) {
                throw new IllegalStateException("Filter '" + filter.name() + "' requires a non-empty collection.");
            }
            return items.toString();
        }
        /** Appends the staged parameters in SQL order. */
        private void appendTo(SqlParams params) {
            for (var item : pending) {
                params.add(item.name(), item.value());
            }
        }
    }

    //  ● Private methods
    /** Preserves negation even when the first condition has no preceding connector. */
    private static String prefix(BoolOp op, boolean first) {
        return switch (op) {
            case And -> first ? "" : "and ";
            case Or -> first ? "" : "or ";
            case AndNot -> first ? "not " : "and not ";
            case OrNot -> first ? "not " : "or not ";
            case None -> throw new IllegalStateException("Missing filter connector.");
        };
    }
    /** Uses fixed predicates for Boolean equality and binds ordinary comparisons. */
    private static String condition(SqlFilterDef filter, Bindings bindings) {
        Object value = filter.value();
        if (filter.filterDataType() == DataFieldType.Boolean && filter.conditionOp() == ConditionOp.Equal) {
            String field = filter.fieldName();
            return Sys.toBoolean(value)
                    ? field + " is not null and " + field + " <> 0"
                    : field + " is null or " + field + " = 0";
        }
        return filter.fieldName() + switch (filter.conditionOp()) {
            case Equal -> " = " + bindings.bind(value);
            case NotEqual -> " <> " + bindings.bind(value);
            case Greater -> " > " + bindings.bind(value);
            case GreaterOrEqual -> " >= " + bindings.bind(value);
            case Less -> " < " + bindings.bind(value);
            case LessOrEqual -> " <= " + bindings.bind(value);
            case Like -> " like " + bindings.bind(value);
            case Contains -> " like " + bindings.bind("%" + value + "%");
            case StartsWith -> " like " + bindings.bind(value + "%");
            case EndsWith -> " like " + bindings.bind("%" + value);
            case Between -> " between " + bindings.bind(value) + " and " + bindings.bind(filter.value2());
            case In -> " in (" + bindings.bindItems(filter) + ")";
            case Null -> " is null";
            case None -> throw new IllegalStateException("Missing filter condition.");
        };
    }
    /** Scans existing placeholders using the selected provider's quoting and comment rules. */
    private static String formatParameterized(SqlFilterDefs filters, SqlParams params, String existingSql,
                                              DbServerType type) {
        Objects.requireNonNull(filters, "filters");
        Objects.requireNonNull(params, "params");
        var bindings = new Bindings(params, existingSql, type);
        var parts = new StringJoiner(" ");
        for (var filter : filters) {
            filter.checkDescriptorWithValues();
            parts.add(prefix(filter.boolOp(), parts.length() == 0) + "(" + condition(filter, bindings) + ")");
        }
        String result = parts.toString();
        bindings.appendTo(params);
        return result;
    }

    //  ● Construction
    /** Prevents instantiation. */
    private SqlWhereFilterFormatter() {
    }

    //  ● Filtering
    /** Filters projected columns before the final sort. Resolve the sort before publishing bindings. */
    static String applyFilters(String sql, SqlFilterDefs filters, SqlParams params, DbServerType type) {
        if (filters.isEmpty()) {
            return sql;
        }
        var result = SqlTextScanner.extractOrderBy(SqlTextScanner.prepareForAppend(sql, type), type);
        String where = formatParameterized(filters, params, sql, type);
        return "select * from (" + result.sql() + ") X where " + where + result.orderBy();
    }
    /**
     * Returns conditions without WHERE and appends their parameters only after successful formatting.
     * Field names are trusted SQL supplied by the application. Runtime values are bound separately.
     * The optional existing SQL reserves parameter names using the default SQLite scanning rules.
     */
    public static String formatParameterized(SqlFilterDefs filters, SqlParams params, String existingSql) {
        return formatParameterized(filters, params, existingSql, DbServerType.Sqlite);
    }
}
