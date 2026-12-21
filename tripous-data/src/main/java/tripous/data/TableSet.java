/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

import tripous.Sys;

import java.sql.SQLException;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Objects;

/**
 * Coordinates a list table and a separate item tree. The caller owns the store and tables.
 * Memory operations leave database contents unchanged.
 */
public class TableSet {
    private final SqlStore store;
    private final MemTable tblList;
    private final MemTable tblItem;
    private final EnumSet<TableSetFlags> flags;
    private final String rowVersionFieldName;
    private final List<ITransactionListener> commitListeners = new ArrayList<>();
    private final List<ITransactionListener> deleteListeners = new ArrayList<>();

    //  ● Private methods
    /** Suspends row events for one edit and leaves any outer suspension in place. */
    private void editItem(Runnable action) {
        var previous = tblItem.currentRow();
        tblItem.setEventsDisabled(true);
        try {
            action.run();
        } finally {
            tblItem.setEventsDisabled(false);
        }
        // The work view already publishes changed selections when the batch ends.
        if (!tblItem.isBatch() && tblItem.currentRow() == previous) {
            tblItem.updateCurrentRow();
        }
    }

    //  ● SQL preparation
    /** Tests whether a required statement is absent. */
    private static boolean missing(String sql) {
        return sql == null || sql.isBlank();
    }
    /** Generates missing SQL on demand and validates only the pending operations. */
    private void prepareListSaveSql(boolean deletes, boolean updates, boolean inserts) throws SQLException {
        var sqls = tblList.sqls();
        boolean needsSql = deletes && missing(sqls.deleteRowSql())
                || updates && missing(sqls.updateRowSql())
                || inserts && missing(sqls.insertRowSql());
        if (needsSql && flags.contains(TableSetFlags.GenerateSql)) {
            var schema = store.schema();
            schema.load();
            var matches = schema.tables().stream()
                    .filter(table -> tblList.name().equalsIgnoreCase(table.name())).toList();
            if (matches.size() != 1) {
                throw new IllegalStateException("Expected one database table named '" + tblList.name()
                        + "', found " + matches.size() + ".");
            }
            SqlStatementBuilder.buildSaveSql(tblList, matches.getFirst());
        }
        if (deletes && missing(sqls.deleteRowSql())) {
            throw new IllegalStateException("Table '" + tblList.name() + "' has no delete statement.");
        }
        if (updates && missing(sqls.updateRowSql())) {
            throw new IllegalStateException("Table '" + tblList.name() + "' has no update statement.");
        }
        if (inserts && missing(sqls.insertRowSql())) {
            throw new IllegalStateException("Table '" + tblList.name() + "' has no insert statement.");
        }
    }
    /** Checks the key and generation mode before opening the write transaction. */
    private void checkListKey(List<DataRow> modified, boolean inserts) {
        if (tblList.keyFields().size() != 1 || tblList.keyFieldColumn() == null) {
            throw new IllegalStateException("List save requires a single key field in the list table.");
        }
        var colKey = tblList.keyFieldColumn();
        if (colKey.type() != String.class) {
            if (colKey.type() != Integer.class && colKey.type() != Long.class) {
                throw new UnsupportedOperationException("List save requires a String, Integer or Long key.");
            }
            if (inserts && store.oidMode() == OidMode.None) {
                throw new UnsupportedOperationException("The provider has no integer identifier generation mode.");
            }
        }
        for (var row : modified) {
            if (!Objects.equals(row.getOriginal(colKey), row.get(colKey))) {
                throw new IllegalStateException("List save cannot change a primary key.");
            }
        }
    }

