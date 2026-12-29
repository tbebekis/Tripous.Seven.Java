/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package minierp.remapp;

import java.math.BigDecimal;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.function.BooleanSupplier;

import javafx.application.Platform;
import tripous.Json;
import tripous.Strings;
import tripous.data.*;
import tripous.desktop.fx.IDetailReferenceSource;
import tripous.desktop.fx.IFactBoxDataSource;

/** Maintains the stable JavaFX working tables for a single remote form. */
public final class RemoteFormDataModule implements IDataModule, IDetailReferenceSource, IFactBoxDataSource {
    private final DataModuleRemClient client;
    private final String moduleName;
    private final MemTable listTable;
    private final MemTable itemTable;
    private final Map<FieldDef, LookupSource> lookups = new IdentityHashMap<>();
    private JsonDataModule itemPacket;
    private Object lastCommittedId;
    private JsonDataModule initialDraft;
    private long editVersion;
    private DataRow changedRow;
    private String changedField;

    //  ● Working tables
    /** Attaches each declared detail to its parent. */
    private static MemTable createItemTree(TableDef definition) {
        var tbl = definition.createWorkingTable();
        for (var detail : definition.details())
            tbl.addDetail(createItemTree(detail));
        return tbl;
    }

    //  ● Working packets
    /** Checks positional column mapping before any row data is applied. */
    private static void validateColumns(MemTable tbl, JsonDataTable packet) {
        if (packet == null || !tbl.name().equalsIgnoreCase(packet.name()) || packet.columns() == null
                || packet.columns().size() != tbl.columnCount() || packet.rows() == null)
            throw new IllegalStateException("Missing or incomplete table: " + tbl.name());
        for (int i = 0; i < tbl.columnCount(); i++) {
            var column = tbl.findColumn(i);
            var incoming = packet.columns().get(i);
            if (incoming == null || !column.name().equalsIgnoreCase(incoming.name())
                    || column.type() != DataModuleRemClient.columnType(incoming))
                throw new IllegalStateException("Unexpected column at index " + i + " in " + tbl.name() + ".");
        }
    }
    /** Indexes all tables exactly once, including empty details. */
    private Map<String, JsonDataTable> index(JsonDataModule packet) {
        var result = new TreeMap<String, JsonDataTable>(String.CASE_INSENSITIVE_ORDER);
        if (!moduleName.equalsIgnoreCase(packet.name()) || !itemTable.name().equalsIgnoreCase(packet.itemTableName())
                || packet.tables() == null || packet.tables().size() != itemTable.getTreeAsFlatList().size())
            throw new IllegalStateException("Unexpected item tree for " + moduleName + ".");
        for (var table : packet.tables()) {
            if (table == null || Strings.isBlank(table.name()) || result.put(table.name(), table) != null)
                throw new IllegalStateException("Missing or duplicate packet table.");
        }
        return result;
    }
    /** Validates every table and row before replacing the contents of the bound tables. */
    private void loadItem(JsonDataModule packet) {
        var incoming = index(packet);
        var tables = itemTable.getTreeAsFlatList();
        for (var tbl : tables) {
            var data = incoming.get(tbl.name());
            validateColumns(tbl, data);
            try (var tblValidation = tbl.clone()) {
                data.rowsTo(tblValidation);
                if (tbl == itemTable && tblValidation.rowCount() != 1)
                    throw new IllegalStateException("Expected one item row.");
            }
        }
        itemTable.beginDataLoad();
        try {
            itemTable.clearAll();
            for (var tbl : tables)
                incoming.get(tbl.name()).rowsTo(tbl);
        } finally {
            itemTable.endDataLoad();
        }
        itemPacket = packet;
        changedRow = null;
        changedField = null;
    }
    /** Preserves the server metadata while replacing the rows and pending deletions. */
    private JsonDataModule buildWorkingPacket(boolean empty) {
        if (empty) {
            var packet = new JsonDataModule();
            packet.setName(moduleName);
            packet.setItemTableName(itemTable.name());
            packet.setState(DataMode.Insert.value());
            for (var tbl : itemTable.getTreeAsFlatList()) {
                var schema = new JsonDataTable(tbl);
                schema.rows().clear();
                schema.deleted().clear();
                packet.tables().add(schema);
            }
            return packet;
        }
        if (itemPacket == null)
            throw new IllegalStateException("An active item is required.");
        var packet = Json.deserialize(Json.serialize(itemPacket), JsonDataModule.class);
        var outgoing = index(packet);
        for (var tbl : itemTable.getTreeAsFlatList()) {
            var working = new JsonDataTable(tbl);
            var target = outgoing.get(tbl.name());
            target.setRows(working.rows());
            target.setDeleted(working.deleted());
        }
        return packet;
    }
    /** Requires exactly one server-prepared row for the requested table. */
    private static void checkDefaults(MemTable tbl, JsonDataTable packet) {
        validateColumns(tbl, packet);
        if (packet.rows().size() != 1 || packet.deleted() != null && !packet.deleted().isEmpty())
            throw new IllegalStateException("Expected one new row for " + tbl.name() + ".");
    }

