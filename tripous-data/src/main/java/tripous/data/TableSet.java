/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

import tripous.ExecTime;
import tripous.Sys;

import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * Coordinates a list table and a separate item tree. The caller owns the store and tables.
 * Memory operations leave database contents unchanged.
 */
public class TableSet {
    private static final int detailBatchSize = 100;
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
    /** Validates each table and only the statements required by its pending rows. */
    private void checkItemSaveTables(List<MemTable> tables) {
        tblItem.checkTopTableErrors();
        for (var tbl : tables) {
            String description = "Table '" + tbl.name() + "'";
            if (tbl.keyFields().size() != 1) {
                throw new IllegalStateException(description + " requires a single key field.");
            }
            if (tbl.master() != null) {
                tbl.relationMasterColumn();
                tbl.relationDetailColumn();
            }
            var colKey = tbl.keyFieldColumn();
            var type = colKey.type();
            if (type != String.class && type != Integer.class && type != Long.class) {
                throw new UnsupportedOperationException(description + " requires a String, Integer or Long key.");
            }
            var sqls = tbl.sqls();
            if (!tbl.deletedRows().isEmpty() && missing(sqls.deleteRowSql())) {
                throw new IllegalStateException(description + " has no delete statement.");
            }
            for (var row : tbl.rows()) {
                if (row.state() == DataRowState.Modified) {
                    if (missing(sqls.updateRowSql())) {
                        throw new IllegalStateException(description + " has no update statement.");
                    }
                    if (!Objects.equals(row.getOriginal(colKey), row.get(colKey))) {
                        throw new IllegalStateException(description + " cannot change a primary key.");
                    }
                } else if (row.state() == DataRowState.Added) {
                    if (missing(sqls.insertRowSql())) {
                        throw new IllegalStateException(description + " has no insert statement.");
                    }
                    if (type != String.class && store.oidMode() == OidMode.None) {
                        throw new UnsupportedOperationException("The provider has no integer identifier generation mode.");
                    }
                }
            }
        }
    }
    /** Orders masters before details, retaining declaration order within each level. */
    private static List<MemTable> getPostingOrder(List<MemTable> tables) {
        return tables.stream().sorted(Comparator.comparingInt(MemTable::level)).toList();
    }

