/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.remoteops;

import tripous.data.DataColumn;
import tripous.data.DataRegistry;
import tripous.data.DataTable;
import tripous.data.JsonDataTable;
import tripous.data.LookupItem;

import java.math.BigDecimal;
import java.sql.SQLException;
import java.util.List;
import java.util.Objects;

/** Provides the choices declared by a module's lookup field. */
@RemoteOperationName("Lookup.GetList")
public class LookupGetList extends ReferenceRemoteOperation {
    //  ● Key types
    /** Infers a key type from the first non-null choice when the field does not specify an integer width. */
    private static Class<?> inferType(List<LookupItem> items) {
        for (var item : items) {
            if (item.value() != null) {
                return item.value().getClass();
            }
        }
        return String.class;
    }
    /** Fits database and enum keys to the declared column without truncating large integers. */
    private static Object convertKey(Object value, Class<?> type) {
        if (value == null || type.isInstance(value)) {
            return value;
        }
        if (type == Integer.class || type == Long.class) {
            if (value instanceof Boolean flag) {
                value = flag ? 1 : 0;
            }
            var number = new BigDecimal(value.toString().strip());
            if (type == Integer.class) {
                return number.intValueExact();
            }
            return number.longValueExact();
        }
        return type == String.class ? value.toString() : value;
    }

    //  ● Construction
    /** Creates a lookup handler. */
    public LookupGetList() {
    }

    //  ● Execution
    /** Returns Id and Name columns with all choices in the Unchanged state. */
    @Override
    public RemoteResponse execute(RemoteRequest request) throws SQLException {
        var field = getReference(request).field();
        var definition = DataRegistry.lookups().find(field.lookupSource());
        if (definition == null) {
            throw new IllegalArgumentException("The reference field has no registered lookup.");
        }
        var items = definition.create().getList();
        Class<?> keyType = switch (field.dataType()) {
            case Integer, Boolean -> Integer.class;
            case Int64 -> Long.class;
            default -> inferType(items);
        };
        try (var tbl = new DataTable()) {
            tbl.setName(definition.name());
            tbl.addColumn(new DataColumn<>("Id", keyType));
            tbl.addColumn(new DataColumn<>("Name", String.class));
            for (var item : items) {
                tbl.addRow(convertKey(item.value(), keyType), Objects.toString(item.displayText(), ""));
            }
            tbl.acceptChanges();
            var response = new RemoteResponse();
            response.setResult("Table", new JsonDataTable(tbl));
            return response;
        }
    }
}