    //  ● Document edits
    /** Tracks direct edits before any derived column changes in the same event. */
    private void workingTableChanged(DataTableEvent event) {
        if (itemTable.isLoadingData())
            return;
        switch (event.kind()) {
            case RowAdded, RowRemoved, RowsCleared, ChangesRejected, BatchModified -> editVersion++;
            case ColumnChanged -> {
                editVersion++;
                if (event.columnChanges().isEmpty())
                    return;
                var row = event.row();
                String field = event.columnChanges().getFirst().column().name();
                if (moduleName.equalsIgnoreCase("StockCount") && row.state() != DataRowState.Detached) {
                    // A single row edit can include the stock key after other fields.
                    if (event.tbl() == itemTable && changed(event, "WarehouseId")) {
                        field = "WarehouseId";
                        for (var line : getTable("StockCountLine").rows())
                            invalidateCountSnapshot(line);
                    } else if (event.tbl().name().equalsIgnoreCase("StockCountLine") && changed(event, "ProductId")) {
                        field = "ProductId";
                        invalidateCountSnapshot(row);
                    }
                }
                changedRow = row;
                changedField = field;
            }
            default -> { }
        }
    }
    /** Finds the stock key in both single-column and compound row edits. */
    private static boolean changed(DataTableEvent event, String field) {
        return event.columnChanges().stream().anyMatch(change -> field.equalsIgnoreCase(change.column().name()));
    }
    /** Forces the server to reload balances for a different product or warehouse. */
    private static void invalidateCountSnapshot(DataRow line) {
        if (line.state() == DataRowState.Deleted || line.isNull("UnitOfMeasureId"))
            return;
        line.set("UnitOfMeasureId", null);
        line.set("SystemQuantity", BigDecimal.ZERO);
        line.set("UnitCost", BigDecimal.ZERO);
        line.set("DifferenceQuantity", BigDecimal.ZERO);
        line.set("DifferenceCostAmount", BigDecimal.ZERO);
    }

    //  ● Construction
    /** Builds the item tree using the session definitions without opening a local database. */
    RemoteFormDataModule(DataModuleRemClient client, ModuleDef definition) {
        this.client = Objects.requireNonNull(client);
        moduleName = definition.name();
        listTable = new MemTable(moduleName);
        itemTable = createItemTree(definition.table());
        itemTable.setDetailsActive(true);
        for (var tbl : itemTable.getTreeAsFlatList())
            tbl.addTableListener(this::workingTableChanged);
    }

    //  ● Documents
    /** Applies a preview only while the same unchanged item is still in the active editor. */
    CompletionStage<Void> calculateAsync(BooleanSupplier canApply) {
        var packet = buildWorkingPacket(false);
        var original = itemPacket;
        long version = editVersion;
        var tbl = changedRow == null || changedRow.state() == DataRowState.Deleted
                || changedRow.state() == DataRowState.Detached ? null : (MemTable) changedRow.table();
        String key = tbl == null ? null : Objects.toString(changedRow.get(tbl.keyField()), null);
        return client.calculateAsync(packet, tbl == null ? null : tbl.name(), tbl == null ? null : changedField, key)
                .thenAcceptAsync(result -> {
                    if (editVersion == version && itemPacket == original && canApply.getAsBoolean())
                        loadItem(result);
                }, Platform::runLater);
    }
    /** Posts the saved document identified by the caller. */
    CompletionStage<String> postAsync(String id) {
        return client.postAsync(id);
    }
    /** Requests a draft for another document form. */
    CompletionStage<JsonDataModule> transformAsync(String id, String target) {
        return client.transformAsync(id, target);
    }
    /** Supplies a transformed document for the next insert only. */
    void setInitialDraft(JsonDataModule packet) {
        initialDraft = packet;
    }

