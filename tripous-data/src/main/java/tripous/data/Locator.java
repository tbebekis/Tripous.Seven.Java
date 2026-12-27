/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

import java.sql.SQLException;
import java.util.List;
import java.util.Objects;
import java.util.StringJoiner;

/** Resolves keys and literal search terms against a declared table or query. */
public class Locator {
    private static final String connectionName = "ConnectionName";
    private static final String filterName = "TripousLocatorValue";

    //  ● Search parameters
    /** Makes SQL wildcard characters literal inside a contains pattern. */
    private static String pattern(String term, DbServerType type) {
        String text = term.replace("!", "!!").replace("%", "!%").replace("_", "!_");
        if (type == DbServerType.MsSql) {
            text = text.replace("[", "![");
        }
        return "%" + text + "%";
    }
    /** Prevents a source parameter from silently receiving a search key or pattern. */
    private static List<SqlParamRef> checkBindings(String sql, DbServerType type) {
        var refs = SqlParamScanner.scan(sql, SqlProvider.GlobalPrefix, type);
        for (var ref : refs) {
            if (filterName.equalsIgnoreCase(ref.name()) || connectionName.equalsIgnoreCase(ref.name())) {
                throw new IllegalArgumentException("Reserved locator parameter: " + ref.name());
            }
        }
        return refs;
    }
    /** Copies source bindings without modifying the caller's context. */
    private static SqlParams parameters(LocatorContext context) {
        var params = new SqlParams();
        context.params().forEach((name, value) -> {
            if (filterName.equalsIgnoreCase(name)) {
                throw new IllegalArgumentException("Reserved locator parameter: " + name);
            }
            if (!connectionName.equalsIgnoreCase(name)) {
                params.add(name, value);
            }
        });
        return params;
    }

    //  ● Construction
    /** Creates the default engine for TypeStore. */
    public Locator() {
    }

    //  ● Query construction
    /** Resolves the named connection or falls back to the configured default. */
    protected SqlStore createStore(LocatorContext context) {
        Object value = context.params().get(connectionName);
        return value instanceof String name && !name.isBlank()
                ? SqlStores.createSqlStore(name) : SqlStores.createDefaultSqlStore();
    }
    /** Projects the key and result fields and requests one extra row to detect overflow. */
    protected String getSql(LocatorDef definition, SqlStore store, List<String> searchFields,
                            String filterParameter, boolean byKey) {
        var fields = definition.getResultFields();
        if (fields.stream().noneMatch(definition.keyField()::equalsIgnoreCase)) {
            fields.addFirst(definition.keyField());
        }
        fields.forEach(DataTableDef::validateIdentifier);
        String source = definition.source().strip();
        String order = definition.orderBy() == null || definition.orderBy().isBlank()
                ? "" : " ORDER BY " + definition.orderBy();
        String prefix = "";
        var type = store.serverType();
        var refs = checkBindings(source, type);
        for (var parameter : definition.parameters()) {
            if (refs.stream().noneMatch(ref -> ref.name().equalsIgnoreCase(parameter.name()))) {
                throw new IllegalArgumentException("Unused locator source parameter: " + parameter.name());
            }
        }
        checkBindings(order, type);
        int start = SqlTextScanner.outerSelectStart(source, type);
        if (start >= 0) {
            // SQL Server requires the WITH clause outside the derived table.
            prefix = source.substring(0, start);
            String query = SqlTextScanner.prepareForAppend(source.substring(start), type);
            if (type == DbServerType.MsSql) {
                var parts = SqlTextScanner.extractOrderBy(query, type);
                query = parts.sql();
                if (order.isEmpty()) {
                    order = parts.orderBy();
                }
            }
            source = "(" + query + ") LocatorSource";
        }
        var sql = new StringBuilder(prefix).append("SELECT ").append(String.join(", ", fields))
                .append(" FROM ").append(source);
        if (byKey) {
            sql.append(" WHERE ").append(definition.keyField()).append(" = :").append(filterParameter);
        } else if (!searchFields.isEmpty()) {
            var conditions = new StringJoiner(" OR ");
            for (String field : searchFields) {
                DataTableDef.validateIdentifier(field);
                conditions.add(field + " LIKE :" + filterParameter + " ESCAPE '!'");
            }
            sql.append(" WHERE ").append(conditions);
        }
        sql.append(order);
        return store.applyRowLimit(sql.toString(), Math.addExact(definition.maximumResultCount(), 1));
    }

    //  ● Execution
    /** Executes a validated definition. The caller owns the returned result. */
    public LocatorResult execute(LocatorDef definition, LocatorRequest request) throws SQLException {
        Objects.requireNonNull(definition, "definition");
        Objects.requireNonNull(request, "request");
        request = request.bind(definition);
        if (request == null) {
            return new LocatorResult(LocatorResultStatus.NoResult, null);
        }
        boolean byKey = request.keyValue() != null;
        String term = request.searchTerm() == null ? "" : request.searchTerm().strip();
        List<String> fields = List.of();
        if (!byKey && !term.isEmpty()) {
            if (term.length() < definition.minimumSearchLength()) {
                return new LocatorResult(LocatorResultStatus.InvalidRequest,
                        "Enter at least " + definition.minimumSearchLength() + " characters.");
            }
            String field = request.searchField();
            fields = definition.getSearchFields(request.isMultiRow()).stream()
                    .filter(name -> definition.fields().get(name).dataType() == DataFieldType.String)
                    .filter(name -> field == null || field.isBlank() || name.equalsIgnoreCase(field))
                    .toList();
            if (fields.isEmpty()) {
                return new LocatorResult(LocatorResultStatus.InvalidRequest, "A searchable text field is required.");
            }
        }
        var store = createStore(request.context());
        var params = parameters(request.context());
        String sql = getSql(definition, store, fields, filterName, byKey);
        if (byKey) {
            params.add(filterName, request.keyValue());
        } else if (!fields.isEmpty()) {
            params.add(filterName, pattern(term, store.serverType()));
        }
        var tbl = new MemTable(definition.name());
        boolean transferred = false;
        try {
            int count = store.selectTo(tbl, sql, params);
            if (count > definition.maximumResultCount()) {
                return new LocatorResult(LocatorResultStatus.TooManyResults,
                        "Too many results. Enter a more specific search term.");
            }
            var result = new LocatorResult();
            result.setStatus(switch (count) {
                case 0 -> LocatorResultStatus.NoResult;
                case 1 -> LocatorResultStatus.SingleResult;
                default -> LocatorResultStatus.MultipleResults;
            });
            result.setTable(tbl);
            transferred = true;
            return result;
        } finally {
            if (!transferred) {
                tbl.close();
            }
        }
    }
}
