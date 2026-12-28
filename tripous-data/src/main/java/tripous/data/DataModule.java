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
import tripous.Texts;
import tripous.TripousRuntimeException;
import tripous.UserContext;

import java.math.BigDecimal;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.function.ToIntFunction;

/** Owns the list, item tree and independent stock tables for one editing session. */
public class DataModule implements IDataModule, AutoCloseable {
    private final List<MemTable> ownedTables = new ArrayList<>();
    private final Consumer<DataTableEvent> tableListener = this::handleTableEvent;
    private final ITransactionListener commitListener = this::handleTransactionStageCommit;
    private final ITransactionListener deleteListener = this::tableSetTransactionStageDelete;
    private GeneratedCode generatedCode;
    private boolean closed;
    private boolean initializing;
    private ModuleDef moduleDef;
    private UserContext userContext;
    private SqlStore store;
    private TableList tables;
    private TableList stocks;
    private MemTable tblItem;
    private MemTable tblList;
    private int insertingCount;
    private int editingCount;
    private int deletingCount;
    private int committingCount;
    private DataMode state = DataMode.None;
    private TableSetResult lastTableSetResult;
    private Object lastEditedId;
    private Object lastDeletedId;
    private Object lastCommittedId;
    /** Coordinates persistence for the working tables after initialization. */
    protected TableSet tableSet;

    //  ● Private methods
    /** Rejects closed, recursive and repeated initialization before changing the context. */
    private void checkInitialization(ModuleDef definition, UserContext context) {
        if (closed) {
            throw new IllegalStateException("The data module is closed.");
        }
        if (initializing || moduleDef != null) {
            throw new IllegalStateException("The data module is already initializing or initialized.");
        }
        Objects.requireNonNull(definition, "definition").checkAccess(context);
    }
    /** Narrows only an inferred 64-bit field linked to a 32-bit field. */
    private static boolean matchIntegerWidth(FieldDef source, FieldDef target, Set<FieldDef> inferred) {
        if (source == null || target == null || source.dataType() != DataFieldType.Integer
                || target.dataType() != DataFieldType.Int64 || !inferred.contains(target)) {
            return false;
        }
        target.setDataType(DataFieldType.Integer);
        return true;
    }
    /** Records ownership independently of subsequent edits to the public collections. */
    private MemTable own(MemTable tbl) {
        ownedTables.add(tbl);
        return tbl;
    }
    /** Builds all tables before attaching any of their relationships. */
    private TableList createTables(ModuleDef definition, SqlStore newStore) {
        var result = new TableList();
        var definitions = definition.getTables();
        for (var item : definitions) {
            var tbl = own(item.createDescriptorTable());
            tbl.sqls().assignFrom(item.buildSql(newStore.oidMode()));
            result.add(tbl);
        }
        for (var item : definitions) {
            var tblMaster = result.get(item.name());
            for (var detail : item.details()) {
                tblMaster.details().add(result.get(detail.name()));
            }
        }
        for (var tbl : result) {
            tbl.addTableListener(tableListener);
        }
        return result;
    }
    /** Loads independent stocks, using a validated table name when SQL is omitted. */
    private TableList loadStocks(ModuleDef definition, SqlStore newStore) throws SQLException {
        var result = new TableList();
        for (var stock : definition.stocks()) {
            String sql = stock.sqlText();
            if (sql == null || sql.isBlank()) {
                DataTableDef.validateIdentifier(stock.name());
                sql = "select * from " + stock.name();
            }
            var tbl = own(new MemTable(stock.name()));
            tbl.sqls().setSelectSql(sql);
            result.add(tbl);
            newStore.selectTo(tbl, sql);
        }
        return result;
    }
    /** Dispatches synchronous item events and preserves SQL failures across the listener boundary. */
    private void handleTableEvent(DataTableEvent args) {
        var tbl = (MemTable) args.tbl();
        try {
            switch (args.kind()) {
                case RowRemoving -> {
                    if (moduleDef.cascadeDeletes()) {
                        tbl.deleteDetailRows(args.row());
                    }
                    rowDeleting(tbl, args);
                }
                case ColumnChanging -> columnChanging(tbl, args);
                case ColumnChanged -> columnChanged(tbl, args);
                case NewRowAdding -> {
                    if (tbl.master() != null) {
                        setDefaultValues(tbl, args.row());
                    }
                    newRowAdding(tbl, args);
                }
                case NewRowAdded -> newRowAdded(tbl, args);
                default -> { }
            }
        } catch (SQLException ex) {
            throw new TripousRuntimeException(ex);
        }
    }
    /** Unsubscribes and closes owned tables in reverse creation order, preserving earlier failures. */
    private void releaseTables() {
        if (tableSet != null) {
            tableSet.removeTransactionStageCommitListener(commitListener);
            tableSet.removeTransactionStageDeleteListener(deleteListener);
        }
        for (var tbl : ownedTables) {
            tbl.removeTableListener(tableListener);
        }
        generatedCode = null;
        tableSet = null;
        moduleDef = null;
        store = null;
        tables = null;
        stocks = null;
        tblItem = null;
        tblList = null;
        userContext = null;
        state = DataMode.None;
        lastTableSetResult = null;
        lastEditedId = null;
        lastDeletedId = null;
        lastCommittedId = null;
        RuntimeException failure = null;
        while (!ownedTables.isEmpty()) {
            try {
                ownedTables.removeLast().close();
            } catch (RuntimeException ex) {
                if (failure == null) {
                    failure = ex;
                } else if (failure != ex) {
                    failure.addSuppressed(ex);
                }
            }
        }
        if (failure != null) {
            throw failure;
        }
    }

    //  ● Required fields
    /** Reports a missing value without including the contents of the row in the message. */
    private static void requireValue(DataRow row, FieldDef field) {
        if (row.isNullOrEmpty(field.name())) {
            String message = Texts.L("A value is required for field %1$s in table %2$s.");
            throw new TripousBusinessException(message.formatted(field.name(), row.table().name()));
        }
    }
    /** Defers only values assigned during insertion, after the module has validated the item. */
    private boolean generatedOnInsert(MemTable tbl, FieldDef field) {
        if (field.name().equalsIgnoreCase(tbl.keyField())) {
            var type = tbl.keyFieldColumn().type();
            return (type == Integer.class || type == Long.class) && store.oidMode() != OidMode.None;
        }
        return tbl == tblItem && (field.name().equalsIgnoreCase(moduleDef.rowVersionFieldName())
                || hasCodeProvider() && field.name().equalsIgnoreCase(moduleDef.codeFieldName()));
    }
    /** Checks all active changed rows independently of the visible master and detail filters. */
    private void checkRequiredFields() {
        for (var definition : moduleDef.getTables()) {
            var tbl = getTable(definition.name());
            for (var field : definition.fields()) {
                if (!field.isRequired()) {
                    continue;
                }
                boolean generated = generatedOnInsert(tbl, field);
                for (var row : tbl.rows()) {
                    if (row.state() == DataRowState.Modified || row.state() == DataRowState.Added && !generated) {
                        requireValue(row, field);
                    }
                }
            }
        }
    }

