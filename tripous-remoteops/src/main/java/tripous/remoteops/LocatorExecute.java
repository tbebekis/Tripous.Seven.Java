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

    //  ● Execution
    /** Builds a server-owned context and copies the result table before releasing it. */
    @Override
    public RemoteResponse execute(RemoteRequest request) throws SQLException {
        var locator = getLocator(request);
        var definition = locator.definition();
        var context = new LocatorContext(definition.name());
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
