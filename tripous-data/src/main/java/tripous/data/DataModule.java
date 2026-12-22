/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

import tripous.TripousRuntimeException;
import tripous.UserContext;

import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.function.Consumer;

/** Owns the list, item tree and independent stock tables for one editing session. */
public class DataModule implements AutoCloseable {
    private final List<MemTable> ownedTables = new ArrayList<>();
    private final Consumer<DataTableEvent> tableListener = this::handleTableEvent;
    private final ITransactionListener commitListener = this::tableSetTransactionStageCommit;
    private final ITransactionListener deleteListener = this::tableSetTransactionStageDelete;
    private boolean closed;
    private boolean initializing;
    private ModuleDef moduleDef;
    private UserContext userContext;
    private SqlStore store;
    private TableList tables;
    private TableList stocks;
    private MemTable tblItem;
    private MemTable tblList;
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

    //  ● List query preparation
    /** Keeps generated placeholders together with their values. */
    private record FilteredSql(String sqlText, SqlParams params) {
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
        switch (result.exception()) {
            case null -> { }
            case SQLException ex -> throw ex;
            case RuntimeException ex -> throw ex;
            default -> throw new TripousRuntimeException(result.exception());
        }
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
    public MemTable getTable(String tableName) {
        return tables.get(tableName);
    }
    /** Checks whether the item tree contains the named table. */
    public boolean tableExists(String tableName) {
        return findTable(tableName) != null;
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
    public MemTable itemTable() {
        return tblItem;
    }
    /** Returns the independent list table. */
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
    public Object lastCommittedId() {
        return lastCommittedId;
    }
    /** Sets the last committed item key. */
    protected void setLastCommittedId(Object value) {
        lastCommittedId = value;
    }
}