    //  ● Code reservation
    /** Reports whether the module reserves a code during posting. */
    private boolean hasCodeProvider() {
        return moduleDef.codeProvider() != null && !moduleDef.codeProvider().isBlank();
    }
    /** A custom provider may skip numbering, but a required code must still be present. */
    private void checkRequiredCode() {
        if (hasCodeProvider() && tblItem.rowCount() == 1) {
            var row = tblItem.rows().getFirst();
            var field = moduleDef.table().findField(moduleDef.codeFieldName());
            if (row.state() == DataRowState.Added && field.isRequired()) {
                requireValue(row, field);
            }
        }
    }
    /** Retains the exact value to restore after a confirmed rollback. */
    private record GeneratedCode(DataRow row, DataColumn<?> col, Object previousValue) {
    }
    /** Resolves reservation state before notifying application transaction hooks. */
    private void handleTransactionStageCommit(TransactionEventArgs args) throws SQLException {
        if (args.stage() == TransactionStage.Start && args.execTime() == ExecTime.Before && generatedCode != null) {
            var row = generatedCode.row();
            if (row.state() != DataRowState.Detached && tblItem.rows().contains(row)) {
                throw new IllegalStateException("The outcome of the previous generated code reservation is unknown. "
                        + "Reload the item before retrying.");
            }
            generatedCode = null;
        }
        if (args.stage() == TransactionStage.Post && args.execTime() == ExecTime.Before) {
            assignCodeValue(args.transaction());
            checkRequiredCode();
        }
        if (args.stage() == TransactionStage.Rollback && args.execTime() == ExecTime.After && generatedCode != null) {
            generatedCode.row().set(generatedCode.col().name(), generatedCode.previousValue());
            generatedCode = null;
        }
        if (args.stage() == TransactionStage.Commit && args.execTime() == ExecTime.After) {
            generatedCode = null;
        }
        tableSetTransactionStageCommit(args);
    }

    //  ● JSON item selection
    /** Rejects a missing identifier before invoking application conversion hooks. */
    private static void checkJsonId(String id) {
        if (id == null || id.isBlank()) {
            throw new IllegalArgumentException("An item ID is required.");
        }
    }
    /** Loads the requested item and preserves the table set status on a failed lookup. */
    private void editJsonItem(String id) throws SQLException {
        if (!edit(jsonConvertRowId(id))) {
            throw new NoSuchElementException("Item '" + id + "' was not found in data module '" + name() + "'.");
        }
    }
    /** Finds a single active parent, rejecting ambiguous packet relationships. */
    private static DataRow packetParent(MemTable tblMaster, Predicate<DataRow> matches) {
        DataRow result = null;
        for (var candidate : tblMaster.rows()) {
            if (matches.test(candidate)) {
                if (result != null) {
                    throw new IllegalStateException("Multiple matching parents in '" + tblMaster.name() + "'.");
                }
                result = candidate;
            }
        }
        return result;
    }
    /** Selects ancestors first so each detail becomes visible under its actual parent. */
    private static void selectPacketRow(MemTable tbl, DataRow row) {
        var tblMaster = tbl.master();
        if (tblMaster != null) {
            var relation = tbl.relationColumns();
            var parent = packetParent(tblMaster, candidate -> {
                for (int i = 0; i < relation.parent().size(); i++) {
                    if (!Objects.equals(candidate.get(relation.parent().get(i)), row.get(relation.child().get(i)))) {
                        return false;
                    }
                }
                return true;
            });
            if (parent == null) {
                throw new IllegalStateException("The packet row in '" + tbl.name() + "' has no parent.");
            }
            selectPacketRow(tblMaster, parent);
        }
        if (!tbl.trySetCurrentRow(row)) {
            throw new IllegalStateException("The packet row in '" + tbl.name() + "' is not visible.");
        }
    }

    //  ● List query preparation
    /** Keeps generated placeholders together with their values. */
    protected record FilteredSql(String sqlText, SqlParams params) {
        //  ● Construction
        /** Allows application subclasses in other packages to supply their query and bindings. */
        public FilteredSql {
            Objects.requireNonNull(sqlText, "sqlText");
            Objects.requireNonNull(params, "params");
        }
    }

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
    /** Validates the original outer limit before wrapping the SELECT for filtering. */
    private FilteredSql buildFilteredListSql(String sqlText, SqlFilterDefs filters) {
        var params = new SqlParams();
        if (filters.isEmpty()) {
            return new FilteredSql(sqlText, params);
        }
        store.applyRowLimit(sqlText, Db.settings().defaultRowLimit());
        String sql = SqlWhereFilterFormatter.applyFilters(sqlText, filters, params, store.serverType());
        return new FilteredSql(sql, params);
    }

    //  ● Operation results
    /** Publishes the outcome before propagating a failure, including failures after commit. */
    private void checkTableSetResult(TableSetResult result) throws SQLException {
        lastTableSetResult = result;
        throwIfFailed(result);
    }
    /** Propagates a failure after operation-specific state has been published. */
    private static void throwIfFailed(TableSetResult result) throws SQLException {
        switch (result.exception()) {
            case null -> { }
            case SQLException ex -> throw ex;
            case RuntimeException ex -> throw ex;
            default -> throw new TripousRuntimeException(result.exception());
        }
    }
    /** Runs the common hooks and records confirmed deletions even if a later callback fails. */
    private void deleteItem(Object rowId, String expectedRowVersion) throws SQLException {
        checkCanDelete(rowId);
        deletingCount++;
        try {
            deleting(rowId);
            setState(DataMode.None);
            var result = expectedRowVersion == null
                    ? tableSet.delete(rowId) : tableSet.delete(rowId, expectedRowVersion);
            if (result.status() == TableSetResultStatus.Success
                    || result.status() == TableSetResultStatus.AfterCommitFailed) {
                setLastDeletedId(rowId);
            }
            checkTableSetResult(result);
            if (result.status() == TableSetResultStatus.Success) {
                deleted(rowId);
            }
        } finally {
            deletingCount--;
        }
    }
    /** Checks the selected parent before creating a detail row for a local or JSON request. */
    private DataRow addDetailRow(MemTable tbl) {
        if (!canAddDetailLine(tbl)) {
            throw new IllegalStateException("A detail line cannot be added for the current parent row.");
        }
        return tbl.addNewRow();
    }
    /** Executes a local operation on the calling thread and reports its outcome through the stage. */
    private static <T> CompletionStage<T> completeLocal(Callable<T> operation) {
        try {
            return CompletableFuture.completedFuture(operation.call());
        } catch (Exception ex) {
            return CompletableFuture.failedFuture(ex);
        }
    }

