/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

import org.junit.jupiter.api.Test;
import tripous.Json;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.EnumSet;

import static org.junit.jupiter.api.Assertions.*;

/** Verifies the Tripous field contract independently of JDBC result set conversion. */
class DataFieldTypeTest {
    //  ● Test data
    /** Builds a physical column with an optional numeric declaration. */
    private static DbMetaColumn column(String type, int precision, int scale) {
        var col = new DbMetaColumn();
        col.setName("Sample");
        col.setDataType(type);
        col.setPrecision(precision);
        col.setScale(scale);
        return col;
    }
    /** Checks native declarations that map to the same type. */
    private static void check(SqlProvider provider, DataFieldType expected, String... declarations) {
        for (String type : declarations) {
            assertEquals(expected, provider.getMetadataFieldType(column(type, 0, 0)), type);
        }
    }
    /** Verifies that an unsupported declaration identifies the affected column. */
    private static void reject(SqlProvider provider, DbMetaColumn col) {
        var error = assertThrows(UnsupportedOperationException.class, () -> provider.getMetadataFieldType(col));
        assertTrue(error.getMessage().contains(col.name()));
    }

    //  ● Field types
    /** Checks stable codes, names and logical categories. */
    @Test
    void contract() {
        var numeric = EnumSet.of(DataFieldType.Integer, DataFieldType.Int64, DataFieldType.Double,
                DataFieldType.Decimal, DataFieldType.Decimal_);
        var dates = EnumSet.of(DataFieldType.Date, DataFieldType.DateTime);
        var integers = EnumSet.of(DataFieldType.Integer, DataFieldType.Int64);
        var floats = EnumSet.of(DataFieldType.Double, DataFieldType.Decimal, DataFieldType.Decimal_);
        var blobs = EnumSet.of(DataFieldType.Blob, DataFieldType.TextBlob);
        String[] names = "None String Integer Double Decimal Decimal_ Date DateTime Boolean Blob TextBlob Int64".split(" ");
        assertEquals(names.length, DataFieldType.values().length);
        for (int i = 0; i < names.length; i++) {
            var type = DataFieldType.valueOf(names[i]);
            assertEquals(i == 0 ? 0 : 1 << (i - 1), type.value());
            assertEquals(integers.contains(type), type.isInteger(), type.name());
            assertEquals(floats.contains(type), type.isFloat(), type.name());
            assertEquals(blobs.contains(type), type.isBlob(), type.name());
            assertEquals(numeric.contains(type), type.isNumeric());
            assertEquals(dates.contains(type), type.isDateTime());
            assertEquals("\"" + names[i] + "\"", Json.serialize(type));
            assertEquals(type, Json.deserialize(Json.serialize(type), DataFieldType.class));
        }
    }
    /** Checks storage types and the default inference for shared representations. */
    @Test
    void javaTypes() {
        Class<?>[] classes = {null, String.class, Integer.class, Double.class, BigDecimal.class, BigDecimal.class,
                LocalDate.class, LocalDateTime.class, Integer.class, byte[].class, String.class, Long.class};
        for (var type : DataFieldType.values()) {
            assertSame(classes[type.ordinal()], type.getJavaType());
            var expected = switch (type) {
                case Boolean -> DataFieldType.Integer;
                case TextBlob -> DataFieldType.String;
                case Decimal_ -> DataFieldType.Decimal;
                default -> type;
            };
            assertEquals(expected, DataFieldType.getDataFieldType(type.getJavaType()));
        }
        for (var type : new Class<?>[]{byte.class, Byte.class, short.class, Short.class, int.class}) {
            assertEquals(DataFieldType.Integer, DataFieldType.getDataFieldType(type));
        }
        assertEquals(DataFieldType.Boolean, DataFieldType.getDataFieldType(Boolean.class));
        assertEquals(DataFieldType.Boolean, DataFieldType.getDataFieldType(boolean.class));
        assertEquals(DataFieldType.String, DataFieldType.getDataFieldType(char.class));
        assertEquals(DataFieldType.Int64, DataFieldType.getDataFieldType(long.class));
        assertEquals(DataFieldType.Double, DataFieldType.getDataFieldType(float.class));
        assertEquals(DataFieldType.None, DataFieldType.getDataFieldType(Object.class));
    }

