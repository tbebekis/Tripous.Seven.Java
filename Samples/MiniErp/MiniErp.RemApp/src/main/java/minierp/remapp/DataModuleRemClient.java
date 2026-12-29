/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package minierp.remapp;

import java.sql.SQLException;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.CompletionStage;

import tripous.Json;
import tripous.data.*;
import tripous.desktop.fx.IRegistryItemFinder;
import tripous.remoteops.LocatorExecute;
import tripous.remoteops.RemoteClientType;
import tripous.remoteops.RemoteRequest;

/** Exchanges packets for one desktop module using the signed-in session's definitions. */
public final class DataModuleRemClient {
    private final WebApiClient api;
    private final String moduleName;
    private final IRegistryItemFinder registryFinder;

    //  ● Packets
    /** Assigns a separate correlation ID to each operation. */
    private RemoteRequest createRequest(String operation) {
        var request = new RemoteRequest();
        request.setId(UUID.randomUUID().toString());
        request.setOperationName(operation);
        request.setClientType(RemoteClientType.Desktop);
        request.setParam("ModuleName", moduleName);
        return request;
    }
    /** Identifies a reference by the declaring table and field. */
    private RemoteRequest createReferenceRequest(String operation, FieldDef field) {
        var request = createRequest(operation);
        request.setParam("TableName", field.tableDef().name());
        request.setParam("ReferenceField", field.name());
        return request;
    }
    /** Keeps business errors distinct from missing result packets. */
    static void checkResponse(Map<String, Object> response, String fallback) {
        if (!Boolean.TRUE.equals(response.get("IsSuccess")))
            throw new IllegalStateException(Objects.toString(response.get("ErrorText"), fallback));
    }
    /** Restores a typed Tripous packet from the flat operation response. */
    static <T> T readPacket(Map<String, Object> response, String name, Class<T> type) {
        checkResponse(response, "The remote operation failed.");
        Object value = response.get(name);
        if (value == null)
            throw new IllegalStateException("The API response did not contain " + name + ".");
        return Json.deserialize(Json.serialize(value), type);
    }
    /** Resolves the wire type independently of the declaration order of the enum. */
    static Class<?> columnType(JsonDataColumn column) {
        for (var type : DataFieldType.values()) {
            if (type.value() == column.dataType() && type.getJavaType() != null)
                return type.getJavaType();
        }
        throw new IllegalStateException("Unsupported column: " + column.name() + ".");
    }
    /** Builds a list or reference schema in the server's column order. */
    public static void buildPacketColumns(DataTable tblTarget, JsonDataTable packet) {
        if (packet.columns() == null || packet.columns().isEmpty() || packet.rows() == null)
            throw new IllegalStateException("The API returned an incomplete table.");
        for (var column : packet.columns())
            tblTarget.addColumn(new DataColumn<>(column.name(), columnType(column)));
    }

    //  ● Construction
    /** Associates the HTTP session with the module and its reference definitions. */
    public DataModuleRemClient(WebApiClient api, String moduleName, IRegistryItemFinder registryFinder) {
        this.api = Objects.requireNonNull(api);
        this.moduleName = Objects.requireNonNull(moduleName);
        this.registryFinder = Objects.requireNonNull(registryFinder);
    }

    //  ● Items
    /** Requests the default list without filters. */
    public CompletionStage<JsonDataTable> listAsync() {
        return listAsync(null, null);
    }
    /** Requests one named SELECT and its active filters. */
    public CompletionStage<JsonDataTable> listAsync(String selectName, JsonSelectFilters filters) {
        var request = createRequest("DataModule.SelectList");
        if (selectName != null && !selectName.isEmpty())
            request.setParam("SelectName", selectName);
        if (filters != null && !filters.isEmpty())
            request.setParam("Filters", filters);
        return api.executeAsync(request).thenApply(result -> readPacket(result, "Table", JsonDataTable.class));
    }
    /** Deletes an item with no caller-supplied version. */
    public CompletionStage<Void> deleteAsync(String id) {
        return deleteAsync(id, null);
    }
    /** Includes the original row version when supplied. */
    public CompletionStage<Void> deleteAsync(String id, String expectedRowVersion) {
        var request = createRequest("DataModule.Delete");
        request.setParam("Id", id);
        if (expectedRowVersion != null)
            request.setParam("ExpectedRowVersion", expectedRowVersion);
        return api.executeAsync(request).thenAccept(result -> checkResponse(result, "The API could not delete the item."));
    }
    /** Loads the saved item and all its details. */
    public CompletionStage<JsonDataModule> editAsync(String id) {
        var request = createRequest("DataModule.Edit");
        request.setParam("Id", id);
        return api.executeAsync(request).thenApply(result -> readPacket(result, "DataModule", JsonDataModule.class));
    }
    /** Requests server defaults in the context of the current unsaved tree. */
    public CompletionStage<JsonDataTable> getRowDefaultsAsync(String tableName, String parentId, JsonDataModule packet) {
        var request = createRequest("DataModule.GetRowDefaults");
        request.setParam("TableName", tableName);
        if (parentId != null)
            request.setParam("ParentId", parentId);
        request.setParam("DataModule", packet);
        return api.executeAsync(request).thenApply(result -> readPacket(result, "Table", JsonDataTable.class));
    }
    /** Returns the complete commit response including the saved item and result ID. */
    public CompletionStage<Map<String, Object>> commitAsync(JsonDataModule packet) {
        var request = createRequest("DataModule.Commit");
        request.setParam("DataModule", packet);
        return api.executeAsync(request);
    }

