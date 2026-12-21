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
import tripous.JsonProperty;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;

/** Describes a database table and produces a portable CREATE TABLE statement. */
public class DataTableDef extends BaseDef {
    private final List<DataFieldDef> fields = new ArrayList<>();
    private final List<UniqueConstraintDef> uniqueConstraints = new ArrayList<>();

    //  ● Private methods
    /** Returns whether the optional constraint name or reference is present. */
    private static boolean hasText(String value) {
        return value != null && !value.isBlank();
    }
    /** Uses the first six SHA-256 bytes of the invariant uppercase name, as in C# Tripous. */
    private static String nameDigest(String name) {
        var upper = new StringBuilder(name.length());
        // Simple casing avoids multi-character expansions and preserves the invariant dotless i.
        name.codePoints().forEach(ch -> upper.appendCodePoint(ch == 'ı' ? ch : Character.toUpperCase(ch)));
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(upper.toString().getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().withUpperCase().formatHex(digest, 0, 6);
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 is unavailable.", ex);
        }
    }
    /** Limits generated names only, preserving short ASCII names verbatim. */
    private String constraintName(String explicit, String prefix, String suffix) {
        if (hasText(explicit)) {
            return explicit;
        }
        int limit = DbConfig.generatedIdentifierMaxLength();
        if (limit < 14) {
            throw new IllegalStateException("Generated identifier length must be at least 14 characters.");
        }
        String full = prefix + "_" + name() + "_" + suffix;
        if (full.length() <= limit && full.chars().allMatch(ch -> ch <= 127)) {
            return full;
        }
        String digest = nameDigest(full);
        int length = Math.min(full.length(), limit - digest.length() - 1);
        return full.substring(0, length).replaceAll("[^\\x00-\\x7F]", "_") + "_" + digest;
    }
    /** Resolves a field-level unique constraint name. */
    private String uniqueName(DataFieldDef field) {
        return constraintName(field.uniqueConstraintName(), "UQ", field.name());
    }
    /** Resolves a table-level unique constraint name. */
    private String uniqueName(UniqueConstraintDef constraint) {
        return constraintName(constraint.name(), "UQ", String.join("_", constraint.parsedFieldNames()));
    }
    /** Resolves a field-level foreign key constraint name. */
    private String foreignKeyName(DataFieldDef field) {
        return constraintName(field.foreignKeyConstraintName(), "FK", field.name());
    }
    /** Checks explicit and generated names in a single namespace. */
    private static void checkConstraintName(Set<String> names, String name) {
        validateIdentifier(name);
        if (!names.add(name)) {
            throw new IllegalStateException("Duplicate constraint name: " + name);
        }
    }

    //  ● Construction
    /** Creates an unnamed table with empty field and constraint lists. */
    public DataTableDef() {
    }

    //  ● Lookup tables
    /** Creates a lookup table with Id and a unique Name. */
    public static DataTableDef createLookup(String tableName) {
        return createLookup(tableName, false);
    }
    /** Creates a lookup table with an optional unique Code. */
    public static DataTableDef createLookup(String tableName, boolean withCode) {
        return createLookup(tableName, withCode, false);
    }
    /** Creates a lookup table using the current default key type. */
    public static DataTableDef createLookup(String tableName, boolean withCode, boolean withIsActive) {
        return createLookup(tableName, withCode, withIsActive, null);
    }
    /** Creates a lookup table and fixes its key type at construction time. */
    public static DataTableDef createLookup(String tableName, boolean withCode, boolean withIsActive,
            DataFieldType keyType) {
        validateIdentifier(tableName);
        var type = keyType == null ? DbConfig.defaultPrimaryKeyType() : keyType;
        if (type != DataFieldType.String && type != DataFieldType.Integer && type != DataFieldType.Int64) {
            throw new IllegalArgumentException("A lookup key must be String, Integer or Int64.");
        }
        var table = new DataTableDef();
        table.setName(tableName);
        table.addId().setDataType(type);
        if (withCode) {
            table.addString("Code", 40, true).setUnique();
        }
        table.addString("Name", 96, true).setUnique();
        if (withIsActive) {
            table.addBoolean("IsActive", true, "1");
        }
        return table;
    }

    //  ● Validation
    /** Validates one simple unquoted database identifier. */
    public static void validateIdentifier(String name) {
        SqlProvider.checkIdentifier(name);
    }
    /** Checks the table, its fields and all explicit and generated constraint names. */
    @Override
    public void checkDescriptor() {
        validateIdentifier(name());
        super.checkDescriptor();
        if (fields.isEmpty()) {
            throw new IllegalStateException("A table must contain at least one field.");
        }
        var fieldNames = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        var constraintNames = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        int primaryKeys = 0;
        for (var field : fields) {
            field.checkDescriptor();
            if (!fieldNames.add(field.name())) {
                throw new IllegalStateException("Duplicate field name: " + field.name());
            }
            if (field.isPrimaryKey() && ++primaryKeys > 1) {
                throw new IllegalStateException("A table cannot have multiple primary key fields.");
            }
            if (field.unique()) {
                checkConstraintName(constraintNames, uniqueName(field));
            }
            if (hasText(field.foreignKey())) {
                checkConstraintName(constraintNames, foreignKeyName(field));
            }
        }
        for (var constraint : uniqueConstraints) {
            constraint.checkDescriptor();
            for (String fieldName : constraint.parsedFieldNames()) {
                if (!fieldNames.contains(fieldName)) {
                    throw new IllegalStateException("Unique constraint field '" + fieldName
                            + "' was not found in table '" + name() + "'.");
                }
            }
            checkConstraintName(constraintNames, uniqueName(constraint));
        }
    }

