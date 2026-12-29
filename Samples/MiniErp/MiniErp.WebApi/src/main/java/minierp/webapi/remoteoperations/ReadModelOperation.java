/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package minierp.webapi.remoteoperations;

import java.sql.SQLException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import minierp.lib.AppDashboard;
import tripous.data.DataColumnType;
import tripous.data.DataRegistry;
import tripous.data.DataTable;
import tripous.data.JsonDataTable;
import tripous.data.JsonSelectFilters;
import tripous.data.SelectDef;
import tripous.remoteops.*;

/** Supplies registered Mini ERP summaries and dashboard tables to authenticated clients. */
public final class ReadModelOperation extends RemoteOperation {
    public static final String SelectViewOperation = "SelectView.Execute";
    public static final String DashboardOperation = "Dashboard.Load";

    //  ● Registration
    /** Registers both names for the same handler. */
    public static void register() {
        RemoteOperations.register(SelectViewOperation, ReadModelOperation.class);
        RemoteOperations.register(DashboardOperation, ReadModelOperation.class);
    }

    //  ● Filters
    /** Accepts only text or null operands in the simple dictionary format. */
    private static Map<String, String> textFilters(Map<?, ?> input) {
        var values = new LinkedHashMap<String, String>();
        for (var entry : input.entrySet()) {
            if (!(entry.getKey() instanceof String name)
                    || entry.getValue() != null && !(entry.getValue() instanceof String))
                throw new IllegalArgumentException("Expected text values for named filters.");
            values.put(name, (String) entry.getValue());
        }
        return values;
    }

    //  ● Dashboard
    /** Supplies types for aggregate expressions when an empty SQLite result has no JDBC type. */
    private static List<JsonDataTable> dashboard() throws SQLException {
        var select = new SelectDef()
                .setColumnType("DocumentCount", DataColumnType.Integer)
                .setColumnType("TotalAmount", DataColumnType.Decimal)
                .setColumnType("StockValue", DataColumnType.Decimal)
                .setColumnType("Balance", DataColumnType.Decimal);
        var tables = new AppDashboard().load();
        try {
            return tables.stream().map(tbl -> new JsonDataTable(tbl, null, select)).toList();
        } finally {
            tables.forEach(DataTable::close);
        }
    }

    //  ● Construction
    /** Creates the handler for the requested read operation. */
    public ReadModelOperation() {
    }

    //  ● Execution
    /** Returns the dashboard in display order or a single table with the registered SELECT metadata. */
    @Override
    public RemoteResponse execute(RemoteRequest request) throws SQLException {
        var user = userContext() == null ? null : userContext().currentUser();
        if (user == null || !user.isActive())
            throw new SecurityException("An active session is required.");

        var result = new RemoteResponse();
        if (DashboardOperation.equalsIgnoreCase(request.operationName())) {
            result.setResult("Tables", dashboard());
            return result;
        }

        var definition = DataRegistry.selectViews().get(getStringParam(request, "ViewName"));
        var view = definition.create(userContext());
        var filters = request.findParam("Filters");
        try (var tbl = filters instanceof Map<?, ?> values
                ? view.execute(textFilters(values))
                : view.executeFiltered(JsonSelectFilters.from(filters))) {
            result.setResult("Tables", List.of(new JsonDataTable(tbl, null, definition.select())));
        }
        return result;
    }
}
