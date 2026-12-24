/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.desktop.fx;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.Objects;

import tripous.data.DataColumn;
import tripous.data.DataRow;
import tripous.data.DataRowState;
import tripous.data.FieldDef;
import tripous.data.LookupSource;

/** Shares lookup storage conventions between item and grid bindings. */
final class LookupValues {
    //  ● Construction
    /** Prevents instantiation. */
    private LookupValues() {
    }

    //  ● Mapping
    /** Rechecks the original row after synchronous key change handlers have run. */
    static boolean retainsKey(DataRow row, DataColumn<?> col, Object key) {
        if (row == null || row.state() == DataRowState.Deleted || row.state() == DataRowState.Detached) {
            return false;
        }
        var actual = row.findColumn(col.name());
        return actual != null && actual.type() == col.type() && Objects.equals(row.get(actual), key);
    }
    /** Prefers the field's direct join alias, then the lookup table or definition name. */
    static String snapshotAlias(FieldDef field, LookupSource source) {
        if (field != null && field.tableDef() != null) {
            var join = field.tableDef().findJoinTableByMasterKeyField(field.name());
            if (join != null && join.alias() != null && !join.alias().isBlank()) {
                return join.alias();
            }
        }
        var def = source.lookupDef();
        return def.tableName() == null || def.tableName().isBlank() ? def.name() : def.tableName();
    }
    /** Converts text and numeric keys without rounding integral values. */
    static <T> T key(Class<T> type, Object value) {
        if (value == null || value instanceof String text && text.isBlank()) {
            return null;
        }
        if (type.isInstance(value)) {
            return type.cast(value);
        }
        if (type == String.class) {
            return type.cast(value.toString());
        }
        if (Number.class.isAssignableFrom(type)) {
            var number = new BigDecimal(value.toString().strip());
            if (type == Integer.class) {
                return type.cast(number.intValueExact());
            }
            if (type == Long.class) {
                return type.cast(number.longValueExact());
            }
            if (type == Short.class) {
                return type.cast(number.shortValueExact());
            }
            if (type == Byte.class) {
                return type.cast(number.byteValueExact());
            }
            if (type == BigInteger.class) {
                return type.cast(number.toBigIntegerExact());
            }
            if (type == BigDecimal.class) {
                return type.cast(number);
            }
        }
        throw new IllegalArgumentException("Incompatible lookup key for " + type.getName());
    }
}
