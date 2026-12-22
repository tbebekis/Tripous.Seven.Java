/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

import tripous.data.internal.expressions.DataExpression;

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
    private boolean allowDbNull = true;
    private boolean unique;
    private boolean readOnly;
    private DataExpression formula;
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
    /** Returns true only when the IsCheckBox extended property is Boolean.TRUE. */
    public boolean isCheckBox() {
        return Boolean.TRUE.equals(extendedProperties.get("IsCheckBox"));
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
        if (isComputed() && formula.resultType().getJavaType() != type) {
            throw new IllegalArgumentException("Column type does not match the expression result.");
        }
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
    /** Reports whether stored rows may contain null. Defaults to true. */
    public boolean allowDbNull() {
        return allowDbNull;
    }
    /** Checks current and restorable values before requiring a value, except during deferred loading. */
    public void setAllowDbNull(boolean allowDbNull) {
        if (this.allowDbNull && !allowDbNull && tbl != null && !tbl.defersDataConstraints()) {
            tbl.checkNoNulls(this);
        }
        this.allowDbNull = allowDbNull;
    }
    /** Reports whether active rows must have distinct values in this column. */
    public boolean unique() {
        return unique;
    }
    /** Sets the uniqueness requirement before the column is registered. */
    public void setUnique(boolean unique) {
        requireConfigurable();
        if (unique && isComputed()) {
            throw new IllegalArgumentException("A computed column cannot be unique: " + name);
        }
        this.unique = unique;
    }
    /** Reports whether edits are blocked once a row is added to its table. Defaults to false. */
    public boolean readOnly() {
        return readOnly;
    }
    /** Changes edit protection. A computed column must remain read-only. */
    public void setReadOnly(boolean readOnly) {
        if (!readOnly && isComputed()) {
            throw new ReadOnlyException(name);
        }
        this.readOnly = readOnly;
    }

    //  ● Expressions
    /** Returns the original formula or an empty string for an ordinary column. */
    public String expression() {
        return formula == null ? "" : formula.expression();
    }
    /** Reports whether an expression supplies this column's values. */
    public boolean isComputed() {
        return formula != null;
    }
    /**
     * Parses a formula and, when attached, recalculates existing row versions.
     * Null or blank text restores the default value and retains read-only protection.
     */
    public void setExpression(String expression) {
        setExpression(expression, DataFieldType.getDataFieldType(type));
    }
    /** Preserves the logical result type when Boolean and Integer share the same storage. */
    void setExpression(String expression, DataFieldType resultType) {
        DataExpression next = null;
        if (expression == null || expression.isBlank()) {
            if (!isComputed()) {
                return;
            }
        } else {
            if (unique) {
                throw new IllegalArgumentException("A unique column cannot be computed: " + name);
            }
            if (resultType == null || resultType == DataFieldType.None || resultType.getJavaType() != type) {
                throw new IllegalArgumentException("Unsupported expression result type for column: " + name);
            }
            if (isComputed() && formula.resultType() == resultType && expression.equals(formula.expression())) {
                return;
            }
            next = new DataExpression(expression, resultType);
        }
        if (tbl != null) {
            tbl.replaceExpression(this, next);
        }
        formula = next;
        if (next != null) {
            readOnly = true;
        }
        if (tbl != null) {
            tbl.changed();
        }
    }
    /** Returns the parsed definition for the table's private binding. */
    DataExpression formula() {
        return formula;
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
        register(owner, null);
    }
    /** Makes ownership provisional until schema initialization succeeds. */
    void register(DataTable owner, Runnable initialize) {
        if (tbl != null) {
            throw new IllegalArgumentException("Column already belongs to a table");
        }
        tbl = owner;
        try {
            if (initialize != null) {
                initialize.run();
            }
        } catch (RuntimeException | Error ex) {
            tbl = null;
            throw ex;
        }
        registered = true;
    }
    /** Clears ownership when the column leaves a table. */
    void unregister() {
        tbl = null;
    }
    /** Copies the definition without carrying any source table bindings into the new schema. */
    DataColumn<T> copy() {
        DataColumn<T> col = new DataColumn<>(name, type, caption, defaultValue, maxLength);
        col.setAllowDbNull(allowDbNull);
        col.setUnique(unique);
        col.setReadOnly(readOnly);
        if (formula != null) {
            col.formula = formula.unboundCopy();
        }
        col.extendedProperties.putAll(extendedProperties);
        return col;
    }

    //  ● Value validation
    /** Checks a stored or proposed value when nullability is enforced. */
    void checkNull(Object value) {
        if (!allowDbNull && value == null && (tbl == null || !tbl.defersDataConstraints())) {
            throw new NoNullAllowedException(name);
        }
    }
    /** Validates a final value, including nullability, before it becomes part of a row version. */
    T validateStoredValue(Object value) {
        checkNull(value);
        return validateValue(value);
    }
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