    //  ● Native metadata
    /** Uses SQLite declaration precedence and requires a declared type. */
    @Test
    void sqlite() {
        var p = SqlProviders.sqlite();
        check(p, DataFieldType.Int64, "INTEGER", "int unsigned", "FLOATING POINT");
        check(p, DataFieldType.String, "TEXT", "CLOB", "varchar(80)");
        check(p, DataFieldType.Double, "real", "DOUBLE");
        check(p, DataFieldType.Blob, "BLOB");
        check(p, DataFieldType.Boolean, "BOOLEAN", "bool");
        check(p, DataFieldType.Date, "date");
        check(p, DataFieldType.DateTime, "datetime", "timestamp");
        check(p, DataFieldType.Decimal, "numeric(31,2)", "custom");
        reject(p, column(" ", 0, 0));
    }
    /** Uses PostgreSQL catalog names without imposing a precision limit on numeric. */
    @Test
    void postgreSql() {
        var p = SqlProviders.postgreSql();
        check(p, DataFieldType.Integer, "int2", "int4");
        check(p, DataFieldType.Int64, "int8");
        check(p, DataFieldType.TextBlob, "text");
        check(p, DataFieldType.Blob, "bytea");
        assertEquals(DataFieldType.Decimal, p.getMetadataFieldType(column("numeric", 38, 4)));
        reject(p, column("bool", 0, 0));
        reject(p, column("timestamptz", 0, 0));
    }
    /** Distinguishes Firebird blob subtypes. */
    @Test
    void firebird() {
        var p = SqlProviders.firebird();
        var col = column("BLOB", 0, 0);
        reject(p, col);
        col.setDataSubType("TEXT");
        assertEquals(DataFieldType.TextBlob, p.getMetadataFieldType(col));
        col.setDataSubType("BINARY");
        assertEquals(DataFieldType.Blob, p.getMetadataFieldType(col));
        check(p, DataFieldType.Int64, "INT64", "BIGINT");
        reject(p, column("BOOLEAN", 0, 0));
    }
    /** Checks MySQL display widths and unsigned ranges. */
    @Test
    void mySql() {
        var p = SqlProviders.mySql();
        check(p, DataFieldType.Integer, "tinyint(1)", "mediumint unsigned", "int");
        check(p, DataFieldType.Int64, " INT(10) UNSIGNED ", "bigint");
        check(p, DataFieldType.DateTime, "timestamp(6)");
        reject(p, column("bigint unsigned", 0, 0));
    }
    /** Distinguishes SQL Server large text and binary row versions. */
    @Test
    void msSql() {
        var p = SqlProviders.msSql();
        var col = column(" NVARCHAR ", 0, 0);
        assertEquals(DataFieldType.String, p.getMetadataFieldType(col));
        col.setSizeInChars(-1);
        assertEquals(DataFieldType.TextBlob, p.getMetadataFieldType(col));
        check(p, DataFieldType.Boolean, "bit");
        check(p, DataFieldType.Blob, "timestamp", "rowversion");
        reject(p, column("datetimeoffset", 0, 0));
    }
    /** Preserves the C# decimal precision ceiling for these three providers. */
    @Test
    void decimalPrecision() {
        for (var p : new SqlProvider[]{SqlProviders.msSql(), SqlProviders.mySql(), SqlProviders.firebird()}) {
            assertEquals(DataFieldType.Decimal, p.getMetadataFieldType(column("DECIMAL", 28, 4)));
            reject(p, column("DECIMAL", 29, 4));
        }
    }
    /** Checks Oracle precision boundaries and time preservation. */
    @Test
    void oracle() {
        var p = SqlProviders.oracle();
        assertEquals(DataFieldType.Integer, p.getMetadataFieldType(column("NUMBER", 9, 0)));
        assertEquals(DataFieldType.Int64, p.getMetadataFieldType(column("NUMBER", 10, 0)));
        assertEquals(DataFieldType.Int64, p.getMetadataFieldType(column("NUMBER", 19, 0)));
        assertEquals(DataFieldType.Decimal, p.getMetadataFieldType(column("NUMBER", 20, 0)));
        assertEquals(DataFieldType.Decimal, p.getMetadataFieldType(column("NUMBER", 28, 28)));
        reject(p, column("NUMBER", 0, 0));
        reject(p, column("NUMBER", 29, 0));
        reject(p, column("NUMBER", 9, -1));
        reject(p, column("NUMBER", 9, 29));
        check(p, DataFieldType.DateTime, "DATE", "TIMESTAMP(6)");
        reject(p, column("TIMESTAMP(6) WITH TIME ZONE", 0, 0));
    }
}
