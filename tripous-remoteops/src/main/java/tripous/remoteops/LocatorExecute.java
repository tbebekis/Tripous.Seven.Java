/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.remoteops;

import tripous.data.JsonDataTable;
import tripous.data.LocatorContext;
import tripous.data.LocatorDef;
import tripous.data.LocatorRequest;
import tripous.data.Locators;

import java.sql.SQLException;
import java.util.Map;
import java.util.regex.Pattern;

/** Resolves a key or searches for candidates using the server's locator definition. */
@RemoteOperationName("Locator.Execute")
public class LocatorExecute extends LocatorRemoteOperation {
    //  ● Keys
    private static final Pattern integerKey = Pattern.compile("[+-]?[0-9]+");

    /** Restricts integer keys to the ASCII digits accepted by invariant .NET parsing. */
    private static String integerText(Object value) {
        String text = value.toString().strip();
        if (!integerKey.matcher(text).matches()) {
            throw new IllegalArgumentException("An integer locator key requires ASCII digits and an optional sign.");
        }
        return text;
    }
    /** Converts integral keys directly from their text to preserve width and reject overflow. */
    private static Object getKey(RemoteRequest request, LocatorDef definition) {
        Object value = request.findParam("KeyValue");
        if (value == null) {
            return null;
        }
        if (!(value instanceof String || value instanceof Number)) {
            throw new IllegalArgumentException("A locator key must be a string or number.");
        }
        return switch (definition.fields().get(definition.keyField()).dataType()) {
            case Integer -> Integer.valueOf(integerText(value));
            case Int64 -> Long.valueOf(integerText(value));
            case String -> value.toString();
            default -> value;
        };
    }

    //  ● Construction
    /** Creates a locator search handler. */
    public LocatorExecute() {
    }

    //  ● Client request
    /** Copies only search inputs, leaving module and field selection to the caller. */
    public static void setSearchParams(RemoteRequest request, LocatorRequest search) {
        request.setParam("KeyValue", search.keyValue());
        request.setParam("SearchTerm", search.searchTerm());
        request.setParam("SearchField", search.searchField());
        request.setParam("IsMultiRow", search.isMultiRow());
        request.setParam("Parameters", search.context().parameters());
    }

    //  ● Execution
    /** Builds a server-owned context and copies the result table before releasing it. */
    @Override
    public RemoteResponse execute(RemoteRequest request) throws SQLException {
        var locator = getLocator(request);
        var definition = locator.definition();
        var context = new LocatorContext(definition.name());
        Object inputs = request.findParam("Parameters");
        if (inputs != null) {
            if (!(inputs instanceof Map<?, ?> values)) {
                throw new IllegalArgumentException("Locator Parameters must be an object.");
            }
            for (var entry : values.entrySet()) {
                if (!(entry.getKey() instanceof String name) || !definition.parameters().containsName(name)
                        || context.params().containsKey(name)) {
                    throw new IllegalArgumentException("Unknown or duplicate locator parameter.");
                }
                context.params().put(name, entry.getValue());
            }
        }
        String connection = locator.module().connectionName();
        if (connection != null && !connection.isBlank()) {
            context.params().put("ConnectionName", connection);
        }
        String multiRow = getStringParam(request, "IsMultiRow");
        var search = new LocatorRequest();
        search.setContext(context);
        search.setKeyValue(getKey(request, definition));
        search.setSearchTerm(getStringParam(request, "SearchTerm"));
        search.setSearchField(getStringParam(request, "SearchField"));
        search.setMultiRow("true".equalsIgnoreCase(multiRow) || "1".equals(multiRow));
        try (var result = Locators.execute(definition, search)) {
            var response = new RemoteResponse();
            response.setResult("Status", result.status().name());
            response.setResult("Message", result.message());
            response.setResult("Count", result.count());
            response.setResult("WebForm", definition.webForm());
            response.setResult("Table", result.table() == null ? null : new JsonDataTable(result.table()));
            response.setResult("MapPlan", locator.plan());
            return response;
        }
    }
}
