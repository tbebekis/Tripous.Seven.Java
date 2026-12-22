/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

import tripous.JsonIgnore;
import tripous.JsonProperty;

import java.util.EnumSet;
import java.util.Objects;

/** Describes column storage, presentation and field metadata for a data packet. */
public class JsonDataColumn {
    private String alias = "";
    private String titleKey = "";
    private int decimals = -1;
    private int flags;
    private int columnType;
    private int dateTimeDisplayMode;
    private String displayFormat = "";
    private String editFormat = "";
    private int displayWidth;
    private String lookupSource = "";
    private String locator = "";
    private String snapshotOf = "";
    private String group = "General";
    private String toolTip = "";
    private String name;
    private String title;
    private int dataType;
    private Object defaultValue;
    private int maxLength = -1;
    private boolean isNullable = true;
    private boolean unique;
    private String expression;

    //  ● Column types
    /** Uses a SELECT hint only while the driver has not supplied a concrete type. */
    private static DataFieldType resolveType(DataColumn<?> col, FieldDef field, EnumSet<DataColumnType> hints) {
        if (field != null) {
            return field.isBoolean() ? DataFieldType.Boolean : field.dataType();
        }
        Class<?> type = col.type();
        if (type == Object.class && col.extendedProperties().get(SqlTableLoader.inferredTypeKey) instanceof Class<?> inferred) {
            type = inferred;
            if (type == Object.class && hints != null && hints.size() == 1) {
                return switch (hints.iterator().next()) {
                    case Text, Memo -> DataFieldType.String;
                    case Boolean -> DataFieldType.Boolean;
                    case Integer -> DataFieldType.Int64;
                    case Decimal, Currency -> DataFieldType.Decimal;
                    case Date -> DataFieldType.Date;
                    case DateTime -> DataFieldType.DateTime;
                    default -> throw unsupported(col);
                };
            }
        }
        var result = DataFieldType.getDataFieldType(type);
        if (result == DataFieldType.None) {
            throw unsupported(col);
        }
        return result;
    }
    /** Identifies an unresolved column without assigning an arbitrary storage type. */
    private static IllegalArgumentException unsupported(DataColumn<?> col) {
        return new IllegalArgumentException("Unsupported type " + col.type() + " for column '" + col.name() + "'.");
    }
    /** Resolves presentation independently of the storage type. */
    private static int presentation(DataFieldType type, FieldDef field) {
        if (type == DataFieldType.Boolean) {
            return DataColumnType.Boolean.value();
        }
        if (field != null && (field.isImage() || field.isImagePath())) {
            return DataColumnType.Image.value();
        }
        if (field != null && (field.isMemo() || field.isLargeMemo())) {
            return DataColumnType.Memo.value();
        }
        return switch (type) {
            case TextBlob -> DataColumnType.Memo.value();
            case String -> DataColumnType.Text.value();
            case Integer, Int64 -> DataColumnType.Integer.value();
            case Double, Decimal, Decimal_ -> DataColumnType.Decimal.value();
            case Date -> DataColumnType.Date.value();
            case DateTime -> DataColumnType.DateTime.value();
            default -> 0;
        };
    }

    //  ● Construction
    /** Creates an empty packet for JSON input. */
    public JsonDataColumn() {
    }
    /** Copies a standalone column including its default. */
    public JsonDataColumn(DataColumn<?> col) {
        this(col, null);
    }
    /** Adds field metadata and includes the declared default. */
    public JsonDataColumn(DataColumn<?> col, FieldDef field) {
        this(col, field, true);
    }
    /** Allows projected columns to omit their source defaults. */
    public JsonDataColumn(DataColumn<?> col, FieldDef field, boolean includeDefault) {
        this(col, field, includeDefault, null);
    }
    /** Uses a provisional SELECT hint for unresolved query expressions. */
    JsonDataColumn(DataColumn<?> col, FieldDef field, boolean includeDefault, EnumSet<DataColumnType> hints) {
        name = col.name();
        title = field == null ? col.caption() : field.title();
        var type = resolveType(col, field, hints);
        dataType = type.value();
        columnType = presentation(type, field);
        if (field != null) {
            alias = !includeDefault || field.alias() == null || field.alias().isBlank() ? name : field.alias();
            titleKey = Objects.toString(field.titleKey(), "");
            decimals = field.decimals();
            flags = FieldFlags.toMask(field.flags());
            dateTimeDisplayMode = field.dateTimeDisplayMode().value();
            displayFormat = Objects.toString(field.displayFormat(), "");
            editFormat = Objects.toString(field.editFormat(), "");
            displayWidth = field.displayWidth();
            lookupSource = Objects.toString(field.lookupSource(), "");
            locator = Objects.toString(field.locator(), "");
            snapshotOf = Objects.toString(field.snapshotOf(), "");
            group = Objects.toString(field.group(), "General");
            toolTip = Objects.toString(field.toolTip(), "");
        }
        if (includeDefault) {
            defaultValue = field == null ? col.defaultValue() : field.defaultValue();
        }
        maxLength = col.type() == String.class ? col.maxLength() : -1;
        unique = col.unique();
        isNullable = field == null ? col.allowDbNull() : field.isNullable();
        expression = col.expression() == null || col.expression().isEmpty() ? null : col.expression();
    }

