/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

import java.util.Objects;

/** Describes a table or view column as declared by the database. */
public class DbMetaColumn extends DbMetaObject {
    private String dataType = "";
    private String dataSubType = "";
    private boolean isNullable;
    private int sizeInChars;
    private int sizeInBytes;
    private int precision;
    private int scale;
    private String defaultValue = "";
    private String expression = "";
    private boolean isIdentity;
    private boolean isComputed;
    private int ordinalPosition;

    //  ● Construction
    /** Creates an empty column description. */
    public DbMetaColumn() {
    }

    //  ● Properties
    /** Returns the native data type. */
    public String dataType() {
        return dataType;
    }
    /** Sets the native data type. */
    public void setDataType(String dataType) {
        this.dataType = Objects.requireNonNullElse(dataType, "");
    }
    /** Returns the native subtype. */
    public String dataSubType() {
        return dataSubType;
    }
    /** Sets the native subtype. */
    public void setDataSubType(String dataSubType) {
        this.dataSubType = Objects.requireNonNullElse(dataSubType, "");
    }
    /** Returns whether the column accepts nulls. */
    public boolean isNullable() {
        return isNullable;
    }
    /** Sets whether the column accepts nulls. */
    public void setIsNullable(boolean isNullable) {
        this.isNullable = isNullable;
    }
    /** Returns the size in characters. */
    public int sizeInChars() {
        return sizeInChars;
    }
    /** Sets the size in characters. */
    public void setSizeInChars(int sizeInChars) {
        this.sizeInChars = sizeInChars;
    }
    /** Returns the size in bytes. */
    public int sizeInBytes() {
        return sizeInBytes;
    }
    /** Sets the size in bytes. */
    public void setSizeInBytes(int sizeInBytes) {
        this.sizeInBytes = sizeInBytes;
    }
    /** Returns the numeric precision. */
    public int precision() {
        return precision;
    }
    /** Sets the numeric precision. */
    public void setPrecision(int precision) {
        this.precision = precision;
    }
    /** Returns the numeric scale. */
    public int scale() {
        return scale;
    }
    /** Sets the numeric scale. */
    public void setScale(int scale) {
        this.scale = scale;
    }
    /** Returns the default SQL expression. */
    public String defaultValue() {
        return defaultValue;
    }
    /** Sets the default SQL expression. */
    public void setDefaultValue(String defaultValue) {
        this.defaultValue = Objects.requireNonNullElse(defaultValue, "");
    }
    /** Returns the computed column expression. */
    public String expression() {
        return expression;
    }
    /** Sets the computed column expression. */
    public void setExpression(String expression) {
        this.expression = Objects.requireNonNullElse(expression, "");
    }
    /** Returns whether the database generates identity values. */
    public boolean isIdentity() {
        return isIdentity;
    }
    /** Sets whether the database generates identity values. */
    public void setIsIdentity(boolean isIdentity) {
        this.isIdentity = isIdentity;
    }
    /** Returns whether the column is computed. */
    public boolean isComputed() {
        return isComputed;
    }
    /** Sets whether the column is computed. */
    public void setIsComputed(boolean isComputed) {
        this.isComputed = isComputed;
    }
    /** Returns the column position reported by the database. */
    public int ordinalPosition() {
        return ordinalPosition;
    }
    /** Sets the column position reported by the database. */
    public void setOrdinalPosition(int ordinalPosition) {
        this.ordinalPosition = ordinalPosition;
    }
    /** Returns the display text derived from the current metadata. */
    @Override
    public String displayText() {
        return name() + " " + dataType + (isNullable ? " NULL" : " NOT NULL");
    }
}