    //  ● Copying
    /** Clones all children before replacing the contents of the existing lists. */
    @Override
    public void assign(IDef source) {
        Objects.requireNonNull(source, "source");
        if (source == this) {
            return;
        }
        if (!(source instanceof DataTableDef other)) {
            throw new IllegalArgumentException("The source must be a DataTableDef.");
        }
        var newFields = other.fields.stream().map(field -> (DataFieldDef) field.clone()).toList();
        var newConstraints = other.uniqueConstraints.stream().map(item -> (UniqueConstraintDef) item.clone()).toList();
        setName(other.assignedName);
        setTitleKey(other.assignedTitleKey);
        fields.clear();
        fields.addAll(newFields);
        uniqueConstraints.clear();
        uniqueConstraints.addAll(newConstraints);
        jsonLoaded();
    }

    //  ● SQL generation
    /** Returns columns, field and table unique constraints, then foreign keys in declaration order. */
    public String getDefText() {
        checkDescriptor();
        var definitions = new ArrayList<String>();
        for (var field : fields) {
            definitions.add(field.getDefText());
        }
        for (var field : fields) {
            if (field.unique()) {
                definitions.add("CONSTRAINT " + uniqueName(field) + " UNIQUE (" + field.name() + ")");
            }
        }
        for (var constraint : uniqueConstraints) {
            definitions.add(constraint.getDefText(uniqueName(constraint)));
        }
        for (var field : fields) {
            if (hasText(field.foreignKey())) {
                String[] parts = field.foreignKey().split("\\.");
                definitions.add("CONSTRAINT " + foreignKeyName(field) + " FOREIGN KEY (" + field.name()
                        + ") REFERENCES " + parts[0].strip() + " (" + parts[1].strip() + ")");
            }
        }
        return "CREATE TABLE " + name() + " (\n    " + String.join(",\n    ", definitions) + "\n)";
    }

