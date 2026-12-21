/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

import java.util.ArrayList;
import java.util.Objects;

/** Generates simple save statements from a memory table and database metadata. */
public final class SqlStatementBuilder {
    //  ● Private methods
    /** Accepts exactly the name characters recognized by the named parameter scanner. */
    private static void checkParameterName(String name) {
        if (name.isEmpty() || !(name.charAt(0) == '_' || Character.isLetter(name.charAt(0)))
                || !name.chars().allMatch(ch -> ch == '_' || Character.isLetterOrDigit(ch))) {
            throw new IllegalStateException("Field '" + name + "' cannot be used as a SQL parameter name.");
        }
    }
    /** Tests whether a statement still needs to be supplied. */
    private static boolean missing(String sql) {
        return sql == null || sql.isBlank();
    }

    //  ● Construction
    /** Prevents instantiation. */
    private SqlStatementBuilder() {
    }

    //  ● SQL generation
    /**
     * Fills missing row insert, update and delete statements in metadata column order.
     * The table must have one key present in both schemas. After a schema change,
     * reload the metadata and clear the statements that need regeneration.
     */
    public static void buildSaveSql(MemTable tbl, DbMetaTable metadata) {
        Objects.requireNonNull(tbl, "tbl");
        Objects.requireNonNull(metadata, "metadata");
        String tableName = metadata.name();
        if (!tableName.equalsIgnoreCase(tbl.name())) {
            throw new IllegalArgumentException("The metadata must describe the memory table.");
        }
        if (tbl.keyFields().size() != 1) {
            throw new IllegalStateException("SQL generation requires a single key field.");
        }
        DataTableDef.validateIdentifier(tableName);
        String key = metadata.columns().stream().map(DbMetaColumn::name)
                .filter(tbl.keyField()::equalsIgnoreCase).findFirst().orElse(null);
        if (key == null || !tbl.containsColumn(key)) {
            throw new IllegalStateException("Key field '" + tbl.keyField() + "' must exist in both schemas.");
        }
        checkParameterName(key);

        var fields = new ArrayList<String>();
        var parameters = new ArrayList<String>();
        var assignments = new ArrayList<String>();
        for (var column : metadata.columns()) {
            String name = column.name();
            var col = tbl.findColumn(name);
            if (col == null || column.isComputed() || col.readOnly() || col.isComputed()) {
                continue;
            }
            checkParameterName(name);
            if (column.isIdentity()) {
                continue;
            }
            String parameter = SqlProvider.GlobalPrefix + name;
            fields.add(name);
            parameters.add(parameter);
            if (!name.equalsIgnoreCase(key)) {
                assignments.add(name + " = " + parameter);
            }
        }

        String where = " where " + key + " = " + SqlProvider.GlobalPrefix + key;
        String insert = fields.isEmpty() ? "" : "insert into " + tableName + " (" + String.join(", ", fields)
                + ") values (" + String.join(", ", parameters) + ")";
        String update = assignments.isEmpty() ? "" : "update " + tableName + " set "
                + String.join(", ", assignments) + where;
        String delete = "delete from " + tableName + where;

        var sqls = tbl.sqls();
        if (missing(sqls.insertRowSql())) {
            sqls.setInsertRowSql(insert);
        }
        if (missing(sqls.updateRowSql())) {
            sqls.setUpdateRowSql(update);
        }
        if (missing(sqls.deleteRowSql())) {
            sqls.setDeleteRowSql(delete);
        }
    }
}