    //  ● Form creation
    /** Makes the source available to the host only after its lookup choices are ready. */
    public static CompletionStage<IDataModule> createAsync(DataModuleRemClient client, ModuleDef definition) {
        var source = new RemoteFormDataModule(client, definition);
        return source.loadLookupsAsync(definition).thenApply(ignored -> source);
    }

    //  ● References
    /** Loads field choices in declaration order before opening the form. */
    CompletionStage<Void> loadLookupsAsync(ModuleDef definition) {
        CompletionStage<Void> pending = CompletableFuture.completedFuture(null);
        for (var table : definition.getTables()) {
            for (var field : table.fields()) {
                if (field.isLookup())
                    pending = pending.thenCompose(ignored -> reloadLookupAsync(field).thenAccept(source -> { }));
            }
        }
        return pending;
    }
    /** Returns the choices associated with this session field. */
    @Override
    public LookupSource getLookup(FieldDef field) {
        return Objects.requireNonNull(lookups.get(field), "Lookup has not been loaded.");
    }
    /** Keeps the previous choices if the request fails. */
    @Override
    public CompletionStage<LookupSource> reloadLookupAsync(FieldDef field) {
        return client.loadLookupAsync(field).thenApplyAsync(source -> {
            lookups.put(field, source);
            return source;
        }, Platform::runLater);
    }
    /** Searches using the caller's reference context. */
    @Override
    public CompletionStage<LocatorResult> searchLocatorAsync(FieldDef field, LocatorRequest request) {
        return client.searchLocatorAsync(field, request);
    }
    /** Loads the saved item's remote FactBoxes. */
    @Override
    public CompletionStage<List<JsonItemFactBox>> loadFactBoxesAsync(Object rowId) {
        return client.loadFactBoxesAsync(rowId.toString());
    }

    //  ● List
    /** Keeps editable filters local to this form. */
    @Override
    public SqlFilterDefs getListFilterDefinitions(SelectDef select) {
        var result = new SqlFilterDefs();
        for (var filter : select.filterDefs())
            result.add((SqlFilterDef) filter.clone());
        return result;
    }
    /** Validates the entire result before replacing the bound list. */
    @Override
    public CompletionStage<Integer> listSelectAsync(SelectDef select, SqlFilterDefs filters) {
        var active = new JsonSelectFilters();
        if (filters != null) {
            for (var filter : filters) {
                var value = new JsonSelectFilter();
                value.setSelectName(select.name());
                value.setName(filter.name());
                value.setBoolOp(filter.boolOp().name());
                value.setConditionOp(filter.conditionOp().name());
                value.setValue(filter.value());
                value.setValue2(filter.value2());
                active.add(value);
            }
        }
        return client.listAsync(select.name(), active).thenApplyAsync(packet -> {
            try (var tblIncoming = new DataTable()) {
                DataModuleRemClient.buildPacketColumns(tblIncoming, packet);
                packet.rowsTo(tblIncoming);
                tblIncoming.setName(moduleName);
                listTable.assign(tblIncoming);
                listTable.updateCurrentRow();
                return listTable.rowCount();
            }
        }, Platform::runLater);
    }

