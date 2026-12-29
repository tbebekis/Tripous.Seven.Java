/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package minierp.remapp;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletionStage;

import tripous.data.DataTable;
import tripous.data.JsonDataTable;
import tripous.data.JsonSelectFilters;
import tripous.remoteops.RemoteClientType;
import tripous.remoteops.RemoteRequest;

/** Loads dashboard and select view results for the current desktop session. */
public final class RemoteReadModels {
    private static final String SELECT_VIEW = "SelectView.Execute";

    //  ● Requests
    /** Sends the same named filters and operators collected by the desktop view. */
    private static CompletionStage<List<DataTable>> loadAsync(WebApiClient api, String operation, String viewName,
                                                              JsonSelectFilters filters) {
        var request = new RemoteRequest();
        request.setId(UUID.randomUUID().toString());
        request.setClientType(RemoteClientType.Desktop);
        request.setOperationName(operation);
        request.setParam("ViewName", viewName);
        request.setParam("Filters", filters);
        return api.executeAsync(request).thenApply(result -> readTables(result, operation.equals(SELECT_VIEW)));
    }

    //  ● Construction
    /** Prevents construction of this stateless loader. */
    private RemoteReadModels() {
    }

    //  ● Results
    /** Restores ordered, typed tables and releases partial results if any packet fails. */
    static List<DataTable> readTables(Map<String, Object> response, boolean single) {
        var packets = DataModuleRemClient.readPacket(response, "Tables", JsonDataTable[].class);
        if (packets.length == 0 || single && packets.length != 1)
            throw new IllegalStateException("Unexpected number of result tables: " + packets.length + ".");
        var tables = new ArrayList<DataTable>(packets.length);
        try {
            for (var packet : packets) {
                if (packet == null || packet.name() == null || packet.name().isBlank())
                    throw new IllegalStateException("The API returned an unnamed result table.");
                var tbl = new DataTable();
                tables.add(tbl);
                tbl.setName(packet.name());
                DataModuleRemClient.buildPacketColumns(tbl, packet);
                for (var column : packet.columns())
                    tbl.findColumn(column.name()).setCaption(column.title());
                packet.rowsTo(tbl);
            }
            return List.copyOf(tables);
        } catch (RuntimeException failure) {
            tables.forEach(DataTable::close);
            throw failure;
        }
    }
    /** Transfers ownership of the dashboard tables to the caller in display order. */
    public static CompletionStage<List<DataTable>> dashboardAsync(WebApiClient api) {
        return loadAsync(api, "Dashboard.Load", null, null);
    }
    /** Transfers ownership of the view's single result table to the caller. */
    public static CompletionStage<DataTable> selectViewAsync(WebApiClient api, String name, JsonSelectFilters filters) {
        return loadAsync(api, SELECT_VIEW, name, filters).thenApply(List::getFirst);
    }
}