    //  ● Posting
    /** Remembers one key assignment for reversal after a confirmed rollback. */
    private record PreviousId(DataRow row, DataColumn<?> colKey, Object value) {}
    /** Binds stored fields using the original version for deleted rows. */
    private static SqlParams createRowParams(DataRow row) {
        var params = new SqlParams();
        for (var col : row.table().columns()) {
            if (!col.isComputed()) {
                params.add(col.name(), row.state() == DataRowState.Deleted ? row.getOriginal(col) : row.get(col));
            }
        }
        return params;
    }
    /** Rejects a write that left the database unchanged because no row matched. */
    private void postRow(SqlTransactionContext context, MemTable tbl, String sql, SqlParams params,
                         String operation) throws SQLException {
        if (store.execSql(context, sql, params) == 0) {
            throw new IllegalStateException(operation + " did not affect a row in table '" + tbl.name() + "'.");
        }
    }
    /** Preserves the declared key type and fails on a narrowing overflow. */
    private static void setGeneratedId(DataRow row, DataColumn<?> colKey, long id) {
        if (colKey.type() == Integer.class) {
            row.set(colKey.name(), Math.toIntExact(id));
        } else {
            row.set(colKey.name(), id);
        }
    }
    /** Assigns generator values before inserting and retrieves identity values in the same transaction. */
    private void postInserts(SqlTransactionContext context, MemTable tbl, List<DataRow> added,
                             List<PreviousId> previousIds) throws SQLException {
        var colKey = tbl.keyFieldColumn();
        var mode = colKey.type() == String.class ? OidMode.None : store.oidMode();
        String sql = tbl.sqls().insertRowSql();
        for (var row : added) {
            if (mode != OidMode.None) {
                previousIds.add(new PreviousId(row, colKey, row.get(colKey)));
            }
            if (mode == OidMode.Generator) {
                setGeneratedId(row, colKey, store.nextId(context, tbl.name()));
            }
            var params = createRowParams(row);
            if (mode == OidMode.AutoInc) {
                long id = store.insertAndGetId(context, sql, params, tbl.name(), colKey.name());
                setGeneratedId(row, colKey, id);
            } else {
                postRow(context, tbl, sql, params, "Insert");
            }
        }
    }
    /** Restores temporary keys in reverse order only after rollback succeeds. */
    private static void rollbackAndRestore(SqlTransactionContext context, List<PreviousId> previousIds) {
        if (context.isActive()) {
            try {
                context.rollback();
                for (var previous : previousIds.reversed()) {
                    previous.row().set(previous.colKey().name(), previous.value());
                }
            } catch (Exception ex) {
                Sys.logError(ex);
            }
        }
    }

    //  ● Construction
    /** Creates a table set without optional flags or row version checks. */
    public TableSet(SqlStore store, MemTable tblList, MemTable tblItem) {
        this(store, tblList, tblItem, EnumSet.noneOf(TableSetFlags.class));
    }
    /** Creates a table set with the specified options and no row version checks. */
    public TableSet(SqlStore store, MemTable tblList, MemTable tblItem, EnumSet<TableSetFlags> flags) {
        this(store, tblList, tblItem, flags, null);
    }
    /** Copies the options and records the optional item field for optimistic concurrency. */
    public TableSet(SqlStore store, MemTable tblList, MemTable tblItem, EnumSet<TableSetFlags> flags,
                    String rowVersionFieldName) {
        this.store = Objects.requireNonNull(store, "store");
        this.tblList = Objects.requireNonNull(tblList, "tblList");
        this.tblItem = Objects.requireNonNull(tblItem, "tblItem");
        this.flags = Objects.requireNonNull(flags, "flags").clone();
        this.rowVersionFieldName = rowVersionFieldName;
    }

    //  ● List loading
    /** Loads the supplied SELECT or the configured list SELECT for null or blank text. */
    public TableSetResult listSelect(String sqlText) {
        return listSelect(sqlText, new SqlParams());
    }
    /** Replaces list rows using the given parameters and reports the row count or failure. */
    public TableSetResult listSelect(String sqlText, SqlParams params) {
        try {
            String sql = sqlText == null || sqlText.isBlank() ? tblList.sqls().selectSql() : sqlText;
            if (sql == null || sql.isBlank()) {
                return new TableSetResult(TableSetResultStatus.ListSelectSqlEmpty, null, null);
            }
            tblList.setEventsDisabled(true);
            try {
                int count = store.selectTo(tblList, sql, params);
                return new TableSetResult(TableSetResultStatus.Success, null, null, count);
            } finally {
                tblList.setEventsDisabled(false);
            }
        } catch (Exception ex) {
            return new TableSetResult(TableSetResultStatus.ListSelectFailed, null, ex);
        }
    }