    //  ● Items
    /** Prepares an empty insert packet without discarding unsaved changes. */
    @Override
    public CompletionStage<Void> insertAsync() {
        if (hasChanges())
            return CompletableFuture.failedFuture(new IllegalStateException("The current item has unsaved changes."));
        if (initialDraft != null) {
            loadItem(initialDraft);
            initialDraft = null;
            return CompletableFuture.completedFuture(null);
        }
        var packet = buildWorkingPacket(true);
        return client.getRowDefaultsAsync(itemTable.name(), null, packet).thenAcceptAsync(prepared -> {
            checkDefaults(itemTable, prepared);
            index(packet).get(itemTable.name()).setRows(prepared.rows());
            loadItem(packet);
        }, Platform::runLater);
    }
    /** Applies defaults only to the same parent and leaves local key generation and inheritance intact. */
    @Override
    public CompletionStage<DataRow> addDetailAsync(MemTable tbl) {
        var master = tbl.master();
        if (master == null || master.currentRow() == null || !itemTable.getTreeAsFlatList().contains(tbl))
            return CompletableFuture.failedFuture(new IllegalStateException("Select the parent row before adding a detail."));
        var parent = master.currentRow();
        Object key = parent.get(master.keyField());
        if (key == null)
            return CompletableFuture.failedFuture(new IllegalStateException("The selected parent has no ID."));
        return client.getRowDefaultsAsync(tbl.name(), key.toString(), buildWorkingPacket(false)).thenApplyAsync(packet -> {
            if (tbl.master() != master || master.currentRow() != parent
                    || parent.state() == DataRowState.Deleted || parent.state() == DataRowState.Detached
                    || !Objects.equals(key, parent.get(master.keyField())))
                throw new IllegalStateException("The selected parent changed while loading detail defaults.");
            checkDefaults(tbl, packet);
            try (var tblDefaults = tbl.clone()) {
                packet.rowsTo(tblDefaults);
                var source = tblDefaults.rows().getFirst();
                var row = tbl.newRow();
                for (var column : tblDefaults.columns()) {
                    String name = column.name();
                    Object value = source.get(name);
                    if (value != null && !name.equalsIgnoreCase(tbl.keyField()) && Strings.isBlank(column.expression())
                            && tbl.detailFields().stream().noneMatch(name::equalsIgnoreCase))
                        row.set(name, value);
                }
                return tbl.addRow(row);
            }
        }, Platform::runLater);
    }
    /** Deletes through the server using its version policy. */
    @Override
    public CompletionStage<Void> deleteAsync(Object rowId) {
        return client.deleteAsync(rowId.toString());
    }
    /** Sends the caller's original row version for optimistic concurrency. */
    @Override
    public CompletionStage<Void> deleteAsync(Object rowId, String expectedRowVersion) {
        if (Strings.isBlank(expectedRowVersion))
            return CompletableFuture.failedFuture(new IllegalArgumentException("A row version is required."));
        return client.deleteAsync(rowId.toString(), expectedRowVersion);
    }
    /** Opens the requested saved item. */
    @Override
    public CompletionStage<Void> editAsync(Object rowId) {
        return client.editAsync(rowId.toString()).thenAcceptAsync(this::loadItem, Platform::runLater);
    }
    /** Refreshes the item and its assigned ID only after a successful commit. */
    @Override
    public CompletionStage<Void> commitAsync() {
        return client.commitAsync(buildWorkingPacket(false)).thenAcceptAsync(response -> {
            if (Boolean.FALSE.equals(response.get("IsSuccess")))
                throw new RemoteCommitException(Objects.toString(response.get("ErrorText"), "The API could not save the item."));
            loadItem(DataModuleRemClient.readPacket(response, "DataModule", JsonDataModule.class));
            lastCommittedId = itemTable.currentRow().get(itemTable.keyField());
        }, Platform::runLater);
    }
    /** Includes changes to every detail level. */
    @Override
    public boolean hasChanges() {
        return itemTable.hasChangesAll();
    }
    /** Reverts the local item tree. */
    @Override
    public void cancel() {
        editVersion++;
        changedRow = null;
        changedField = null;
        itemTable.rejectChangesAll();
    }

    //  ● Properties
    /** Returns the stable list table. */
    @Override
    public MemTable listTable() {
        return listTable;
    }
    /** Returns the stable root table. */
    @Override
    public MemTable itemTable() {
        return itemTable;
    }
    /** Returns the ID from the last successful commit. */
    @Override
    public Object lastCommittedId() {
        return lastCommittedId;
    }
}