    //  ● Fields
    /** Adds a field of the specified logical type. */
    public DataFieldDef addField(String fieldName, DataFieldType dataType) {
        return addField(fieldName, dataType, false);
    }
    /** Adds a field with explicit nullability. */
    public DataFieldDef addField(String fieldName, DataFieldType dataType, boolean required) {
        return addField(fieldName, dataType, required, null);
    }
    /** Adds a typed field with an optional trusted SQL default expression. */
    public DataFieldDef addField(String fieldName, DataFieldType dataType, boolean required, String defaultExpression) {
        var field = new DataFieldDef();
        field.setName(fieldName);
        field.setDataType(dataType).setRequired(required).setDefaultExpression(defaultExpression);
        fields.add(field);
        return field;
    }
    /** Adds the standard Id primary key. */
    public DataFieldDef addId() {
        return addId("Id");
    }
    /** Adds a primary key with the standard string length. */
    public DataFieldDef addId(String fieldName) {
        return addId(fieldName, 40);
    }
    /** Adds a primary key whose implicit type follows DbConfig. */
    public DataFieldDef addId(String fieldName, int length) {
        var field = new DataFieldDef();
        field.setName(fieldName);
        field.setIsPrimaryKey(true).setLength(length);
        fields.add(field);
        return field;
    }
    /** Adds a string field with the standard length. */
    public DataFieldDef addString(String fieldName) {
        return addString(fieldName, 96);
    }
    /** Adds a nullable string field. */
    public DataFieldDef addString(String fieldName, int length) {
        return addString(fieldName, length, false);
    }
    /** Adds a string field with explicit nullability. */
    public DataFieldDef addString(String fieldName, int length, boolean required) {
        return addString(fieldName, length, required, null);
    }
    /** Adds a string field with an optional SQL default. */
    public DataFieldDef addString(String fieldName, int length, boolean required, String defaultExpression) {
        return addField(fieldName, DataFieldType.String, required, defaultExpression).setLength(length);
    }
    /** Adds a nullable 32-bit integer field. */
    public DataFieldDef addInteger(String fieldName) {
        return addInteger(fieldName, false);
    }
    /** Adds a 32-bit integer field with explicit nullability. */
    public DataFieldDef addInteger(String fieldName, boolean required) {
        return addInteger(fieldName, required, null);
    }
    /** Adds a 32-bit integer field with an optional SQL default. */
    public DataFieldDef addInteger(String fieldName, boolean required, String defaultExpression) {
        return addField(fieldName, DataFieldType.Integer, required, defaultExpression);
    }
    /** Adds a nullable 64-bit integer field. */
    public DataFieldDef addInt64(String fieldName) {
        return addInt64(fieldName, false);
    }
    /** Adds a 64-bit integer field with explicit nullability. */
    public DataFieldDef addInt64(String fieldName, boolean required) {
        return addInt64(fieldName, required, null);
    }
    /** Adds a 64-bit integer field with an optional SQL default. */
    public DataFieldDef addInt64(String fieldName, boolean required, String defaultExpression) {
        return addField(fieldName, DataFieldType.Int64, required, defaultExpression);
    }
    /** Adds a nullable floating-point field. */
    public DataFieldDef addFloat(String fieldName) {
        return addFloat(fieldName, false);
    }
    /** Adds a floating-point field with explicit nullability. */
    public DataFieldDef addFloat(String fieldName, boolean required) {
        return addFloat(fieldName, required, null);
    }
    /** Adds a floating-point field with an optional SQL default. */
    public DataFieldDef addFloat(String fieldName, boolean required, String defaultExpression) {
        return addField(fieldName, DataFieldType.Double, required, defaultExpression);
    }
    /** Adds a decimal field with the standard precision and scale. */
    public DataFieldDef addDecimal(String fieldName) {
        return addDecimal(fieldName, "18, 4");
    }
    /** Adds a nullable decimal field. */
    public DataFieldDef addDecimal(String fieldName, String decimalPart) {
        return addDecimal(fieldName, decimalPart, false);
    }
    /** Adds a decimal field with explicit nullability. */
    public DataFieldDef addDecimal(String fieldName, String decimalPart, boolean required) {
        return addDecimal(fieldName, decimalPart, required, null);
    }
    /** Adds a decimal field with an optional SQL default. */
    public DataFieldDef addDecimal(String fieldName, String decimalPart, boolean required, String defaultExpression) {
        return addField(fieldName, DataFieldType.Decimal_, required, defaultExpression).setDecimalPart(decimalPart);
    }
    /** Adds a nullable date and time field. */
    public DataFieldDef addDateTime(String fieldName) {
        return addDateTime(fieldName, false);
    }
    /** Adds a date and time field with explicit nullability. */
    public DataFieldDef addDateTime(String fieldName, boolean required) {
        return addDateTime(fieldName, required, null);
    }
    /** Adds a date and time field with an optional SQL default. */
    public DataFieldDef addDateTime(String fieldName, boolean required, String defaultExpression) {
        return addField(fieldName, DataFieldType.DateTime, required, defaultExpression);
    }
    /** Adds a nullable date field. */
    public DataFieldDef addDate(String fieldName) {
        return addDate(fieldName, false);
    }
    /** Adds a date field with explicit nullability. */
    public DataFieldDef addDate(String fieldName, boolean required) {
        return addDate(fieldName, required, null);
    }
    /** Adds a date field with an optional SQL default. */
    public DataFieldDef addDate(String fieldName, boolean required, String defaultExpression) {
        return addField(fieldName, DataFieldType.Date, required, defaultExpression);
    }
    /** Adds a nullable boolean field. */
    public DataFieldDef addBoolean(String fieldName) {
        return addBoolean(fieldName, false);
    }
    /** Adds a boolean field with explicit nullability. */
    public DataFieldDef addBoolean(String fieldName, boolean required) {
        return addBoolean(fieldName, required, null);
    }
    /** Adds a boolean field with an optional SQL default. */
    public DataFieldDef addBoolean(String fieldName, boolean required, String defaultExpression) {
        return addField(fieldName, DataFieldType.Boolean, required, defaultExpression);
    }
    /** Adds a nullable binary field. */
    public DataFieldDef addBlob(String fieldName) {
        return addBlob(fieldName, false);
    }
    /** Adds a binary field with explicit nullability. */
    public DataFieldDef addBlob(String fieldName, boolean required) {
        return addField(fieldName, DataFieldType.Blob, required);
    }
    /** Adds a nullable large text field. */
    public DataFieldDef addTextBlob(String fieldName) {
        return addTextBlob(fieldName, false);
    }
    /** Adds a large text field with explicit nullability. */
    public DataFieldDef addTextBlob(String fieldName, boolean required) {
        return addField(fieldName, DataFieldType.TextBlob, required);
    }

    //  ● Unique constraints
    /** Adds a unique constraint with an automatically generated name. */
    public UniqueConstraintDef addUniqueConstraint(String fieldNames) {
        return addUniqueConstraint(fieldNames, "");
    }
    /** Adds a unique constraint for a comma-separated list of fields. */
    public UniqueConstraintDef addUniqueConstraint(String fieldNames, String constraintName) {
        var constraint = new UniqueConstraintDef();
        constraint.setName(constraintName);
        constraint.setFieldNames(fieldNames);
        uniqueConstraints.add(constraint);
        return constraint;
    }

    //  ● Properties
    /** Returns an empty name for unnamed tables. */
    @Override
    public String name() {
        return Objects.toString(assignedName, "");
    }
    /** Returns the mutable fields in declaration order. */
    @JsonProperty
    public List<DataFieldDef> fields() {
        return fields;
    }
    /** Returns the mutable table-level unique constraints. */
    @JsonProperty
    public List<UniqueConstraintDef> uniqueConstraints() {
        return uniqueConstraints;
    }
}