    //  ● Batch preparation
    /** Makes the caller's arguments reflect the current table set iteration and post count. */
    private static void copyBatchCounters(BatchCommitArgs from, BatchCommitArgs to) {
        to.setCounter(from.counter());
        to.setPostCounter(from.postCounter());
    }
    /** Pairs a source column with a type-checked destination on the main table. */
    private record BatchColumn(DataColumn<?> colSource, DataColumn<?> colTarget) {
    }
    /** Validates all matching insertable fields before preparing the first item. */
    private List<BatchColumn> batchColumns(DataTable tblSource) {
        var columns = new ArrayList<BatchColumn>();
        Set<DataColumn<?>> targets = Collections.newSetFromMap(new IdentityHashMap<>());
        for (var colSource : tblSource.columns()) {
            var field = moduleDef.table().findField(colSource.name());
            if (field == null || !field.isNativeField() || field.isNoInsertOrUpdate()
                    || field.name().equalsIgnoreCase(moduleDef.rowVersionFieldName())) {
                continue;
            }
            var colTarget = tblItem.findColumn(field.name());
            if (colTarget == null) {
                throw new IllegalStateException("Target column '" + field.name() + "' was not found.");
            }
            if (!targets.add(colTarget)) {
                throw new IllegalArgumentException("Multiple source columns match '" + colTarget.name() + "'.");
            }
            if (colSource.type() != colTarget.type()) {
                throw new IllegalArgumentException("Column type mismatch for '" + colSource.name() + "'.");
            }
            columns.add(new BatchColumn(colSource, colTarget));
        }
        return columns;
    }

    //  ● Construction
    /** Creates an uninitialized module without opening a connection. */
    public DataModule() {
    }

    //  ● Initialization
    /** Supplies the current session to the overridable initialization method. */
    public final void initialize(ModuleDef definition, UserContext context) throws SQLException {
        checkInitialization(definition, context);
        userContext = context;
        try {
            initialize(definition);
        } finally {
            if (moduleDef == null) {
                userContext = null;
            }
        }
    }
    /** Prepares the working tables and stocks without selecting a list or opening an item. */
    public void initialize(ModuleDef definition) throws SQLException {
        checkInitialization(definition, userContext);
        initializing = true;
        try {
            SqlStore newStore;
            if (DbConfig.allowUpdatingTableSchema()) {
                definition = definition.clone();
                newStore = SqlStores.createSqlStore(definition.connectionName());
                updateTableSchema(definition, newStore);
                definition.checkDescriptor();
            } else {
                definition.checkDescriptor();
                newStore = SqlStores.createSqlStore(definition.connectionName());
            }
            var newTables = createTables(definition, newStore);
            var tblNewItem = newTables.get(definition.table().name());
            tblNewItem.setDetailsActive(true);
            var tblNewList = own(new MemTable("List"));
            var newStocks = loadStocks(definition, newStore);
            var flags = definition.cascadeDeletes() ? EnumSet.noneOf(TableSetFlags.class)
                    : EnumSet.of(TableSetFlags.NoCascadeDeletes);
            var newTableSet = new TableSet(newStore, tblNewList, tblNewItem, flags, definition.rowVersionFieldName());
            newTableSet.addTransactionStageCommitListener(commitListener);
            newTableSet.addTransactionStageDeleteListener(deleteListener);
            if (definition.selectList().isEmpty()) {
                var select = definition.selectList().add("DEFAULT", "select * from " + definition.table().name());
                select.setOwner(definition);
                select.checkDescriptor();
            }
            store = newStore;
            tables = newTables;
            stocks = newStocks;
            tblItem = tblNewItem;
            tblList = tblNewList;
            tableSet = newTableSet;
            moduleDef = definition;
            loadDefaultValues();
        } catch (SQLException | RuntimeException | Error ex) {
            try {
                releaseTables();
            } catch (RuntimeException cleanup) {
                ex.addSuppressed(cleanup);
            }
            throw ex;
        } finally {
            initializing = false;
        }
    }
    /** Completes a private copy and propagates integer widths across all related inferred fields. */
    protected void updateTableSchema(ModuleDef definition, SqlStore store) throws SQLException {
        var schema = DbSchemaLoader.load(store.schema().connectionInfo());
        var definitions = definition.getTables();
        Set<FieldDef> inferred = Collections.newSetFromMap(new IdentityHashMap<>());
        for (var item : definitions) {
            var matches = schema.tables().stream().filter(tbl -> item.name().equalsIgnoreCase(tbl.name())).toList();
            if (matches.size() != 1) {
                throw new IllegalStateException("Expected one metadata table named '" + item.name()
                        + "', found " + matches.size() + ".");
            }
            item.updateFrom(matches.getFirst(), store, inferred);
        }
        boolean changed;
        do {
            changed = false;
            for (var item : definitions) {
                for (var detail : item.details()) {
                    var pair = item.getRelationFields(detail);
                    changed |= matchIntegerWidth(pair.master(), pair.detail(), inferred);
                    changed |= matchIntegerWidth(pair.detail(), pair.master(), inferred);
                }
            }
        } while (changed);
    }
    /** Loads reusable defaults after all working tables and services are available. */
    protected void loadDefaultValues() throws SQLException {
    }
    /** Closes owned tables once. A closed module cannot be initialized again. */
    @Override
    public void close() {
        if (!closed) {
            if (initializing) {
                throw new IllegalStateException("Cannot close a data module during initialization.");
            }
            closed = true;
            releaseTables();
        }
    }

    //  ● Table events
    /** Receives proposed column changes before they are applied. */
    protected void columnChanging(MemTable tbl, DataTableEvent args) throws SQLException {
    }
    /** Receives completed column changes. */
    protected void columnChanged(MemTable tbl, DataTableEvent args) throws SQLException {
    }
    /** Runs after optional cascade deletion and before the row leaves its table. */
    protected void rowDeleting(MemTable tbl, DataTableEvent args) throws SQLException {
    }
    /** Applies application defaults to a new detail row before newRowAdding. */
    protected void setDefaultValues(MemTable tbl, DataRow row) throws SQLException {
    }
    /** Receives a prepared row before attachment. */
    protected void newRowAdding(MemTable tbl, DataTableEvent args) throws SQLException {
    }
    /** Receives a newly attached row. */
    protected void newRowAdded(MemTable tbl, DataTableEvent args) throws SQLException {
    }