    //  ● References
    /** Fills the live choices directly so no client database query is needed. */
    public CompletionStage<LookupSource> loadLookupAsync(FieldDef field) {
        var definition = Objects.requireNonNull(registryFinder.findLookup(field.lookupSource()),
                "Lookup not found: " + field.lookupSource());
        return api.executeAsync(createReferenceRequest("Lookup.GetList", field)).thenApply(response -> {
            var packet = readPacket(response, "Table", JsonDataTable.class);
            var source = new LookupSource();
            source.initialize(definition);
            source.clearList();
            try (var tblChoices = new DataTable()) {
                buildPacketColumns(tblChoices, packet);
                packet.rowsTo(tblChoices);
                var items = source.getList();
                for (var row : tblChoices.rows()) {
                    Object key = row.get("Id");
                    items.add(new LookupItem(key, (String) row.get("Name"), key == null));
                }
            } catch (SQLException failure) {
                throw new IllegalStateException("Could not populate the remote lookup.", failure);
            }
            return source;
        });
    }
    /** Sends the declared locator parameters and returns a caller-owned result. */
    public CompletionStage<LocatorResult> searchLocatorAsync(FieldDef field, LocatorRequest search) {
        var request = createReferenceRequest("Locator.Execute", field);
        LocatorExecute.setSearchParams(request, search);
        return api.executeAsync(request).thenApply(response -> {
            checkResponse(response, "The API could not search the locator.");
            var result = new LocatorResult();
            result.setStatus(LocatorResultStatus.valueOf((String) response.get("Status")));
            result.setMessage((String) response.get("Message"));
            if (response.get("Table") != null) {
                var packet = readPacket(response, "Table", JsonDataTable.class);
                var tblMatches = new MemTable(packet.name());
                try {
                    buildPacketColumns(tblMatches, packet);
                    packet.rowsTo(tblMatches);
                    result.setTable(tblMatches);
                } catch (RuntimeException failure) {
                    tblMatches.close();
                    throw failure;
                }
            }
            return result;
        });
    }
    /** Reads the FactBoxes of a saved item. */
    public CompletionStage<List<JsonItemFactBox>> loadFactBoxesAsync(String id) {
        var request = createRequest("DataModule.GetFactBoxes");
        request.setParam("Id", id);
        return api.executeAsync(request).thenApply(response ->
                Arrays.asList(readPacket(response, "FactBoxes", JsonItemFactBox[].class)));
    }

    //  ● Documents
    /** Requests a preview using the last edited cell when one is available. */
    CompletionStage<JsonDataModule> calculateAsync(JsonDataModule packet, String tableName, String fieldName, String rowKey) {
        var request = createRequest("Document.Calculate");
        request.setParam("DataModule", packet);
        request.setParam("TableName", tableName);
        request.setParam("FieldName", fieldName);
        request.setParam("RowKey", rowKey);
        return api.executeAsync(request).thenApply(result -> readPacket(result, "DataModule", JsonDataModule.class));
    }
    /** Posts a saved document and returns its assigned code. */
    CompletionStage<String> postAsync(String id) {
        var request = createRequest("Document.Post");
        request.setParam("Id", id);
        return api.executeAsync(request).thenApply(result -> readPacket(result, "Code", String.class));
    }
    /** Builds an unsaved draft for the target module. */
    CompletionStage<JsonDataModule> transformAsync(String id, String target) {
        var request = createRequest("Document.Transform");
        request.setParam("Id", id);
        request.setParam("TargetModuleName", target);
        return api.executeAsync(request).thenApply(result -> readPacket(result, "DataModule", JsonDataModule.class));
    }
}
