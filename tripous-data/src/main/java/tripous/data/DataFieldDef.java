/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

import tripous.BaseDef;
import tripous.IDef;
import tripous.JsonIgnore;
import tripous.JsonProperty;

import java.util.Objects;

/** Describes a table field and produces its portable SQL definition. */
public class DataFieldDef extends BaseDef {
    private DataFieldType assignedDataType;
    private int length;
    private String decimalPart = "18, 4";
    private boolean required;
    private boolean primaryKey;
    private String defaultExpression = "";
    private boolean unique;
    private String uniqueConstraintName = "";
    private String foreignKey = "";
    private String foreignKeyConstraintName = "";

    //  ● Private methods
    /** Returns whether an optional SQL fragment or identifier was supplied. */
    private static boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    //  ● Construction
    /** Creates an unnamed field with no explicit type. */
    public DataFieldDef() {
    }

    //  ● Validation
    /** Validates the field before SQL generation. */
    public void check() {
        checkDescriptor();
    }
    /** Checks the field and the identifiers of its active constraints. */
    @Override
    public void checkDescriptor() {
        SqlProvider.checkIdentifier(name());
        super.checkDescriptor();
        var type = dataType();
        if (type == DataFieldType.None) {
            throw new IllegalStateException("Field '" + name() + "' must have a data type.");
        }
        if (type == DataFieldType.String && length < 1) {
            throw new IllegalStateException("String field '" + name() + "' must have a positive length.");
        }
        if (primaryKey && type != DataFieldType.String && type != DataFieldType.Integer && type != DataFieldType.Int64) {
            throw new IllegalStateException("Primary key '" + name() + "' must use a string or integer field.");
        }
        if (unique && hasText(uniqueConstraintName)) {
            SqlProvider.checkIdentifier(uniqueConstraintName);
        }
        if (hasText(foreignKey)) {
            String[] parts = foreignKey.split("\\.", -1);
            if (parts.length != 2) {
                throw new IllegalStateException("A foreign key must specify Table.Field.");
            }
            SqlProvider.checkIdentifier(parts[0].strip());
            SqlProvider.checkIdentifier(parts[1].strip());
            if (hasText(foreignKeyConstraintName)) {
                SqlProvider.checkIdentifier(foreignKeyConstraintName);
            }
        }
    }

    //  ● Copying
    /** Copies the explicit field settings so an implicit key type continues to follow DbConfig. */
    @Override
    public void assign(IDef source) {
        Objects.requireNonNull(source, "source");
        if (source == this) {
            return;
        }
        if (!(source instanceof DataFieldDef other)) {
            throw new IllegalArgumentException("The source must be a DataFieldDef.");
        }
        setName(other.assignedName);
        setTitleKey(other.assignedTitleKey);
        assignedDataType = other.assignedDataType;
        length = other.length;
        decimalPart = other.decimalPart;
        required = other.required;
        primaryKey = other.primaryKey;
        defaultExpression = other.defaultExpression;
        unique = other.unique;
        uniqueConstraintName = other.uniqueConstraintName;
        foreignKey = other.foreignKey;
        foreignKeyConstraintName = other.foreignKeyConstraintName;
        jsonLoaded();
    }

    //  ● SQL generation
    /** Returns the complete portable column definition. */
    public String getDefText() {
        return getDefText(true);
    }
    /** Returns portable column SQL, optionally omitting the field name. */
    public String getDefText(boolean includeName) {
        check();
        String typeText = switch (dataType()) {
            case String -> SqlTypeTokens.CNVARCHAR + "(" + length + ")";
            case Integer -> "integer";
            case Int64 -> SqlTypeTokens.CINT64;
            case Double -> SqlTypeTokens.CFLOAT;
            case Decimal -> SqlTypeTokens.CDECIMAL;
            case Decimal_ -> SqlTypeTokens.CDECIMAL_ + "(" + Objects.toString(decimalPart, "") + ")";
            case Date -> SqlTypeTokens.CDATE;
            case DateTime -> SqlTypeTokens.CDATE_TIME;
            case Boolean -> SqlTypeTokens.CBOOL;
            case Blob -> SqlTypeTokens.CBLOB;
            case TextBlob -> SqlTypeTokens.CNBLOB_TEXT;
            case None -> throw new IllegalStateException("Invalid field type for " + name() + ".");
        };
        String defaultSql = hasText(defaultExpression) ? " DEFAULT " + defaultExpression : "";
        String nullability = required || primaryKey ? SqlTypeTokens.CNOT_NULL : SqlTypeTokens.CNULL;
        return (includeName ? name() + " " : "") + typeText + defaultSql + " " + nullability
                + (primaryKey ? " PRIMARY KEY" : "");
    }

