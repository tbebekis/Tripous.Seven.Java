/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package minicrm.remapp;

import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;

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

    //  ● Construction
    /** Builds the item tree using the session definitions without opening a local database. */
    RemoteFormDataModule(DataModuleRemClient client, ModuleDef definition) {
        this.client = Objects.requireNonNull(client);
        moduleName = definition.name();
        listTable = new MemTable(moduleName);
        itemTable = createItemTree(definition.table());
        itemTable.setDetailsActive(true);
    }
    /** Attaches each declared detail to its parent. */
    private static MemTable createItemTree(TableDef definition) {
        var table = definition.createWorkingTable();
        for (var detail : definition.details())
            table.addDetail(createItemTree(detail));
        return table;
    }

    //  ● Working packets
    /** Checks positional column mapping before any row data is applied. */
    private static void validateColumns(MemTable table, JsonDataTable packet) {
        if (packet == null || !table.name().equalsIgnoreCase(packet.name()) || packet.columns() == null
                || packet.columns().size() != table.columnCount() || packet.rows() == null)
            throw new IllegalStateException("Missing or incomplete table: " + table.name());
        for (int i = 0; i < table.columnCount(); i++) {
            var column = table.findColumn(i);
            var incoming = packet.columns().get(i);
            if (incoming == null || !column.name().equalsIgnoreCase(incoming.name())
                    || column.type() != DataModuleRemClient.columnType(incoming))
                throw new IllegalStateException("Unexpected column at index " + i + " in " + table.name() + ".");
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
        for (var table : tables) {
            var data = incoming.get(table.name());
            validateColumns(table, data);
            try (var validation = table.clone()) {
                data.rowsTo(validation);
                if (table == itemTable && validation.rowCount() != 1)
                    throw new IllegalStateException("Expected one item row.");
            }
        }
        itemTable.beginDataLoad();
        try {
            itemTable.clearAll();
            for (var table : tables)
                incoming.get(table.name()).rowsTo(table);
        } finally {
            itemTable.endDataLoad();
        }
        itemPacket = packet;
    }
    /** Preserves the server metadata while replacing the rows and pending deletions. */
    private JsonDataModule buildWorkingPacket(boolean empty) {
        if (empty) {
            var packet = new JsonDataModule();
            packet.setName(moduleName);
            packet.setItemTableName(itemTable.name());
            packet.setState(DataMode.Insert.value());
            for (var table : itemTable.getTreeAsFlatList()) {
                var schema = new JsonDataTable(table);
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
        for (var table : itemTable.getTreeAsFlatList()) {
            var working = new JsonDataTable(table);
            var target = outgoing.get(table.name());
            target.setRows(working.rows());
            target.setDeleted(working.deleted());
        }
        return packet;
    }
    /** Requires exactly one server-prepared row for the requested table. */
    private static void checkDefaults(MemTable table, JsonDataTable packet) {
        validateColumns(table, packet);
        if (packet.rows().size() != 1 || packet.deleted() != null && !packet.deleted().isEmpty())
            throw new IllegalStateException("Expected one new row for " + table.name() + ".");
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
            try (var incoming = new DataTable()) {
                DataModuleRemClient.buildPacketColumns(incoming, packet);
                packet.rowsTo(incoming);
                incoming.setName(moduleName);
                listTable.assign(incoming);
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
        var packet = buildWorkingPacket(true);
        return client.getRowDefaultsAsync(itemTable.name(), null, packet).thenAcceptAsync(prepared -> {
            checkDefaults(itemTable, prepared);
            index(packet).get(itemTable.name()).setRows(prepared.rows());
            loadItem(packet);
        }, Platform::runLater);
    }
    /** Applies defaults only to the same parent and leaves local key generation and inheritance intact. */
    @Override
    public CompletionStage<DataRow> addDetailAsync(MemTable table) {
        var master = table.master();
        if (master == null || master.currentRow() == null || !itemTable.getTreeAsFlatList().contains(table))
            return CompletableFuture.failedFuture(new IllegalStateException("Select the parent row before adding a detail."));
        var parent = master.currentRow();
        Object key = parent.get(master.keyField());
        if (key == null)
            return CompletableFuture.failedFuture(new IllegalStateException("The selected parent has no ID."));
        return client.getRowDefaultsAsync(table.name(), key.toString(), buildWorkingPacket(false)).thenApplyAsync(packet -> {
            if (table.master() != master || master.currentRow() != parent
                    || parent.state() == DataRowState.Deleted || parent.state() == DataRowState.Detached
                    || !Objects.equals(key, parent.get(master.keyField())))
                throw new IllegalStateException("The selected parent changed while loading detail defaults.");
            checkDefaults(table, packet);
            try (var defaults = table.clone()) {
                packet.rowsTo(defaults);
                var source = defaults.rows().getFirst();
                var row = table.newRow();
                for (var column : defaults.columns()) {
                    String name = column.name();
                    Object value = source.get(name);
                    if (value != null && !name.equalsIgnoreCase(table.keyField()) && Strings.isBlank(column.expression())
                            && table.detailFields().stream().noneMatch(name::equalsIgnoreCase))
                        row.set(name, value);
                }
                return table.addRow(row);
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
            DataModuleRemClient.checkResponse(response, "The API could not save the item.");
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
