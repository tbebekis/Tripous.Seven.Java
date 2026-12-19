/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/** Holds the SQL statements and display labels associated with a table. */
public final class TableSqls {
    private String selectSql = "";
    private String deleteSql = "";
    private String selectByMasterIdSql = "";
    private String selectRowSql = "";
    private String insertRowSql = "";
    private String updateRowSql = "";
    private String deleteRowSql = "";
    private Map<String, String> displayLabels = new LinkedHashMap<>();

    //  ● Construction
    /** Creates empty SQL metadata. */
    public TableSqls() {
    }

    //  ● Copying
    /** Copies the statements and creates an independent display-label map. */
    public void assignFrom(TableSqls source) {
        Objects.requireNonNull(source, "source");
        if (source == this) {
            return;
        }
        selectSql = source.selectSql;
        deleteSql = source.deleteSql;
        selectByMasterIdSql = source.selectByMasterIdSql;
        selectRowSql = source.selectRowSql;
        insertRowSql = source.insertRowSql;
        updateRowSql = source.updateRowSql;
        deleteRowSql = source.deleteRowSql;
        displayLabels = source.displayLabels == null
                ? new LinkedHashMap<>() : new LinkedHashMap<>(source.displayLabels);
    }

    //  ● SQL statements
    /** Returns the statement that selects table rows. */
    public String selectSql() {
        return selectSql;
    }
    /** Sets the statement that selects table rows. */
    public void setSelectSql(String sql) {
        selectSql = sql;
    }
    /** Returns the statement that deletes table rows. */
    public String deleteSql() {
        return deleteSql;
    }
    /** Sets the statement that deletes table rows. */
    public void setDeleteSql(String sql) {
        deleteSql = sql;
    }
    /** Returns the statement that selects detail rows for a master. */
    public String selectByMasterIdSql() {
        return selectByMasterIdSql;
    }
    /** Sets the statement that selects detail rows for a master. */
    public void setSelectByMasterIdSql(String sql) {
        selectByMasterIdSql = sql;
    }
    /** Returns the statement that selects a single row. */
    public String selectRowSql() {
        return selectRowSql;
    }
    /** Sets the statement that selects a single row. */
    public void setSelectRowSql(String sql) {
        selectRowSql = sql;
    }
    /** Returns the statement that inserts a single row. */
    public String insertRowSql() {
        return insertRowSql;
    }
    /** Sets the statement that inserts a single row. */
    public void setInsertRowSql(String sql) {
        insertRowSql = sql;
    }
    /** Returns the statement that updates a single row. */
    public String updateRowSql() {
        return updateRowSql;
    }
    /** Sets the statement that updates a single row. */
    public void setUpdateRowSql(String sql) {
        updateRowSql = sql;
    }
    /** Returns the statement that deletes a single row. */
    public String deleteRowSql() {
        return deleteRowSql;
    }
    /** Sets the statement that deletes a single row. */
    public void setDeleteRowSql(String sql) {
        deleteRowSql = sql;
    }

    //  ● Display labels
    /** Returns the display-label keys for the table's fields. */
    public Map<String, String> displayLabels() {
        return displayLabels;
    }
    /** Replaces the display-label map. */
    public void setDisplayLabels(Map<String, String> labels) {
        displayLabels = labels;
    }
    /** Reports whether any display labels are configured. */
    public boolean hasDisplayLabels() {
        return displayLabels != null && !displayLabels.isEmpty();
    }
}
