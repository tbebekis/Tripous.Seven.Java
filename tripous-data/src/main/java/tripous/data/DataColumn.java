/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/** Describes the schema of a typed column. */
public final class DataColumn<T> {
    private final Map<String, Object> extendedProperties = new LinkedHashMap<>();
    private String name = "";
    private Class<T> type;
    private String caption;
    private T defaultValue;
    private int maxLength = -1;
    private boolean unique;
    private boolean readOnly;
    private boolean registered;
    private DataTable tbl;

    //  ● Private methods
    /** Prevents schema edits once the column has been used in a table. */
    private void requireConfigurable() {
        if (registered) {
            throw new IllegalStateException("Column schema is fixed after registration");
        }
    }
    /** Validates the length limit for the configured type. */
    private static void validateMaxLength(Class<?> type, int maxLength) {
        if (maxLength < -1 || (maxLength >= 0 && type != String.class)) {
            throw new IllegalArgumentException("A maximum length can only be set on a text column");
        }
    }
    /** Validates the length of a text value. */
    private void validateLength(Object value, int maxLength) {
        if (maxLength >= 0 && value instanceof String text && text.length() > maxLength) {
            throw new IllegalArgumentException("Value exceeds the maximum length for column: " + name);
        }
    }

    //  ● Construction
    /** Creates a column whose name and type must be set before registration. */
    public DataColumn() {
    }
    /** Creates a named column with the specified type. */
    public DataColumn(String name, Class<T> type) {
        this(name, type, null, null, -1);
    }
    /** Creates a typed column with a custom caption. */
    public DataColumn(String name, Class<T> type, String caption) {
        this(name, type, caption, null, -1);
    }
    /** Creates and configures a typed column. */
    public DataColumn(String name, Class<T> type, String caption, T defaultValue, int maxLength) {
        setName(name);
        setType(type);
        setCaption(caption);
        setMaxLength(maxLength);
        setDefaultValue(defaultValue);
    }

    //  ● Schema
    /** Returns live metadata. Schema copies have a separate map with the same values. */
    public Map<String, Object> extendedProperties() {
        return extendedProperties;
    }
    /** Returns the column name. */
    public String name() {
        return name;
    }
    /** Sets the name before the column is registered. */
    public void setName(String name) {
        requireConfigurable();
        Objects.requireNonNull(name, "name");
        if (name.isBlank()) {
            throw new IllegalArgumentException("A column needs a name");
        }
        this.name = name;
    }
    /** Returns the value type, or null before it has been configured. */
    public Class<T> type() {
        return type;
    }
    /** Sets the value type before the column is registered. */
    public void setType(Class<T> type) {
        requireConfigurable();
        Objects.requireNonNull(type, "type");
        if (type.isPrimitive()) {
            throw new IllegalArgumentException("A column needs a reference type");
        }
        validateMaxLength(type, maxLength);
        type.cast(defaultValue);
        this.type = type;
    }
    /** Returns the maximum text length, or -1 for no limit. */
    public int maxLength() {
        return maxLength;
    }
    /** Sets the text length limit before the column is registered. */
    public void setMaxLength(int maxLength) {
        requireConfigurable();
        validateMaxLength(type, maxLength);
        validateLength(defaultValue, maxLength);
        this.maxLength = maxLength;
    }
    /** Reports whether active rows must have distinct values in this column. */
    public boolean unique() {
        return unique;
    }
    /** Sets the uniqueness requirement before the column is registered. */
    public void setUnique(boolean unique) {
        requireConfigurable();
        this.unique = unique;
    }
    /** Reports whether edits are blocked once a row is added to its table. Defaults to false. */
    public boolean readOnly() {
        return readOnly;
    }
    /** Changes edit protection at any time. Initial values, loading and rejection remain available. */
    public void setReadOnly(boolean readOnly) {
        this.readOnly = readOnly;
    }

    //  ● Caption and defaults
    /** Returns the caption, falling back to the column name. */
    public String caption() {
        return Objects.requireNonNullElse(caption, name);
    }
    /** Sets the caption. Null restores the column name as the caption. */
    public void setCaption(String caption) {
        this.caption = caption;
    }
    /** Returns the default value used for new empty rows. */
    public T defaultValue() {
        return defaultValue;
    }
    /** Sets the default value for future new empty rows. */
    public void setDefaultValue(T defaultValue) {
        this.defaultValue = defaultValue == null ? null : validateValue(defaultValue);
    }

    //  ● Table registration
    /** Returns the owning table, or null when the column stands alone. */
    public DataTable table() {
        return tbl;
    }
    /** Requires a complete schema before using the column in a table. */
    void validateSchema() {
        if (name.isBlank() || type == null) {
            throw new IllegalStateException("Set the column name and type before adding it to a table");
        }
    }
    /** Freezes the schema properties used to store and locate row values. */
    void register(DataTable owner) {
        if (tbl != null) {
            throw new IllegalArgumentException("Column already belongs to a table");
        }
        tbl = owner;
        registered = true;
    }
    /** Clears ownership when the column leaves a table. */
    void unregister() {
        tbl = null;
    }
    /** Copies the column settings for a separate table. */
    DataColumn<T> copy() {
        DataColumn<T> col = new DataColumn<>(name, type, caption, defaultValue, maxLength);
        col.setUnique(unique);
        col.setReadOnly(readOnly);
        col.extendedProperties.putAll(extendedProperties);
        return col;
    }

    //  ● Value validation
    /** Checks whether the value fits this column's type and text length. */
    T validateValue(Object value) {
        if (type == null) {
            throw new IllegalStateException("Set the column type before assigning a value");
        }
        T checkedValue = type.cast(value);
        if (tbl == null || !tbl.defersDataConstraints()) {
            checkValueLength(checkedValue);
        }
        return checkedValue;
    }
    /** Enforces the configured length against a stored value. */
    void checkValueLength(Object value) {
        validateLength(value, maxLength);
    }
}
