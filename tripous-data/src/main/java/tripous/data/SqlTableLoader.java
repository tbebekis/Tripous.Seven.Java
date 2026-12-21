/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import java.time.DateTimeException;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

/** Loads a single JDBC result into a table without owning the result set or its transaction. */
final class SqlTableLoader {
    static final String inferredTypeKey = "Tripous.InferredType";

    //  ● Private methods
    /** Makes labels unique without taking a later explicit name such as Column1. */
    private static String[] labels(ResultSetMetaData metadata) throws SQLException {
        var labels = new String[metadata.getColumnCount()];
        Set<String> reserved = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        Set<String> used = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        for (int i = 0; i < labels.length; i++) {
            labels[i] = metadata.getColumnLabel(i + 1);
            if (labels[i] != null) {
                reserved.add(labels[i]);
            }
        }
        for (int i = 0; i < labels.length; i++) {
            String name = labels[i];
            boolean blank = name == null || name.isBlank();
            if (blank || !used.add(name)) {
                String prefix = blank ? "Column" : name;
                int suffix = 1;
                do {
                    name = prefix + suffix++;
                } while (reserved.contains(name) || !used.add(name));
                labels[i] = name;
            }
        }
        return labels;
    }
    /** Combines evidence from every non-null value. Null means there was no evidence. */
    private static Class<?> inferType(List<Object[]> rows, int index) {
        Class<?> type = null;
        for (var values : rows) {
            Object value = values[index];
            if (value == null) {
                continue;
            }
            if (type == null) {
                type = value.getClass();
            } else if (type != value.getClass()) {
                if (!Number.class.isAssignableFrom(type) || !(value instanceof Number)) {
                    return Object.class;
                }
                type = BigDecimal.class;
            }
        }
        return type;
    }
    /** Converts a complete column before applying any changes to the destination. */
    private static void convert(SqlProvider provider, List<Object[]> rows, int index, Class<?> type) {
        if (type == Object.class) {
            return;
        }
        var converted = new Object[rows.size()];
        for (int i = 0; i < rows.size(); i++) {
            converted[i] = provider.convertColumnValue(rows.get(i)[index], type);
        }
        for (int i = 0; i < rows.size(); i++) {
            rows.get(i)[index] = converted[i];
        }
    }
    /** Prefers a provider hint for new columns, falling back to observed types for mixed storage. */
    private static Class<?> resolveType(SqlProvider provider, List<Object[]> rows, int index, Class<?> hint) {
        if (hint != Object.class) {
            try {
                convert(provider, rows, index, hint);
                return hint;
            } catch (IllegalArgumentException | ArithmeticException | DateTimeException ex) {
                // A driver may report a type based on the first value alone.
            }
        }
        Class<?> inferred = inferType(rows, index);
        if (inferred != null) {
            convert(provider, rows, index, inferred);
        }
        return inferred;
    }
    /** Keeps the target column order, appending only new columns. */
    private static void apply(DataTable tbl, List<DataColumn<?>> additions, List<Object[]> rows,
                              Class<?>[] inferred) {
        MemTable mem = tbl instanceof MemTable table ? table : null;
        if (mem != null) {
            mem.beginDataLoad();
        } else {
            tbl.beginBatch();
        }
        try {
            // Existing columns retain their ordinals. Resolve formulas before replacing the old rows.
            boolean calculated = tbl.hasExpressions();
            if (calculated) {
                rows.forEach(tbl::calculateExpressions);
            }
            tbl.discardRows();
            additions.forEach(tbl::addColumn);
            for (int i = 0; i < inferred.length; i++) {
                if (inferred[i] != null) {
                    tbl.findColumn(i).extendedProperties().put(inferredTypeKey, inferred[i]);
                }
            }
            if (calculated) {
                rows.forEach(tbl::appendLoadedRow);
            } else {
                rows.forEach(tbl::loadRow);
            }
        } finally {
            if (mem != null) {
                mem.endDataLoad();
            } else {
                tbl.endBatch();
            }
        }
    }

    //  ● Construction
    /** Prevents instantiation. */
    private SqlTableLoader() {
    }

    //  ● Loading
    /** Stages values and validates the declared types before replacing the table's baseline. */
    static int load(SqlProvider provider, DataTable tbl, ResultSet resultSet) throws SQLException {
        var metadata = resultSet.getMetaData();
        String[] names = labels(metadata);
        int[] targets = new int[names.length];
        Class<?>[] hints = new Class<?>[names.length];
        int width = tbl.columnCount();
        for (int i = 0; i < names.length; i++) {
            int index = tbl.indexOfColumn(names[i]);
            targets[i] = index < 0 ? width++ : index;
            if (index < 0) {
                hints[i] = provider.resultColumnType(metadata, i + 1);
            }
        }
        var rows = new ArrayList<Object[]>();
        while (resultSet.next()) {
            var values = new Object[width];
            for (int i = 0; i < names.length; i++) {
                values[targets[i]] = provider.readColumnValue(resultSet, i + 1);
            }
            rows.add(values);
        }
        var additions = new ArrayList<DataColumn<?>>();
        var inferred = new Class<?>[width];
        for (int i = 0; i < names.length; i++) {
            int index = targets[i];
            var col = tbl.findColumn(index);
            if (col == null) {
                Class<?> type = resolveType(provider, rows, index, hints[i]);
                if (type == null || type == Object.class) {
                    type = Object.class;
                    inferred[index] = Object.class;
                }
                additions.add(new DataColumn<>(names[i], type));
            } else if (col.isComputed()) {
                // A local expression supplies the value regardless of the incoming SQL type.
                continue;
            } else if (col.type() == Object.class && col.extendedProperties().containsKey(inferredTypeKey)) {
                // Preserve the last known type on an empty or all-null reload.
                inferred[index] = resolveType(provider, rows, index, Object.class);
            } else {
                try {
                    convert(provider, rows, index, col.type());
                } catch (IllegalArgumentException | ArithmeticException | DateTimeException ex) {
                    throw new IllegalArgumentException("Invalid value for column " + col.name()
                            + " of type " + col.type().getSimpleName(), ex);
                }
            }
        }
        apply(tbl, additions, rows, inferred);
        return rows.size();
    }
}