    //  ● Field properties
    /** Returns an empty name for unnamed fields. */
    @Override
    public String name() {
        return Objects.toString(assignedName, "");
    }
    /** Resolves the configured default only for an untyped primary key. */
    @JsonIgnore
    public DataFieldType dataType() {
        return assignedDataType != null ? assignedDataType
                : primaryKey ? DbConfig.defaultPrimaryKeyType() : DataFieldType.None;
    }
    /** Sets the explicit type or clears it with null. */
    public DataFieldDef setDataType(DataFieldType value) {
        assignedDataType = value;
        return this;
    }
    /** Returns only the explicitly assigned type for JSON. */
    @JsonProperty("DataType")
    public DataFieldType jsonDataType() {
        return assignedDataType;
    }
    /** Restores the explicit type from JSON. */
    public void setJsonDataType(DataFieldType value) {
        assignedDataType = value;
    }
    /** Returns the maximum string length. */
    public int length() {
        return length;
    }
    /** Sets the maximum string length. */
    public DataFieldDef setLength(int value) {
        length = value;
        return this;
    }
    /** Returns the precision and scale for an explicit decimal. */
    public String decimalPart() {
        return decimalPart;
    }
    /** Sets the trusted SQL precision and scale fragment. */
    public DataFieldDef setDecimalPart(String value) {
        decimalPart = value;
        return this;
    }
    /** Returns the explicit required flag. */
    public boolean required() {
        return required;
    }
    /** Marks the field as required. */
    public DataFieldDef setRequired() {
        return setRequired(true);
    }
    /** Sets whether the field is required. */
    public DataFieldDef setRequired(boolean value) {
        required = value;
        return this;
    }
    /** Returns whether the field is a primary key. */
    public boolean isPrimaryKey() {
        return primaryKey;
    }
    /** Sets whether the field is a primary key. */
    public DataFieldDef setIsPrimaryKey(boolean value) {
        primaryKey = value;
        return this;
    }
    /** Returns the SQL default expression. */
    public String defaultExpression() {
        return defaultExpression;
    }
    /** Clears the SQL default expression. */
    public DataFieldDef setDefaultExpression() {
        return setDefaultExpression(null);
    }
    /** Sets the trusted SQL default expression verbatim. */
    public DataFieldDef setDefaultExpression(String value) {
        defaultExpression = value;
        return this;
    }

    //  ● Constraints
    /** Returns whether the field has a unique constraint. */
    public boolean unique() {
        return unique;
    }
    /** Marks the field as unique. */
    public DataFieldDef setUnique() {
        return setUnique(true);
    }
    /** Enables or disables uniqueness while retaining the constraint name. */
    public DataFieldDef setUnique(boolean value) {
        return setUnique(value, null);
    }
    /** Sets uniqueness and optionally supplies a constraint name. */
    public DataFieldDef setUnique(boolean value, String constraintName) {
        unique = value;
        if (hasText(constraintName)) {
            uniqueConstraintName = constraintName;
        }
        return this;
    }
    /** Returns the explicit unique constraint name. */
    public String uniqueConstraintName() {
        return uniqueConstraintName;
    }
    /** Sets the unique constraint name. */
    public DataFieldDef setUniqueConstraintName(String value) {
        uniqueConstraintName = value;
        return this;
    }
    /** Returns the referenced table and field. */
    public String foreignKey() {
        return foreignKey;
    }
    /** Sets the reference in Table.Field form. */
    public DataFieldDef setForeignKey(String value) {
        return setForeignKey(value, null);
    }
    /** Sets the reference and optionally supplies a constraint name. */
    public DataFieldDef setForeignKey(String value, String constraintName) {
        foreignKey = value;
        if (hasText(constraintName)) {
            foreignKeyConstraintName = constraintName;
        }
        return this;
    }
    /** Returns the explicit foreign key constraint name. */
    public String foreignKeyConstraintName() {
        return foreignKeyConstraintName;
    }
    /** Sets the foreign key constraint name. */
    public DataFieldDef setForeignKeyConstraintName(String value) {
        foreignKeyConstraintName = value;
        return this;
    }
}