    //  ● Posting
    /** Remembers a key or version assignment for reversal after a confirmed rollback. */
    private record PreviousValue(DataRow row, DataColumn<?> col, Object value) {}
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
    /** Reverses the entire insert order so dependent siblings are deleted before the tables they reference. */
    private void postItemDeletes(SqlTransactionContext context, List<MemTable> postingOrder) throws SQLException {
        var order = flags.contains(TableSetFlags.NoCascadeDeletes) ? postingOrder : postingOrder.reversed();
        for (var tbl : order) {
            postDeletes(context, tbl, tbl.deletedRows());
        }
    }
    /** Posts the original values of deleted rows in the caller's transaction. */
    private void postDeletes(SqlTransactionContext context, MemTable tbl, List<DataRow> deleted) throws SQLException {
        for (var row : deleted) {
            postRow(context, tbl, tbl.sqls().deleteRowSql(), createRowParams(row), "Delete");
        }
    }
    /** Posts current values for the supplied modified rows. */
    private void postUpdates(SqlTransactionContext context, MemTable tbl, List<DataRow> modified) throws SQLException {
        for (var row : modified) {
            postRow(context, tbl, tbl.sqls().updateRowSql(), createRowParams(row), "Update");
        }
    }
    /** Replaces matching temporary references only in direct details linked to this primary key. */
    private static void updateDetailKeys(MemTable tblMaster, Object previousId, Object id,
                                         List<PreviousValue> previousValues) {
        if (previousId == null || Objects.equals(previousId, id)) {
            return;
        }
        for (var tblDetail : tblMaster.details().tables()) {
            if (tblDetail.relationMasterColumn() != tblMaster.keyFieldColumn()) {
                continue;
            }
            var col = tblDetail.relationDetailColumn();
            for (var row : tblDetail.rows()) {
                if (previousId.equals(row.get(col))) {
                    previousValues.add(new PreviousValue(row, col, previousId));
                    row.set(col.name(), id);
                }
            }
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
                             List<PreviousValue> previousValues, boolean updateDetails) throws SQLException {
        var colKey = tbl.keyFieldColumn();
        var mode = colKey.type() == String.class ? OidMode.None : store.oidMode();
        String sql = tbl.sqls().insertRowSql();
        for (var row : added) {
            Object previousId = row.get(colKey);
            if (mode != OidMode.None) {
                previousValues.add(new PreviousValue(row, colKey, previousId));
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
            if (updateDetails && mode != OidMode.None) {
                updateDetailKeys(tbl, previousId, row.get(colKey), previousValues);
            }
        }
    }
    /** Restores temporary keys in reverse order only after rollback succeeds. */
    private static void rollbackAndRestore(SqlTransactionContext context, List<PreviousValue> previousValues) {
        if (context.isActive()) {
            try {
                context.rollback();
                for (var previous : previousValues.reversed()) {
                    previous.row().set(previous.col().name(), previous.value());
                }
            } catch (Exception ex) {
                Sys.logError(ex);
            }
        }
    }

    //  ● Item ownership
    /** Includes pending deletions in the same checks as active rows, regardless of view filters. */
    private static List<DataRow> itemRows(MemTable tbl) {
        if (tbl.deletedRows().isEmpty()) {
            return tbl.rows();
        }
        var rows = new ArrayList<>(tbl.rows());
        rows.addAll(tbl.deletedRows());
        return rows;
    }
    /** Reads the version that will be posted, including the original link for a deletion. */
    private static Object relationValue(DataRow row, DataColumn<?> col) {
        return row.state() == DataRowState.Deleted ? row.getOriginal(col) : row.get(col);
    }
    /** Checks every detail link and collects changed rows and their ancestors from the leaves up. */
    private static Set<DataRow> checkItemRelations(List<MemTable> tables) {
        Set<DataRow> required = Collections.newSetFromMap(new IdentityHashMap<>());
        for (int i = tables.size() - 1; i > 0; i--) {
            var tbl = tables.get(i);
            var rows = itemRows(tbl);
            if (rows.isEmpty()) {
                continue;
            }
            var colMaster = tbl.relationMasterColumn();
            var colDetail = tbl.relationDetailColumn();
            var colKey = tbl.keyFieldColumn();
            var parents = new HashMap<Object, DataRow>();
            for (var parent : itemRows(tbl.master())) {
                Object value = relationValue(parent, colMaster);
                if (value != null && parents.putIfAbsent(value, parent) != null) {
                    throw new IllegalStateException("Ambiguous parent for table '" + tbl.name() + "'.");
                }
            }
            var keys = new HashSet<>();
            for (var row : rows) {
                Object key = relationValue(row, colKey);
                if (key == null || !keys.add(key)) {
                    throw new IllegalStateException("Missing or duplicate key in table '" + tbl.name() + "'.");
                }
                var parent = parents.get(relationValue(row, colDetail));
                if (parent == null
                        || (parent.state() == DataRowState.Deleted && row.state() != DataRowState.Deleted)
                        || (parent.state() == DataRowState.Added && row.state() != DataRowState.Added)) {
                    throw new IllegalStateException("Invalid parent for a row in table '" + tbl.name() + "'.");
                }
                if (row.state() != DataRowState.Unchanged || required.contains(row)) {
                    required.add(row);
                    required.add(parent);
                }
            }
        }
        return required;
    }
    /** Locks existing rows from the root down and checks both sides of non-key relations. */
    private void checkStoredOwnership(SqlTransactionContext context, List<MemTable> tables, Set<DataRow> required)
            throws SQLException {
        if (required.isEmpty()) {
            return;
        }
        for (var tbl : tables) {
            var rows = itemRows(tbl).stream()
                    .filter(row -> required.contains(row) && row.state() != DataRowState.Added).toList();
            if (rows.isEmpty()) {
                continue;
            }
            var columns = new LinkedHashSet<DataColumn<?>>();
            columns.add(tbl.keyFieldColumn());
            if (tbl.master() != null) {
                columns.add(tbl.relationDetailColumn());
            }
            for (var tblChild : tbl.details().tables()) {
                if (itemRows(tblChild).stream().anyMatch(required::contains)) {
                    columns.add(tblChild.relationMasterColumn());
                }
            }
            var projection = List.copyOf(columns);
            for (int start = 0; start < rows.size(); start += detailBatchSize) {
                checkOwnershipBatch(context, tbl, projection, rows.subList(start, Math.min(start + detailBatchSize, rows.size())));
            }
        }
    }
    /** Matches stored rows by typed key because providers may return different widths and orders. */
    private void checkOwnershipBatch(SqlTransactionContext context, MemTable tbl, List<DataColumn<?>> columns,
            List<DataRow> batch) throws SQLException {
        var colKey = columns.getFirst();
        var fields = columns.stream().map(DataColumn::name).toList();
        String sql = store.selectRowsForUpdateSql(tbl.name(), colKey.name(), fields, batch.size());
        var params = new SqlParams();
        var expected = new HashMap<Object, DataRow>();
        for (var row : batch) {
            Object key = relationValue(row, colKey);
            params.add("Key" + expected.size(), key);
            expected.put(key, row);
        }
        try (var tblStored = store.select(context, sql, params)) {
            for (var stored : tblStored.rows()) {
                Object key = store.convertColumnValue(stored.get(0), colKey.type());
                var row = expected.remove(key);
                if (row == null) {
                    throw new IllegalStateException("Unexpected key in table '" + tbl.name() + "'.");
                }
                for (int i = 1; i < columns.size(); i++) {
                    var col = columns.get(i);
                    Object value = store.convertColumnValue(stored.get(i), col.type());
                    if (!Objects.equals(value, relationValue(row, col))) {
                        throw new IllegalStateException("Stored ownership does not match the item tree for table '"
                                + tbl.name() + "'.");
                    }
                }
            }
        }
        if (!expected.isEmpty()) {
            throw new IllegalStateException("Missing item tree row in table '" + tbl.name() + "'.");
        }
    }

    //  ● Item posting
    /** Records assignments made by posting so a rollback can retain the caller's edits. */
    private static final class ItemChanges {
        private final List<PreviousValue> previousValues = new ArrayList<>();
        private final List<DataRow> restoreUnchanged = new ArrayList<>();

        /** Restores one baseline only when the version assignment was the sole change. */
        private static void restoreUnchangedRow(DataRow row) {
            if (row.state() == DataRowState.Modified) {
                for (var col : row.table().columns()) {
                    if (!Objects.equals(row.get(col), row.getOriginal(col))) {
                        return;
                    }
                }
                row.acceptChanges();
            }
        }
        /** Attempts each restoration independently after the database confirms rollback. */
        private void restore() {
            for (var previous : previousValues.reversed()) {
                if (previous.row().state() == DataRowState.Detached) {
                    continue;
                }
                try {
                    previous.row().set(previous.col().name(), previous.value());
                } catch (Exception ex) {
                    Sys.logError(ex);
                }
            }
            for (var row : restoreUnchanged) {
                try {
                    restoreUnchangedRow(row);
                } catch (Exception ex) {
                    Sys.logError(ex);
                }
            }
        }
    }
    /** Checks the UUID format written by Tripous without changing the value used in the predicate. */
    private static boolean validRowVersion(String value) {
        if (value == null || value.length() != 36) {
            return false;
        }
        try {
            return UUID.fromString(value).toString().equalsIgnoreCase(value);
        } catch (IllegalArgumentException ex) {
            return false;
        }
    }
    /** Reserves a new version even for detail-only edits and reports a version-only master change. */
    private boolean prepareRowVersion(SqlTransactionContext context, DataRow row, ItemChanges changes)
            throws SQLException {
        if (missing(rowVersionFieldName)) {
            return false;
        }
        var colVersion = tblItem.findColumn(rowVersionFieldName);
        if (colVersion == null || colVersion.type() != String.class) {
            throw new IllegalStateException("Row version field '" + rowVersionFieldName + "' must exist and be a String.");
        }
        String previous = (String) row.get(colVersion);
        String version = UUID.randomUUID().toString();
        boolean unchanged = row.state() == DataRowState.Unchanged;
        if (row.state() != DataRowState.Added) {
            if (!validRowVersion(previous)) {
                throw new IllegalStateException("The existing item must have a valid row version.");
            }
            String table = tblItem.name();
            String key = tblItem.keyField();
            String field = colVersion.name();
            DataTableDef.validateIdentifier(table);
            DataTableDef.validateIdentifier(key);
            DataTableDef.validateIdentifier(field);
            char prefix = SqlProvider.GlobalPrefix;
            String sql = "update " + table + " set " + field + " = " + prefix + "NewVersion where "
                    + key + " = " + prefix + "RowId and " + field + " = " + prefix + "OldVersion";
            var params = new SqlParams().add("NewVersion", version).add("RowId", row.get(key))
                    .add("OldVersion", previous);
            if (store.execSql(context, sql, params) != 1) {
                throw new RowVersionConflictException(table);
            }
        }
        changes.previousValues.add(new PreviousValue(row, colVersion, previous));
        if (unchanged) {
            changes.restoreUnchanged.add(row);
        }
        row.set(colVersion.name(), version);
        return unchanged;
    }
    /** Requires exactly one active master before opening a posting transaction. */
    private void checkItemForCommit() {
        if (tblItem.rowCount() != 1 || !tblItem.deletedRows().isEmpty()) {
            throw new IllegalStateException("The item table must contain one active row to commit.");
        }
    }
    /** Posts one item tree within a caller-owned transaction, leaving acceptance until commit. */
    private void postItem(SqlTransactionContext context, ItemChanges changes) throws SQLException {
        var tables = tblItem.getTreeAsFlatList();
        checkItemSaveTables(tables);
        var required = checkItemRelations(tables);
        var item = tblItem.rows().getFirst();
        boolean versionOnly = prepareRowVersion(context, item, changes);
        checkStoredOwnership(context, tables, required);
        var postingOrder = getPostingOrder(tables);
        postItemDeletes(context, postingOrder);
        for (var tbl : postingOrder) {
            var modified = tbl.rows().stream().filter(row -> row.state() == DataRowState.Modified
                    && !(versionOnly && row == item)).toList();
            postUpdates(context, tbl, modified);
        }
        for (var tbl : postingOrder) {
            var added = tbl.rows().stream().filter(row -> row.state() == DataRowState.Added).toList();
            postInserts(context, tbl, added, changes.previousValues, true);
        }
    }

    //  ● Transaction notifications
    /** Dispatches a synchronous stage to a snapshot so callbacks may change subscriptions. */
    private void notifyStage(List<ITransactionListener> listeners, SqlTransactionContext context,
                             TransactionStage stage, ExecTime time, Object rowId) throws SQLException {
        var args = new TransactionEventArgs(store, context, stage, time, rowId);
        for (var listener : List.copyOf(listeners)) {
            listener.handle(args);
        }
    }
    /** Preserves the posting error even if a rollback listener fails. */
    private void notifyRollback(List<ITransactionListener> listeners, SqlTransactionContext context,
                                ExecTime time, Object rowId) {
        try {
            notifyStage(listeners, context, TransactionStage.Rollback, time, rowId);
        } catch (Exception ex) {
            Sys.logError(ex);
        }
    }
    /** Reports rollback completion only after a successful rollback. */
    private void rollbackItem(List<ITransactionListener> listeners, SqlTransactionContext context, Object rowId,
                              ItemChanges changes) {
        if (context.isActive()) {
            notifyRollback(listeners, context, ExecTime.Before, rowId);
            try {
                context.rollback();
            } catch (Exception ex) {
                Sys.logError(ex);
                return;
            }
            if (changes != null) {
                changes.restore();
            }
            notifyRollback(listeners, context, ExecTime.After, rowId);
        }
    }

    //  ● Item loading
    /** Maps the result by name and lets the destination calculate its own expressions. */
    private void importDetails(MemTable tblDetail, DataTable tblSource, Set<Object> importedKeys) {
        var colKey = tblDetail.keyFieldColumn();
        var colSourceKey = tblSource.findColumn(colKey.name());
        if (colSourceKey == null) {
            throw new IllegalStateException("Select for table '" + tblDetail.name()
                    + "' does not return key '" + colKey.name() + "'.");
        }
        var columns = tblDetail.columns();
        int[] sourceIndexes = new int[columns.size()];
        for (int i = 0; i < columns.size(); i++) {
            var col = columns.get(i);
            sourceIndexes[i] = col.isComputed() ? -1 : tblSource.indexOfColumn(col.name());
        }
        for (var row : tblSource.rows()) {
            Object key = store.convertColumnValue(row.get(colSourceKey), colKey.type());
            if (key == null) {
                throw new IllegalStateException("Select for table '" + tblDetail.name() + "' returned a null key.");
            }
            if (importedKeys.add(key)) {
                Object[] values = new Object[columns.size()];
                for (int i = 0; i < columns.size(); i++) {
                    if (sourceIndexes[i] >= 0) {
                        var col = columns.get(i);
                        values[i] = col == colKey ? key
                                : store.convertColumnValue(row.get(sourceIndexes[i]), col.type());
                    }
                }
                tblDetail.loadRow(values);
            }
        }
    }
    /** Loads every batch of a detail table before descending into its own details. */
    private void loadDetails(SqlTransactionContext context, MemTable tblMaster) throws SQLException {
        var details = tblMaster.details().tables();
        if (tblMaster.rowCount() == 0 || details.isEmpty()) {
            return;
        }
        var masterRows = tblMaster.rows();
        for (var tblDetail : details) {
            if (tblDetail.keyFields().size() != 1) {
                throw new IllegalStateException("Table '" + tblDetail.name() + "' requires a single key field.");
            }
            String text = tblDetail.sqls().selectSql();
            if (missing(text)) {
                throw new IllegalStateException("Table '" + tblDetail.name() + "' has no select statement.");
            }
            var colMaster = tblDetail.relationMasterColumn();
            var colDetail = tblDetail.relationDetailColumn();
            var keys = masterRows.stream().map(row -> row.get(colMaster))
                    .filter(Objects::nonNull).distinct().toList();
            if (keys.isEmpty()) {
                continue;
            }
            var importedKeys = new HashSet<Object>();
            var sql = new SelectSql(text);
            for (int offset = 0; offset < keys.size(); offset += detailBatchSize) {
                var params = new SqlParams();
                var names = new ArrayList<String>();
                int count = Math.min(detailBatchSize, keys.size() - offset);
                for (int i = 0; i < count; i++) {
                    String name = "MasterKey" + i;
                    names.add(SqlProvider.GlobalPrefix + name);
                    params.add(name, keys.get(offset + i));
                }
                sql.setWhereUser(tblDetail.name() + "." + colDetail.name()
                        + " in (" + String.join(", ", names) + ")");
                try (var tblSource = store.select(context, sql.text(), params)) {
                    importDetails(tblDetail, tblSource, importedKeys);
                }
            }
            loadDetails(context, tblDetail);
        }
    }
    /** Clears the old item and validates the load request before opening a transaction. */
    private boolean prepareLoad(Object rowId) {
        processEmpty();
        if (rowId == null || rowId instanceof String text && text.isBlank()) {
            return false;
        }
        tblItem.checkTopTableErrors();
        if (tblItem.keyFields().size() != 1) {
            throw new IllegalStateException("The item table requires a single key field.");
        }
        if (missing(tblItem.sqls().selectRowSql())) {
            throw new IllegalStateException("Table '" + tblItem.name() + "' has no select-row statement.");
        }
        return true;
    }
    /** Uses one load scope for the tree and checks deferred constraints before committing. */
    private boolean loadItemTree(SqlTransactionContext context, Object rowId) throws Exception {
        tblItem.beginDataLoad();
        try (AutoCloseable load = tblItem::endDataLoad) {
            int count = store.selectTo(context, tblItem, tblItem.sqls().selectRowSql(),
                    new SqlParams().add(tblItem.keyField(), rowId));
            if (count > 1) {
                throw new IllegalStateException("Select for item table '" + tblItem.name()
                        + "' returned more than one row.");
            }
            loadDetails(context, tblItem);
            return count == 1;
        }
    }

    //  ● Item deletion
    /** Reads the root with the provider's locking query before loading the working tree. */
    private boolean lockDeleteItem(SqlTransactionContext context, Object rowId, String expectedRowVersion)
            throws SQLException {
        String key = tblItem.keyField();
        var fields = expectedRowVersion == null ? List.of(key) : List.of(key, rowVersionFieldName);
        String sql = store.selectRowsForUpdateSql(tblItem.name(), key, fields, 1);
        try (var tblStored = store.select(context, sql, new SqlParams().add("Key0", rowId))) {
            if (tblStored.rowCount() == 0) {
                return false;
            }
            if (tblStored.rowCount() != 1) {
                throw new IllegalStateException("The delete key does not identify a unique item.");
            }
            if (expectedRowVersion != null && !expectedRowVersion.equals(tblStored.rows().getFirst().get(1))) {
                throw new RowVersionConflictException(tblItem.name());
            }
            return true;
        }
    }
    /** Rolls back listener writes too, reporting completion only after a successful rollback. */
    private void rollbackDelete(SqlTransactionContext context, Object rowId) throws SQLException {
        notifyRollback(deleteListeners, context, ExecTime.Before, rowId);
        context.rollback();
        notifyRollback(deleteListeners, context, ExecTime.After, rowId);
    }
    /** Locks, loads and deletes in one transaction. Only a fully loaded tree can be restored. */
    private TableSetResult deleteItem(Object rowId, String expectedRowVersion) {
        boolean committed = false;
        boolean loaded = false;
        var failure = TableSetResultStatus.LoadFailed;
        try {
            if (!prepareLoad(rowId)) {
                return new TableSetResult(TableSetResultStatus.InvalidId, rowId, null);
            }
            failure = TableSetResultStatus.DeleteFailed;
            tblItem.setEventsDisabled(true);
            try {
                notifyStage(deleteListeners, null, TransactionStage.Start, ExecTime.Before, rowId);
                try (var context = store.beginTransactionContext()) {
                    try {
                        notifyStage(deleteListeners, context, TransactionStage.Start, ExecTime.After, rowId);
                        failure = TableSetResultStatus.LoadFailed;
                        if (!lockDeleteItem(context, rowId, expectedRowVersion) || !loadItemTree(context, rowId)) {
                            rollbackDelete(context, rowId);
                            return new TableSetResult(TableSetResultStatus.NotFound, rowId, null);
                        }
                        tblItem.acceptChangesAll();
                        loaded = true;
                        failure = TableSetResultStatus.DeleteFailed;
                        tblItem.deleteAll(false);
                        notifyStage(deleteListeners, context, TransactionStage.Post, ExecTime.Before, rowId);
                        var tables = tblItem.getTreeAsFlatList();
                        checkItemSaveTables(tables);
                        postItemDeletes(context, getPostingOrder(tables));
                        notifyStage(deleteListeners, context, TransactionStage.Post, ExecTime.After, rowId);
                        notifyStage(deleteListeners, context, TransactionStage.Commit, ExecTime.Before, rowId);
                        context.commit();
                        committed = true;
                        tblItem.acceptChangesAll();
                        notifyStage(deleteListeners, context, TransactionStage.Commit, ExecTime.After, rowId);
                    } catch (Exception ex) {
                        if (context.isActive()) {
                            try {
                                rollbackDelete(context, rowId);
                            } catch (Exception cleanup) {
                                Sys.logError(cleanup);
                            }
                        }
                        throw ex;
                    }
                }
            } catch (Exception ex) {
                if (!committed) {
                    try {
                        if (loaded) {
                            tblItem.rejectChangesAll();
                            tblItem.refreshDetails();
                        } else {
                            processEmpty();
                        }
                    } catch (Exception cleanup) {
                        Sys.logError(cleanup);
                    }
                }
                throw ex;
            } finally {
                tblItem.setEventsDisabled(false);
            }
            tblItem.updateCurrentRow();
            return new TableSetResult(TableSetResultStatus.Success, rowId, null);
        } catch (Exception ex) {
            if (committed) {
                failure = TableSetResultStatus.AfterCommitFailed;
            } else if (ex instanceof RowVersionConflictException) {
                failure = TableSetResultStatus.RowVersionConflict;
            }
            return new TableSetResult(failure, rowId, ex);
        }
    }

    //  ● Batch posting
    /** Keeps unconfirmed work separate from the progress of earlier committed groups. */
    private final class BatchCommitContext {
        private final BatchCommitArgs args;
        private SqlTransactionContext context;
        private ItemChanges changes;
        private DataRow lastPostedRow;
        private Object lastPostedId;
        private int groupCount;
        private int groupLastIteration = -1;
        private int committedCount;
        private int lastCommittedIteration = -1;
        private BatchCommitStatus failureStatus = BatchCommitStatus.Failed;

        //  ● Private methods
        /** Opens a transaction only for the first actual post in a group. */
        private void post() throws SQLException {
            checkItemForCommit();
            if (context == null) {
                notifyStage(commitListeners, null, TransactionStage.Start, ExecTime.Before, null);
                context = store.beginTransactionContext();
                changes = new ItemChanges();
                notifyStage(commitListeners, context, TransactionStage.Start, ExecTime.After, null);
            }
            notifyStage(commitListeners, context, TransactionStage.Post, ExecTime.Before, null);
            var item = tblItem.rows().getFirst();
            postItem(context, changes);
            notifyStage(commitListeners, context, TransactionStage.Post, ExecTime.After, null);
            lastPostedRow = item;
            lastPostedId = item.get(tblItem.keyField());
            args.setPostCounter(args.postCounter() + 1);
            groupLastIteration = args.counter();
            groupCount++;
        }
        /** Confirms progress before running any code that can fail after commit. */
        private void commitGroup() throws SQLException {
            if (context == null) {
                return;
            }
            notifyStage(commitListeners, context, TransactionStage.Commit, ExecTime.Before, null);
            failureStatus = BatchCommitStatus.TransactionOutcomeUnknown;
            context.commit();
            failureStatus = BatchCommitStatus.AfterCommitFailed;
            committedCount += groupCount;
            lastCommittedIteration = groupLastIteration;
            if (tblItem.rows().contains(lastPostedRow)) {
                tblItem.acceptChangesAll();
            }
            notifyStage(commitListeners, context, TransactionStage.Commit, ExecTime.After, null);
            context.close();
            context = null;
            changes = null;
            lastPostedRow = null;
            groupCount = 0;
        }
        /** Processes skips and posts, committing full groups before the continuation callback. */
        private void runIterations() throws SQLException {
            while (true) {
                boolean posted = args.beforeFunc().execute(args);
                if (posted) {
                    post();
                    if (groupCount == args.transLimit()) {
                        commitGroup();
                    }
                }
                boolean more = args.afterFunc().execute(args, lastPostedId);
                failureStatus = BatchCommitStatus.Failed;
                if (!more) {
                    break;
                }
                if (posted) {
                    processEmpty();
                }
                args.setCounter(args.counter() + 1);
            }
            commitGroup();
        }

        //  ● Construction
        /** Creates fresh transaction state for this invocation. */
        private BatchCommitContext(BatchCommitArgs args) {
            this.args = args;
        }

        //  ● Execution
        /** Returns only confirmed progress even if a later commit or rollback fails. */
        private BatchCommitResult execute() {
            args.setCounter(0);
            args.setPostCounter(0);
            tblItem.setEventsDisabled(true);
            try {
                runIterations();
                return new BatchCommitResult(BatchCommitStatus.Success, committedCount, lastCommittedIteration, null);
            } catch (Exception ex) {
                if (context != null && context.isActive()) {
                    rollbackItem(commitListeners, context, null, changes);
                    if (context.isActive()) {
                        failureStatus = BatchCommitStatus.TransactionOutcomeUnknown;
                    }
                }
                return new BatchCommitResult(failureStatus, committedCount, lastCommittedIteration, ex);
            } finally {
                if (context != null) {
                    context.close();
                }
                tblItem.setEventsDisabled(false);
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
            var previousValues = new ArrayList<PreviousValue>();
            try (var context = store.beginTransactionContext()) {
                try {
                    postDeletes(context, tblList, deleted);
                    postUpdates(context, tblList, modified);
                    postInserts(context, tblList, added, previousValues, false);
                    context.commit();
                    committed = true;
                } catch (Exception ex) {
                    rollbackAndRestore(context, previousValues);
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

    //  ● Item database operations
    /**
     * Discards the previous item, then loads one row and its detail tree in one transaction.
     * An invalid or missing identifier leaves the tree empty. Failures trigger a cleanup attempt.
     */
    public TableSetResult load(Object rowId) {
        try {
            if (!prepareLoad(rowId)) {
                return new TableSetResult(TableSetResultStatus.InvalidId, rowId, null);
            }
            boolean found;
            tblItem.setEventsDisabled(true);
            try {
                try (var context = store.beginTransactionContext()) {
                    found = loadItemTree(context, rowId);
                    context.commit();
                }
                tblItem.acceptChangesAll();
            } finally {
                tblItem.setEventsDisabled(false);
            }
            tblItem.refreshDetails();
            return new TableSetResult(found ? TableSetResultStatus.Success : TableSetResultStatus.NotFound,
                    rowId, null);
        } catch (Exception ex) {
            try {
                processEmpty();
            } catch (Exception cleanup) {
                if (cleanup != ex) {
                    ex.addSuppressed(cleanup);
                }
            }
            return new TableSetResult(TableSetResultStatus.LoadFailed, rowId, ex);
        }
    }
    /**
     * Deletes the stored tree without comparing a client version. Start precedes loading.
     * Post runs with the rows marked for deletion. AfterCommitFailed means the deletion committed.
     */
    public TableSetResult delete(Object rowId) {
        return deleteItem(rowId, null);
    }
    /** Deletes only when the stored version exactly matches the supplied 36-character UUID. */
    public TableSetResult delete(Object rowId, String expectedRowVersion) {
        checkDeleteVersion(expectedRowVersion);
        return deleteItem(rowId, expectedRowVersion);
    }
    /** Checks an explicit version before clearing the item, invoking hooks or starting a transaction. */
    void checkDeleteVersion(String expectedRowVersion) {
        if (missing(rowVersionFieldName)) {
            throw new IllegalStateException("Deleting with a version requires a row version field.");
        }
        if (!validRowVersion(expectedRowVersion)) {
            throw new IllegalArgumentException("Expected row version must be a valid 36-character UUID.");
        }
    }
    /**
     * Saves one item and its details in one transaction, optionally reloading after commit.
     * With a version field, every existing item advances its version even without edits.
     * AfterCommitFailed retains the committed key, including when reloading fails.
     */
    public TableSetResult commit(boolean reselect) {
        boolean committed = false;
        Object rowId = null;
        try {
            checkItemForCommit();
            var changes = new ItemChanges();
            tblItem.setEventsDisabled(true);
            try {
                notifyStage(commitListeners, null, TransactionStage.Start, ExecTime.Before, null);
                try (var context = store.beginTransactionContext()) {
                    try {
                        notifyStage(commitListeners, context, TransactionStage.Start, ExecTime.After, null);
                        notifyStage(commitListeners, context, TransactionStage.Post, ExecTime.Before, null);
                        postItem(context, changes);
                        notifyStage(commitListeners, context, TransactionStage.Post, ExecTime.After, null);
                        notifyStage(commitListeners, context, TransactionStage.Commit, ExecTime.Before, null);
                        context.commit();
                        committed = true;
                        rowId = tblItem.rows().getFirst().get(tblItem.keyField());
                        tblItem.acceptChangesAll();
                        notifyStage(commitListeners, context, TransactionStage.Commit, ExecTime.After, null);
                    } catch (Exception ex) {
                        rollbackItem(commitListeners, context, null, changes);
                        throw ex;
                    }
                }
            } finally {
                tblItem.setEventsDisabled(false);
            }
            if (reselect) {
                var result = load(rowId);
                if (result.status() == TableSetResultStatus.LoadFailed) {
                    throw result.exception();
                }
                if (result.status() != TableSetResultStatus.Success) {
                    throw new IllegalStateException("The committed item could not be reloaded.");
                }
            }
            tblItem.updateCurrentRow();
            return new TableSetResult(TableSetResultStatus.Success, rowId, null);
        } catch (Exception ex) {
            var status = committed ? TableSetResultStatus.AfterCommitFailed
                    : ex instanceof RowVersionConflictException ? TableSetResultStatus.RowVersionConflict
                    : TableSetResultStatus.CommitFailed;
            return new TableSetResult(status, rowId, ex);
        }
    }

    //  ● Batch database operations
    /**
     * Posts callback-prepared items in groups. A continued post clears the working tree before
     * the next iteration, so callers must retain their source data for retry. The result counts
     * only confirmed posts. The ID passed to the continuation callback may still be provisional.
     */
    public BatchCommitResult commitBatch(BatchCommitArgs args) {
        return new BatchCommitContext(Objects.requireNonNull(args, "args")).execute();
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