    //  ● Properties
    /** Returns the alias. */
    public String alias() {
        return alias;
    }
    /** Sets the alias. */
    public void setAlias(String value) {
        alias = value;
    }
    /** Returns the title key. */
    public String titleKey() {
        return titleKey;
    }
    /** Sets the title key. */
    public void setTitleKey(String value) {
        titleKey = value;
    }
    /** Returns the number of decimal places. */
    public int decimals() {
        return decimals;
    }
    /** Sets the number of decimal places. */
    public void setDecimals(int value) {
        decimals = value;
    }
    /** Returns the field flags as a bit mask. */
    public int flags() {
        return flags;
    }
    /** Sets the field flags as a bit mask. */
    public void setFlags(int value) {
        flags = value;
    }
    /** Returns the presentation flags as a bit mask. */
    public int columnType() {
        return columnType;
    }
    /** Sets the presentation flags as a bit mask. */
    public void setColumnType(int value) {
        columnType = value;
    }
    /** Returns the numeric date and time display mode. */
    @JsonIgnore
    public int dateTimeDisplayMode() {
        return dateTimeDisplayMode;
    }
    /** Sets the numeric date and time display mode. */
    @JsonIgnore
    public void setDateTimeDisplayMode(int value) {
        dateTimeDisplayMode = value;
    }
    /** Returns the display format. */
    public String displayFormat() {
        return displayFormat;
    }
    /** Sets the display format. */
    public void setDisplayFormat(String value) {
        displayFormat = value;
    }
    /** Returns the edit format. */
    public String editFormat() {
        return editFormat;
    }
    /** Sets the edit format. */
    public void setEditFormat(String value) {
        editFormat = value;
    }
    /** Returns the display width. */
    public int displayWidth() {
        return displayWidth;
    }
    /** Sets the display width. */
    public void setDisplayWidth(int value) {
        displayWidth = value;
    }
    /** Returns the lookup source. */
    public String lookupSource() {
        return lookupSource;
    }
    /** Sets the lookup source. */
    public void setLookupSource(String value) {
        lookupSource = value;
    }
    /** Returns the locator. */
    public String locator() {
        return locator;
    }
    /** Sets the locator. */
    public void setLocator(String value) {
        locator = value;
    }
    /** Returns the source of this snapshot field. */
    public String snapshotOf() {
        return snapshotOf;
    }
    /** Sets the source of this snapshot field. */
    public void setSnapshotOf(String value) {
        snapshotOf = value;
    }
    /** Returns the group. */
    public String group() {
        return group;
    }
    /** Sets the group. */
    public void setGroup(String value) {
        group = value;
    }
    /** Returns the tooltip. */
    public String toolTip() {
        return toolTip;
    }
    /** Sets the tooltip. */
    public void setToolTip(String value) {
        toolTip = value;
    }
    /** Returns the name. */
    public String name() {
        return name;
    }
    /** Sets the name. */
    public void setName(String value) {
        name = value;
    }
    /** Returns the title. */
    public String title() {
        return title;
    }
    /** Sets the title. */
    public void setTitle(String value) {
        title = value;
    }
    /** Returns the numeric logical field type. */
    public int dataType() {
        return dataType;
    }
    /** Sets the numeric logical field type. */
    public void setDataType(int value) {
        dataType = value;
    }
    /** Returns the default value. */
    public Object defaultValue() {
        return defaultValue;
    }
    /** Sets the default value. */
    public void setDefaultValue(Object value) {
        defaultValue = value;
    }
    /** Returns the maximum string length. */
    public int maxLength() {
        return maxLength;
    }
    /** Sets the maximum string length. */
    public void setMaxLength(int value) {
        maxLength = value;
    }
    /** Returns whether the column accepts null. */
    @JsonProperty("IsNullable")
    public boolean isNullable() {
        return isNullable;
    }
    /** Sets whether the column accepts null. */
    @JsonProperty("IsNullable")
    public void setNullable(boolean value) {
        isNullable = value;
    }
    /** Returns whether the column requires unique values. */
    public boolean unique() {
        return unique;
    }
    /** Sets whether the column requires unique values. */
    public void setUnique(boolean value) {
        unique = value;
    }
    /** Returns the expression. */
    public String expression() {
        return expression;
    }
    /** Sets the expression. */
    public void setExpression(String value) {
        expression = value;
    }

    //  ● JSON
    /** Omits the default presentation mode under the standard JSON options. */
    @JsonProperty("DateTimeDisplayMode")
    public Integer jsonDateTimeDisplayMode() {
        return dateTimeDisplayMode == 0 ? null : dateTimeDisplayMode;
    }
    /** Restores the numeric presentation mode. */
    public void setJsonDateTimeDisplayMode(Integer value) {
        dateTimeDisplayMode = value == null ? 0 : value;
    }
}