    //  ● Code providers
    /** Selects a registered series for a new item. An override may return null to skip generation. */
    protected CodeProviderDef getCodeProviderDef() {
        return DataRegistry.codeProviders().get(moduleDef.codeProvider());
    }
    /** Reserves and formats the next business code in the active item transaction using the local date. */
    protected String getNextCodeLocked(SqlTransactionContext transaction, CodeProviderDef provider) throws SQLException {
        Objects.requireNonNull(transaction, "transaction");
        String name = Objects.requireNonNull(provider, "provider").name();
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("A code provider name is required.");
        }
        var date = LocalDate.now();
        String table = DbConfig.sysNumberSeriesTableName();
        String sql = store.selectForUpdateSql(table, "Code");
        var params = new SqlParams().add("Code", name);
        var row = store.selectResults(transaction, sql, params);
        if (row == null) {
            throw new IllegalStateException("Number series '" + name + "' was not found.");
        }
        if (!Sys.toBoolean(row.get("IsActive"))) {
            throw new IllegalStateException("Number series '" + name + "' is inactive.");
        }
        int period = (Integer) store.convertColumnValue(row.get("ResetPeriodId"), Integer.class);
        var entry = new CodeProviderEntry((String) row.get("Pattern"), ResetPeriod.fromValue(period));
        String marker = entry.getResetValue(date);
        String previous = (String) row.get("LastResetValue");
        int number = !marker.isEmpty() && !marker.equalsIgnoreCase(previous)
                ? 1 : (Integer) store.convertColumnValue(row.get("NextNumber"), Integer.class);
        String code = entry.format(date, number);
        params.add("NextNumber", Math.incrementExact(number)).add("LastResetValue", marker.isEmpty() ? previous : marker);
        store.execSql(transaction, "update " + table
                + " set NextNumber=:NextNumber, LastResetValue=:LastResetValue where Code=:Code", params);
        return code;
    }
    /** Assigns a code only to a new main row whose configured field is blank. */
    protected void assignCodeValue(SqlTransactionContext transaction) throws SQLException {
        if (!hasCodeProvider() || tblItem.rowCount() != 1) {
            return;
        }
        var row = tblItem.rows().getFirst();
        var col = tblItem.findColumn(moduleDef.codeFieldName());
        if (col == null) {
            throw new IllegalStateException("Code field '" + moduleDef.codeFieldName() + "' was not found.");
        }
        if (row.state() != DataRowState.Added || !Objects.toString(row.get(col), "").isBlank()) {
            return;
        }
        var provider = getCodeProviderDef();
        if (provider != null) {
            String code = getNextCodeLocked(transaction, provider);
            generatedCode = new GeneratedCode(row, col, row.get(col));
            row.set(col.name(), code);
        }
    }

    //  ● Transaction events
    /** Receives commit stages in the table set's transaction. */
    protected void tableSetTransactionStageCommit(TransactionEventArgs args) throws SQLException {
    }
    /** Receives delete stages in the table set's transaction. */
    protected void tableSetTransactionStageDelete(TransactionEventArgs args) throws SQLException {
    }

    //  ● Table lookup
    /** Returns the named item table or null when absent. */
    public MemTable findTable(String tableName) {
        return tables.find(tableName);
    }
    /** Returns the named item table or throws if absent. */
    @Override
    public MemTable getTable(String tableName) {
        return tables.get(tableName);
    }
    /** Checks whether the item tree contains the named table. */
    public boolean tableExists(String tableName) {
        return findTable(tableName) != null;
    }

    //  ● Local form operations
    /** Loads the filtered list on the calling thread and returns its row count. */
    @Override
    public final CompletionStage<Integer> listSelectAsync(SelectDef select, SqlFilterDefs filters) {
        return completeLocal(() -> listSelect(select, filters));
    }
    /** Prepares a new item with the local module's defaults. */
    @Override
    public final CompletionStage<Void> insertAsync() {
        return completeLocal(() -> {
            insert();
            return null;
        });
    }
    /** Allows a detail row when its immediate master has a current, non-deleted row. */
    public boolean canAddDetailLine(MemTable tblDetail) {
        var tblMaster = tblDetail == null ? null : tblDetail.master();
        var parent = tblMaster == null ? null : tblMaster.currentRow();
        return parent != null && parent.state() != DataRowState.Deleted;
    }
    /** Adds a row through the table's normal default and notification sequence. */
    @Override
    public final CompletionStage<DataRow> addDetailAsync(MemTable tbl) {
        return completeLocal(() -> addDetailRow(tbl));
    }
    /** Deletes the requested item through the local module. */
    @Override
    public final CompletionStage<Void> deleteAsync(Object rowId) {
        return completeLocal(() -> {
            delete(rowId);
            return null;
        });
    }
    /** Deletes through the version-aware local operation. */
    @Override
    public final CompletionStage<Void> deleteAsync(Object rowId, String expectedRowVersion) {
        return completeLocal(() -> {
            delete(rowId, expectedRowVersion);
            return null;
        });
    }
    /** Completes normally for invalid or missing keys. Inspect lastTableSetResult for the status. */
    @Override
    public final CompletionStage<Void> editAsync(Object rowId) {
        return completeLocal(() -> {
            edit(rowId);
            return null;
        });
    }
    /** Saves without reloading. The saved key is available through lastCommittedId. */
    @Override
    public final CompletionStage<Void> commitAsync() {
        return completeLocal(() -> {
            commit(false);
            return null;
        });
    }

    //  ● List definitions
    /** Resolves a named SELECT or returns the first declaration for a blank name. */
    protected SelectDef getListSelectDef(String selectName) {
        var selects = moduleDef.selectList();
        if (selectName != null && !selectName.isBlank()) {
            return selects.get(selectName);
        }
        if (selects.isEmpty()) {
            throw new IllegalStateException("Data module '" + name() + "' has no list SELECT.");
        }
        return selects.getFirst();
    }
    /** Returns the shared declarations or fresh suggestions, validating Boolean output types. */
    @Override
    public final SqlFilterDefs getListFilterDefinitions(SelectDef select) throws SQLException {
        Objects.requireNonNull(select, "select");
        var filters = select.filterDefs();
        if (filters.isEmpty()) {
            filters = select.defineFilters(store);
        }
        select.validateBooleanFilterTypes(store, filters);
        return filters;
    }

    //  ● List selection
    /** Loads the SELECT as declared, without applying any filter definitions. */
    public int listSelect(SelectDef select) throws SQLException {
        lastTableSetResult = null;
        Objects.requireNonNull(select, "select");
        return listSelect(select.sqlText());
    }
    /** Loads the list using the active filters supplied by the application. */
    public int listSelect(SelectDef select, SqlFilterDefs filters) throws SQLException {
        lastTableSetResult = null;
        Objects.requireNonNull(select, "select");
        if (filters == null || filters.isEmpty()) {
            return listSelect(select);
        }
        var filtered = buildFilteredListSql(select.sqlText(), filters);
        return listSelect(filtered.sqlText(), filtered.params());
    }
    /** Loads the list using SQL without parameters. */
    public int listSelect(String sqlText) throws SQLException {
        return listSelect(sqlText, new SqlParams());
    }
    /** Applies the framework row limit and returns the loaded count. Blank SQL leaves the list intact. */
    public int listSelect(String sqlText, SqlParams params) throws SQLException {
        lastTableSetResult = null;
        if (sqlText == null || sqlText.isBlank()) {
            return 0;
        }
        int rowLimit = Db.settings().defaultRowLimit();
        if (rowLimit <= 0) {
            throw new IllegalStateException("The data module list row limit must be positive.");
        }
        var result = tableSet.listSelect(store.applyRowLimit(sqlText, rowLimit), params);
        checkTableSetResult(result);
        return result.rowCount();
    }

    //  ● List editing
    /** Saves pending list changes in one transaction using the configured list SQL. */
    public void listSave() throws SQLException {
        lastTableSetResult = null;
        checkTableSetResult(tableSet.listSave());
    }
    /** Rejects pending list changes without replacing the last operation result. */
    public void listCancel() {
        tableSet.listCancel();
    }

    //  ● Item checks
    /** Prevents a new item from displacing pending changes anywhere in the current tree. */
    public void checkCanInsert() throws SQLException {
        if (hasChanges()) {
            throw new IllegalStateException("Cannot insert while the current item has unsaved changes.");
        }
    }
    /** Protects the current item before loading another one, including a reload of the same key. */
    public void checkCanEdit(Object rowId) throws SQLException {
        if (hasChanges()) {
            throw new IllegalStateException("Cannot edit while the current item has unsaved changes.");
        }
    }
    /** Protects the current item before deletion reloads its target. */
    public void checkCanDelete(Object rowId) throws SQLException {
        if (hasChanges()) {
            throw new IllegalStateException("Cannot delete while the current item has unsaved changes.");
        }
    }
    /** Validates required fields before posting. Overrides should call the base implementation. */
    public void checkCanCommit(boolean reselect) throws SQLException {
        checkRequiredFields();
    }

    //  ● Item hooks
    /** Runs before the previous editing mode is cleared for insertion. */
    protected void inserting() throws SQLException {
    }
    /** Assigns application defaults to the new main row before its audit values. */
    protected void setDefaultValues() throws SQLException {
    }
    /** Stamps the single live main row in UTC, preserving creation fields on existing rows. */
    protected void setAuditValues() throws SQLException {
        if (tblItem == null || tblItem.rowCount() != 1) {
            return;
        }
        var row = tblItem.rows().getFirst();
        if (row.state() == DataRowState.Deleted) {
            return;
        }
        String userId = currentUserId();
        boolean createdBy = row.containsColumn("CreatedBy");
        boolean modifiedBy = row.containsColumn("ModifiedBy");
        if ((createdBy || modifiedBy) && (userId == null || userId.isBlank())) {
            throw new IllegalStateException("A current user ID is required for the item audit fields.");
        }
        var now = LocalDateTime.now(ZoneOffset.UTC);
        if (row.state() == DataRowState.Added) {
            if (createdBy) {
                row.set("CreatedBy", userId);
            }
            if (row.containsColumn("CreatedAt")) {
                row.set("CreatedAt", now);
            }
        }
        if (modifiedBy) {
            row.set("ModifiedBy", userId);
        }
        if (row.containsColumn("ModifiedAt")) {
            row.set("ModifiedAt", now);
        }
    }
    /** Runs after a new item has entered insert mode. */
    protected void inserted() throws SQLException {
    }
    /** Runs before the previous editing mode is cleared for loading. */
    protected void editing(Object rowId) throws SQLException {
    }
    /** Runs after the requested item has entered edit mode. */
    protected void edited(Object rowId) throws SQLException {
    }
    /** Runs before the previous editing mode is cleared for deletion. */
    protected void deleting(Object rowId) throws SQLException {
    }
    /** Runs after deletion and its transaction notifications have succeeded. */
    protected void deleted(Object rowId) throws SQLException {
    }
    /** Completes pending edits before audit assignment and validation. Local rows apply edits immediately. */
    protected void endEdit() throws SQLException {
    }
    /** Runs after validation and before writing a single item or each accepted batch item. */
    protected void committing(boolean reselect) throws SQLException {
    }
    /** Runs after a successful save and any requested reload, outside the transaction. */
    protected void committed(boolean reselect, Object rowId) throws SQLException {
    }

    //  ● Item operations
    /** Prepares one new item in memory and clears the tree if preparation fails. */
    public void insert() throws SQLException {
        lastTableSetResult = null;
        checkCanInsert();
        insertingCount++;
        try {
            inserting();
            setState(DataMode.None);
            try {
                tableSet.processInsert();
                setDefaultValues();
                setAuditValues();
            } catch (Exception ex) {
                try {
                    tableSet.processEmpty();
                } catch (Exception cleanup) {
                    if (cleanup != ex) {
                        ex.addSuppressed(cleanup);
                    }
                }
                throw ex;
            }
            setState(DataMode.Insert);
            inserted();
        } finally {
            insertingCount--;
        }
    }
    /** Loads the item tree for editing. Returns false for an invalid or missing key. */
    public boolean edit(Object rowId) throws SQLException {
        lastTableSetResult = null;
        checkCanEdit(rowId);
        editingCount++;
        try {
            editing(rowId);
            setState(DataMode.None);
            var result = tableSet.load(rowId);
            checkTableSetResult(result);
            if (result.status() != TableSetResultStatus.Success) {
                return false;
            }
            setLastEditedId(rowId);
            setState(DataMode.Edit);
            edited(rowId);
            return true;
        } finally {
            editingCount--;
        }
    }
    /** Deletes the current stored item if the module permits deletion without a version. */
    public void delete(Object rowId) throws SQLException {
        lastTableSetResult = null;
        if (moduleDef != null && moduleDef.requireRowVersionOnDelete()) {
            throw new IllegalStateException("This module requires an expected row version for deletion.");
        }
        deleteItem(rowId, null);
    }
    /** Deletes only if the supplied version matches the stored row. */
    public void delete(Object rowId, String expectedRowVersion) throws SQLException {
        lastTableSetResult = null;
        tableSet.checkDeleteVersion(expectedRowVersion);
        deleteItem(rowId, expectedRowVersion);
    }
    /**
     * Saves the item tree and returns its key, optionally reloading it from the database.
     * A confirmed commit followed by a table set failure records the key and clears the mode.
     * A failure in the final committed hook leaves the successful result and edit mode intact.
     */
    public Object commit(boolean reselect) throws SQLException {
        lastTableSetResult = null;
        endEdit();
        setAuditValues();
        checkCanCommit(reselect);
        committingCount++;
        try {
            committing(reselect);
            var result = tableSet.commit(reselect);
            lastTableSetResult = result;
            if (result.status() == TableSetResultStatus.Success
                    || result.status() == TableSetResultStatus.AfterCommitFailed) {
                setLastCommittedId(result.id());
                setState(result.status() == TableSetResultStatus.Success ? DataMode.Edit : DataMode.None);
            }
            throwIfFailed(result);
            committed(reselect, result.id());
            return result.id();
        } finally {
            committingCount--;
        }
    }
    /** Discards pending item changes in memory, leaving an existing item in edit mode. */
    @Override
    public void cancel() {
        var previous = state();
        if (previous == DataMode.None) {
            return;
        }
        tableSet.rejectChanges();
        if (previous == DataMode.Insert) {
            setState(DataMode.None);
        }
    }
    /** Reports changes in the item tree independently of the list and stocks. */
    @Override
    public boolean hasChanges() {
        return tableSet.hasChanges();
    }

    //  ● Item FactBoxes
    /** Collects visible FactBoxes in declaration order, even when there is no current item. */
    public List<JsonItemFactBox> getFactBoxes() throws SQLException {
        if (!isInitialized()) {
            throw new IllegalStateException("The data module must be initialized before obtaining FactBoxes.");
        }
        var result = new ArrayList<JsonItemFactBox>();
        var row = currentRow();
        for (var definition : moduleDef.factBoxes()) {
            if (definition.isVisible()) {
                var context = new ItemFactBoxContext(definition, this, row);
                var box = new JsonItemFactBox();
                box.setName(definition.name());
                box.setTitle(definition.title());
                box.setData(definition.createProvider().getData(context));
                result.add(box);
            }
        }
        return result;
    }

    //  ● JSON operations
    /** Parses integer keys at the declared width and preserves text keys verbatim. */
    protected Object jsonConvertRowId(String id) {
        if (!isInitialized()) {
            throw new IllegalStateException("The data module must be initialized.");
        }
        var colKey = itemTable().keyFieldColumn();
        if (colKey.type() == Integer.class) {
            return Integer.valueOf(id.strip());
        }
        if (colKey.type() == Long.class) {
            return Long.valueOf(id.strip());
        }
        return id;
    }
    /** Captures the initialized session without changing its state or reloading data. */
    public JsonDataModule jsonInitialize() {
        return new JsonDataModule(this);
    }
    /** Prepares an unsaved item with the normal defaults and returns its packet. */
    public JsonDataModule jsonInsert() throws SQLException {
        insert();
        return new JsonDataModule(this);
    }
    /** Loads an item by text ID and throws if the requested item does not exist. */
    public JsonDataModule jsonEdit(String id) throws SQLException {
        lastTableSetResult = null;
        checkJsonId(id);
        editJsonItem(id);
        return new JsonDataModule(this);
    }
    /** Uses the current item for a blank ID or loads the specified item before requesting FactBoxes. */
    public List<JsonItemFactBox> jsonGetFactBoxes(String id) throws SQLException {
        lastTableSetResult = null;
        if (id != null && !id.isBlank()) {
            editJsonItem(id);
        }
        return getFactBoxes();
    }
    /** Deletes by text ID. An absent item leaves a NotFound result without throwing. */
    public void jsonDelete(String id) throws SQLException {
        lastTableSetResult = null;
        checkJsonId(id);
        delete(jsonConvertRowId(id));
    }
    /** Deletes by text ID using the version supplied by the client. */
    public void jsonDelete(String id, String expectedRowVersion) throws SQLException {
        lastTableSetResult = null;
        checkJsonId(id);
        delete(jsonConvertRowId(id), expectedRowVersion);
    }

    //  ● JSON item reconstruction
    /** Requires exactly the server's item tables, including empty details, with columns in schema order. */
    protected final void validateJsonItemTree(JsonDataModule source) {
        Objects.requireNonNull(source, "source");
        if (!name().equalsIgnoreCase(source.name())) {
            throw new IllegalArgumentException("The packet does not belong to the requested module.");
        }
        if (source.tables() == null) {
            throw new IllegalArgumentException("The packet must contain the complete item tree.");
        }
        var packets = new TreeMap<String, JsonDataTable>(String.CASE_INSENSITIVE_ORDER);
        for (var packet : source.tables()) {
            if (packet == null || packet.name() == null || packet.name().isBlank()) {
                throw new IllegalArgumentException("Each item table in the packet must have a name.");
            }
            if (packets.put(packet.name(), packet) != null) {
                throw new IllegalArgumentException("Duplicate packet table '" + packet.name() + "'.");
            }
        }
        for (var tbl : tblItem.getTreeAsFlatList()) {
            var packet = packets.remove(tbl.name());
            if (packet == null) {
                throw new IllegalArgumentException("Missing packet table '" + tbl.name() + "'.");
            }
            var columns = packet.columns();
            if (columns == null || columns.size() != tbl.columnCount()) {
                throw new IllegalArgumentException("Expected all columns of table '" + tbl.name() + "'.");
            }
            for (int i = 0; i < columns.size(); i++) {
                var col = columns.get(i);
                if (col == null || !tbl.findColumn(i).name().equalsIgnoreCase(col.name())) {
                    throw new IllegalArgumentException("Invalid column at index " + i + " in '" + tbl.name() + "'.");
                }
            }
        }
        if (!packets.isEmpty()) {
            throw new IllegalArgumentException("Unexpected packet table '" + packets.firstKey() + "'.");
        }
    }
    /** Copies rows using the server schema and collects deletions throughout this subtree. */
    protected void jsonApplyTableRows(MemTable tbl, JsonDataModule source, List<DataRow> deferredDeletes) {
        if (tbl == null || source == null || source.tables() == null) {
            return;
        }
        for (var packet : source.tables()) {
            if (packet != null && tbl.name().equalsIgnoreCase(packet.name())) {
                packet.rowsTo(tbl, deferredDeletes);
                for (var tblDetail : tbl.details().tables()) {
                    jsonApplyTableRows(tblDetail, source, deferredDeletes);
                }
                return;
            }
        }
    }
    /** Restores a validated packet in a fresh module, deleting descendants before their parents. */
    protected final void restoreJsonItemTree(JsonDataModule source) {
        setState(DataMode.fromValue(source.state()));
        tblItem.beginDataLoad();
        try {
            var deferredDeletes = new ArrayList<DataRow>();
            jsonApplyTableRows(tblItem, source, deferredDeletes);
            deferredDeletes.sort(Comparator.comparingInt((DataRow row) -> ((MemTable) row.table()).level()).reversed());
            for (var row : deferredDeletes) {
                row.remove();
            }
        } finally {
            tblItem.endDataLoad();
        }
    }
    /** Prepares one top or detail row in a fresh module without saving the working tree. */
    public final JsonDataTable jsonGetRowDefaults(String tableName, String parentId, JsonDataModule source)
            throws SQLException {
        if (tableName == null || tableName.isBlank()) {
            throw new IllegalArgumentException("A table name is required.");
        }
        validateJsonItemTree(source);
        var tblTarget = getTable(tableName);
        DataRow row;
        if (tblTarget == tblItem) {
            if (parentId != null && !parentId.isEmpty() || source.tables().stream().anyMatch(packet ->
                    packet.rows() != null && !packet.rows().isEmpty()
                    || packet.deleted() != null && !packet.deleted().isEmpty())) {
                throw new IllegalArgumentException("A new top row requires an empty item tree and no parent.");
            }
            insert();
            row = currentRow();
        } else {
            if (parentId == null || parentId.isBlank()) {
                throw new IllegalArgumentException("A parent ID is required.");
            }
            if (source.state() != DataMode.Edit.value() && source.state() != DataMode.Insert.value()) {
                throw new IllegalArgumentException("An active item is required to add a detail.");
            }
            restoreJsonItemTree(source);
            var tblMaster = tblTarget.master();
            var parent = packetParent(tblMaster, candidate ->
                    parentId.equalsIgnoreCase(Objects.toString(candidate.get(tblMaster.keyField()), "")));
            if (parent == null) {
                throw new IllegalArgumentException("The parent row was not found in the working tree.");
            }
            selectPacketRow(tblMaster, parent);
            row = addDetailRow(tblTarget);
        }
        try (var tblResult = tblTarget.clone()) {
            tblResult.importRow(row);
            var definition = moduleDef.getTables().stream()
                    .filter(item -> item.name().equalsIgnoreCase(tblTarget.name())).findFirst().orElseThrow();
            return new JsonDataTable(tblResult, definition);
        }
    }
    /** Restores the validated item tree in a fresh module and returns the reloaded item after saving. */
    public JsonDataModule jsonCommit(JsonDataModule source) throws SQLException {
        lastTableSetResult = null;
        validateJsonItemTree(source);
        restoreJsonItemTree(source);
        commit(true);
        return new JsonDataModule(this);
    }

    //  ● JSON list filters
    /** Converts an operand according to the registered logical type. */
    protected Object convertSelectFilterValue(Object value, DataFieldType dataType) {
        if (value == null) {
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
            case Boolean -> convertSelectFilterBoolean(value);
            case Date -> filterDateTime(value).toLocalDate();
            case DateTime -> filterDateTime(value);
            default -> throw new IllegalArgumentException("Unsupported filter data type: " + dataType);
        };
    }
    /** Normalizes Boolean names and integer flags to the Tripous storage values. */
    protected int convertSelectFilterBoolean(Object value) {
        return Sys.toBoolean(value) ? 1 : 0;
    }
    /** Returns the comparisons available to a client for the given field type. */
    protected EnumSet<ConditionOp> getFilterConditionOps(DataFieldType dataType) {
        return switch (dataType) {
            case Boolean -> EnumSet.of(ConditionOp.Equal);
            case String -> EnumSet.of(ConditionOp.Equal, ConditionOp.Contains, ConditionOp.StartsWith, ConditionOp.EndsWith);
            case Integer, Int64, Decimal, Decimal_, Double, Date, DateTime ->
                    EnumSet.of(ConditionOp.Equal, ConditionOp.GreaterOrEqual, ConditionOp.LessOrEqual, ConditionOp.Between);
            default -> EnumSet.noneOf(ConditionOp.class);
        };
    }
    /** Resolves one declared filter and returns null when a required operand is absent. */
    protected SqlFilterDef createSelectFilter(SelectDef select, JsonSelectFilter filter) {
        if (filter == null || filter.name() == null || filter.name().isBlank()) {
            throw new IllegalArgumentException("A filter name is required.");
        }
        if (filter.selectName() != null && !filter.selectName().isBlank()
                && !filter.selectName().equalsIgnoreCase(select.name())) {
            throw new IllegalArgumentException("Filter SELECT does not match '" + select.name() + "'.");
        }
        var source = select.filterDefs().find(filter.name());
        if (source == null) {
            throw new IllegalArgumentException("Unknown filter '" + filter.name() + "' for SELECT '" + select.name() + "'.");
        }
        var connector = filterOperator(filter.boolOp(), BoolOp.And, BoolOp.values(), BoolOp::value);
        if (connector != BoolOp.And && connector != BoolOp.Or) {
            throw new IllegalArgumentException("Unsupported filter connector: " + connector);
        }
        var condition = filterOperator(filter.conditionOp(), source.conditionOp(), ConditionOp.values(), ConditionOp::value);
        var type = source.filterDataType();
        boolean declaredRange = type == DataFieldType.String && condition == ConditionOp.Between
                && source.conditionOp() == ConditionOp.Between;
        if (!declaredRange && !getFilterConditionOps(type).contains(condition)) {
            throw new IllegalArgumentException("Unsupported condition " + condition + " for filter '" + source.name() + "'.");
        }
        Object value = convertSelectFilterValue(filter.value(), type);
        Object value2 = condition == ConditionOp.Between ? convertSelectFilterValue(filter.value2(), type) : null;
        if (value == null || (condition == ConditionOp.Between && value2 == null)) {
            return null;
        }
        var result = new SqlFilterDef();
        result.setName(source.name());
        result.setTitleKey(source.titleKey());
        return result.setFieldName(source.fieldName()).setFilterDataType(type).setBoolOp(connector)
                .setConditionOp(condition).setValue(value).setValue2(value2);
    }
    /** Collects active predicates in request order, retaining repeated filter names. */
    protected SqlFilterDefs createSelectFilters(SelectDef select, JsonSelectFilters filters) {
        var result = new SqlFilterDefs();
        result.setAllowDuplicateNames(true);
        if (filters != null) {
            for (var filter : filters) {
                var active = createSelectFilter(select, filter);
                if (active != null) {
                    result.add(active);
                }
            }
        }
        return result;
    }
    /** Builds a parameterized query from the registered SQL and active filters. */
    protected FilteredSql buildListSelectSql(SelectDef select, JsonSelectFilters filters) {
        if (select.sqlText() == null || select.sqlText().isBlank()) {
            throw new IllegalStateException("List SELECT '" + select.name() + "' has no SQL statement.");
        }
        return buildFilteredListSql(select.sqlText(), createSelectFilters(select, filters));
    }

    //  ● JSON list selection
    /** Loads an unfiltered list, using the first declared query for a blank name. */
    public JsonSelectListResult jsonSelectList(String selectName) throws SQLException {
        return jsonSelectList(selectName, null);
    }
    /** Uses the normal list workflow and returns the selected query's presentation metadata. */
    public JsonSelectListResult jsonSelectList(String selectName, JsonSelectFilters filters) throws SQLException {
        lastTableSetResult = null;
        var select = getListSelectDef(selectName);
        String selectedName = select.name();
        var query = buildListSelectSql(select, filters);
        if (query.params().count() == 0 && query.sqlText().equals(select.sqlText())) {
            listSelect(select);
        } else {
            listSelect(query.sqlText(), query.params());
        }
        return new JsonSelectListResult(new JsonDataTable(listTable(), null, select), selectedName);
    }

    //  ● Batch operations
    /**
     * Posts callback-prepared items in transaction groups. Each requested post completes edits,
     * assigns audit values, then calls checkCanCommit(false) and committing(false).
     * The result reports only confirmed progress.
     */
    public BatchCommitResult commitBatch(BatchCommitArgs args) {
        Objects.requireNonNull(args, "args");
        var inner = new BatchCommitArgs(current -> {
            copyBatchCounters(current, args);
            boolean post = args.beforeFunc().execute(args);
            if (post) {
                endEdit();
                setAuditValues();
                checkCanCommit(false);
                committing(false);
            }
            return post;
        }, (current, id) -> {
            copyBatchCounters(current, args);
            return args.afterFunc().execute(args, id);
        }, args.transLimit());
        inner.setTag(args.tag());
        committingCount++;
        try {
            var result = tableSet.commitBatch(inner);
            if (tblItem.rowCount() == 0) {
                setState(DataMode.None);
            } else if (tblItem.rows().getFirst().state() == DataRowState.Unchanged) {
                setState(DataMode.Edit);
            }
            return result;
        } finally {
            copyBatchCounters(inner, args);
            committingCount--;
        }
    }
    /**
     * Inserts matching main-table fields from a source outside the item tree without modifying its rows.
     * Row versions are generated locally. Manual codes do not advance the configured series,
     * so the caller must keep them distinct from generated codes.
     */
    public BatchCommitResult batchInsert(DataTable tblSource) {
        Objects.requireNonNull(tblSource, "tblSource");
        if (!isInitialized()) {
            throw new IllegalStateException("The data module must be initialized.");
        }
        if (tblItem.getTreeAsFlatList().stream().anyMatch(tbl -> tbl == tblSource)) {
            throw new IllegalArgumentException("The source table must be outside the item tree.");
        }
        var rows = List.copyOf(tblSource.rows());
        if (rows.isEmpty()) {
            return new BatchCommitResult(BatchCommitStatus.Success, 0, -1, null);
        }
        var columns = batchColumns(tblSource);
        return commitBatch(new BatchCommitArgs(args -> {
            var source = rows.get(args.counter());
            insert();
            var target = tblItem.rows().getFirst();
            for (var column : columns) {
                target.set(column.colTarget().name(), source.get(column.colSource()));
            }
            return true;
        }, (args, id) -> args.counter() < rows.size() - 1));
    }

    //  ● Operation flags
    /** Returns whether an insert is active, including nested calls. */
    public boolean isInserting() {
        return insertingCount > 0;
    }
    /** Returns whether an edit is active, including nested calls. */
    public boolean isEditing() {
        return editingCount > 0;
    }
    /** Returns whether a delete is active, including nested calls. */
    public boolean isDeleting() {
        return deletingCount > 0;
    }
    /** Returns whether a commit is active, including nested calls. */
    public boolean isCommitting() {
        return committingCount > 0;
    }

    //  ● Properties
    /** Displays the configured module name when available. */
    @Override
    public String toString() {
        return moduleDef == null ? super.toString() : moduleDef.name();
    }
    /** Returns whether the working tables are available. */
    public boolean isInitialized() {
        return moduleDef != null;
    }
    /** Returns the registered name. */
    public String name() {
        return moduleDef.name();
    }
    /** Returns the effective definition or null before initialization. */
    public ModuleDef moduleDef() {
        return moduleDef;
    }
    /** Returns the store used by the current module. */
    public SqlStore store() {
        return store;
    }
    /** Returns the current session or request context. */
    public UserContext userContext() {
        return userContext;
    }
    /** Returns the current user ID, or null when unavailable. */
    public String currentUserId() {
        return userContext == null || userContext.currentUser() == null ? null : userContext.currentUser().id();
    }
    /** Returns the item tables in master-first order. */
    public TableList tables() {
        return tables;
    }
    /** Returns the independent stock tables. */
    public TableList stocks() {
        return stocks;
    }
    /** Returns the root of the editable tree. */
    @Override
    public MemTable itemTable() {
        return tblItem;
    }
    /** Returns the independent list table. */
    @Override
    public MemTable listTable() {
        return tblList;
    }
    /** Returns the item root as a row provider host. */
    public IRowProviderHost rowProviderHost() {
        return tblItem;
    }
    /** Returns the current top row or null. */
    public DataRow currentRow() {
        return tblItem.currentRow();
    }
    /** Returns the current item key or null. */
    public Object id() {
        var row = currentRow();
        return row == null ? null : row.get(tblItem.keyField());
    }
    /** Returns whether details follow the master selection. */
    public boolean detailsActive() {
        return tblItem.detailsActive();
    }
    /** Acquires or releases one activation level on the item tree. */
    public void setDetailsActive(boolean value) {
        tblItem.setDetailsActive(value);
    }
    /** Returns the editing mode. */
    public DataMode state() {
        return state;
    }
    /** Sets the editing mode. */
    protected void setState(DataMode value) {
        state = value;
    }
    /** Returns the latest table set result or null. */
    public TableSetResult lastTableSetResult() {
        return lastTableSetResult;
    }
    /** Returns the last edited item key or null. */
    public Object lastEditedId() {
        return lastEditedId;
    }
    /** Sets the last edited item key. */
    protected void setLastEditedId(Object value) {
        lastEditedId = value;
    }
    /** Returns the last deleted item key or null. */
    public Object lastDeletedId() {
        return lastDeletedId;
    }
    /** Sets the last deleted item key. */
    protected void setLastDeletedId(Object value) {
        lastDeletedId = value;
    }
    /** Returns the last committed item key or null. */
    @Override
    public Object lastCommittedId() {
        return lastCommittedId;
    }
    /** Sets the last committed item key. */
    protected void setLastCommittedId(Object value) {
        lastCommittedId = value;
    }
}
