/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/** Logical field types shared with C# table definitions. JSON uses the constant names. */
public enum DataFieldType {
    None(0, null),
    String(1, String.class),
    Integer(2, Integer.class),
    Double(4, Double.class),
    Decimal(8, BigDecimal.class),
    /** Decimal with explicit precision and scale. */
    Decimal_(16, BigDecimal.class),
    Date(32, LocalDate.class),
    DateTime(64, LocalDateTime.class),
    /** Tripous stores false as zero and true as any nonzero integer. Null remains null. */
    Boolean(128, Integer.class),
    Blob(256, byte[].class),
    TextBlob(512, String.class),
    Int64(1024, Long.class);

    private final int value;
    private final Class<?> javaType;

    //  ● Construction
    /** Associates the stable C# code and the Java storage class with this type. */
    DataFieldType(int value, Class<?> javaType) {
        this.value = value;
        this.javaType = javaType;
    }

    //  ● Classification
    /** Returns the stable code independently of declaration order. */
    public int value() {
        return value;
    }
    /** Returns whether the field stores a date with or without time. */
    public boolean isDateTime() {
        return this == Date || this == DateTime;
    }
    /** Returns whether the logical type is a 32-bit or 64-bit integer. */
    public boolean isInteger() {
        return this == Integer || this == Int64;
    }
    /** Includes both floating-point and decimal types, as in C# FieldDef. */
    public boolean isFloat() {
        return this == Double || this == Decimal || this == Decimal_;
    }
    /** Returns whether the logical type represents a number. */
    public boolean isNumeric() {
        return isInteger() || isFloat();
    }
    /** Returns whether the field stores a binary or text blob. */
    public boolean isBlob() {
        return this == Blob || this == TextBlob;
    }

    //  ● Java types
    /** Returns the storage class or null for None. */
    public Class<?> getJavaType() {
        return javaType;
    }
    /** Infers a default logical type from a Java class, returning None for unknown types. */
    public static DataFieldType getDataFieldType(Class<?> type) {
        if (type == String.class || type == char.class || type == Character.class) {
            return String;
        }
        if (type == boolean.class || type == Boolean.class) {
            return Boolean;
        }
        if (type == byte.class || type == Byte.class || type == short.class || type == Short.class
                || type == int.class || type == Integer.class) {
            return Integer;
        }
        if (type == long.class || type == Long.class) {
            return Int64;
        }
        if (type == float.class || type == Float.class || type == double.class || type == Double.class) {
            return Double;
        }
        if (type == BigDecimal.class) {
            return Decimal;
        }
        if (type == LocalDate.class) {
            return Date;
        }
        if (type == LocalDateTime.class) {
            return DateTime;
        }
        return type == byte[].class ? Blob : None;
    }
}