    //  ● List editing
    /**
     * Saves list deletions, updates and inserts in one transaction, leaving details and items alone.
     * AfterCommitFailed means the database committed before a subsequent failure.
     */
    public TableSetResult listSave() {
        boolean committed = false;
        try {
            var deleted = tblList.deletedRows();
            var modified = new ArrayList<DataRow>();
            var added = new ArrayList<DataRow>();
            for (var row : tblList.rows()) {
                if (row.state() == DataRowState.Modified) {
                    modified.add(row);
                } else if (row.state() == DataRowState.Added) {
                    added.add(row);
                }
            }
            if (deleted.isEmpty() && modified.isEmpty() && added.isEmpty()) {
                return new TableSetResult(TableSetResultStatus.Success, null, null);
            }
            checkListKey(modified, !added.isEmpty());
            prepareListSaveSql(!deleted.isEmpty(), !modified.isEmpty(), !added.isEmpty());
            var previousIds = new ArrayList<PreviousId>();
            try (var context = store.beginTransactionContext()) {
                try {
                    for (var row : deleted) {
                        postRow(context, tblList, tblList.sqls().deleteRowSql(), createRowParams(row), "Delete");
                    }
                    for (var row : modified) {
                        postRow(context, tblList, tblList.sqls().updateRowSql(), createRowParams(row), "Update");
                    }
                    postInserts(context, tblList, added, previousIds);
                    context.commit();
                    committed = true;
                } catch (Exception ex) {
                    rollbackAndRestore(context, previousIds);
                    throw ex;
                }
            }
            tblList.acceptChanges();
            return new TableSetResult(TableSetResultStatus.Success, null, null);
        } catch (Exception ex) {
            var status = committed ? TableSetResultStatus.AfterCommitFailed : TableSetResultStatus.ListSaveFailed;
            return new TableSetResult(status, null, ex);
        }
    }
    /** Rejects pending changes to the list table alone. */
    public void listCancel() {
        tblList.rejectChanges();
    }

    //  ● Item editing
    /** Discards active and deleted item rows throughout the tree, retaining schemas and SQL. */
    public void processEmpty() {
        editItem(tblItem::clearAll);
    }
    /** Clears the item tree and prepares a single new top-level row with its defaults and key. */
    public void processInsert() {
        processEmpty();
        editItem(tblItem::addNewRow);
    }
    /** Makes the current item tree the in-memory baseline without saving it. */
    public void acceptChanges() {
        tblItem.acceptChangesAll();
    }
    /** Restores the in-memory baseline of the item tree. */
    public void rejectChanges() {
        tblItem.rejectChangesAll();
    }
    /** Reports pending changes anywhere in the item tree, independently of the list. */
    public boolean hasChanges() {
        return tblItem.hasChangesAll();
    }

    //  ● Subscriptions
    /** Registers a listener for transaction stages during item commits. */
    public void addTransactionStageCommitListener(ITransactionListener listener) {
        commitListeners.add(Objects.requireNonNull(listener, "listener"));
    }
    /** Unregisters an item commit listener. */
    public void removeTransactionStageCommitListener(ITransactionListener listener) {
        commitListeners.remove(listener);
    }
    /** Registers a listener for transaction stages during item deletion. */
    public void addTransactionStageDeleteListener(ITransactionListener listener) {
        deleteListeners.add(Objects.requireNonNull(listener, "listener"));
    }
    /** Unregisters an item delete listener. */
    public void removeTransactionStageDeleteListener(ITransactionListener listener) {
        deleteListeners.remove(listener);
    }
}
