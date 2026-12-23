/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.desktop.fx;

import tripous.BaseDef;
import tripous.IDef;
import tripous.JsonIgnore;
import tripous.JsonProperty;
import tripous.Types;
import tripous.data.AggregateType;
import tripous.data.DataColumn;
import tripous.data.FieldDef;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Objects;

/** Describes a desktop grid column independently of its JavaFX cell and editor. */
public class GridColumnDef extends BaseDef {
    private Class<?> dataType;
    private boolean sourceAllowsNull;
    private boolean isReadOnly;
    private HorizontalAlignment alignment = HorizontalAlignment.Left;
    private String displayFormat;
    private String editFormat;
    private int visibleIndex;
    private int groupIndex = -1;
    private int sortIndex = -1;
    private ListSortDirection sortDirection = ListSortDirection.Ascending;
    private AggregateType aggregate = AggregateType.None;
    private String lookupSource;

    //  ● Construction
    /** Creates a column without a runtime type or explicit formatting. */
    public GridColumnDef() {
    }

    //  ● Descriptor operations
    /** Creates a definition from the source column alone. */
    public static GridColumnDef from(DataColumn<?> col) {
        return from(col, null);
    }
    /** Combines the source schema with optional field metadata. Either source may restrict editing. */
    public static GridColumnDef from(DataColumn<?> col, FieldDef field) {
        Objects.requireNonNull(col, "col");
        var result = new GridColumnDef();
        result.setName(col.name());
        result.setDataType(col.type()).setSourceAllowsNull(col.allowDbNull());
        result.setReadOnly(col.readOnly() || (field != null && field.isReadOnly()));
        if (field != null) {
            result.setTitleKey(field.titleKey());
            result.setDisplayFormat(field.displayFormat()).setEditFormat(field.editFormat());
            result.setLookupSource(field.lookupSource());
        }
        return result;
    }
    /** Preserves the runtime type and explicit format choices across the JSON-based copy. */
    @Override
    public void assign(IDef source) {
        super.assign(source);
        if (source instanceof GridColumnDef column) {
            setDataType(column.dataType);
            setDisplayFormat(column.displayFormat);
            setEditFormat(column.editFormat);
        }
    }
    /** Copies the descriptor together with its runtime column type. */
    @Override
    public GridColumnDef clone() {
        return (GridColumnDef) super.clone();
    }

    //  ● Column metadata
    /** Returns the source field name carried by the descriptor name. */
    @JsonProperty
    public String fieldName() {
        return name();
    }
    /** Returns the runtime column type. */
    @JsonIgnore
    public Class<?> dataType() {
        return dataType;
    }
    /** Sets the runtime column type. */
    public GridColumnDef setDataType(Class<?> value) {
        if (dataType != value) {
            dataType = value;
            notifyPropertyChanged("dataType");
        }
        return this;
    }
    /** Returns the source column's nullability. */
    public boolean sourceAllowsNull() {
        return sourceAllowsNull;
    }
    /** Sets the source column's nullability. */
    public GridColumnDef setSourceAllowsNull(boolean value) {
        if (sourceAllowsNull != value) {
            sourceAllowsNull = value;
            notifyPropertyChanged("sourceAllowsNull");
        }
        return this;
    }
    /** Returns the read-only state. */
    @JsonProperty("IsReadOnly")
    public boolean isReadOnly() {
        return isReadOnly;
    }
    /** Sets the read-only state. */
    @JsonProperty("IsReadOnly")
    public GridColumnDef setReadOnly(boolean value) {
        if (isReadOnly != value) {
            isReadOnly = value;
            notifyPropertyChanged("isReadOnly");
        }
        return this;
    }

    //  ● Presentation
    /** Returns the horizontal cell alignment. */
    public HorizontalAlignment alignment() {
        return alignment;
    }
    /** Sets the horizontal cell alignment. */
    public GridColumnDef setAlignment(HorizontalAlignment value) {
        Objects.requireNonNull(value, "alignment");
        if (alignment != value) {
            alignment = value;
            notifyPropertyChanged("alignment");
        }
        return this;
    }
    /** Reports an explicit format before falling back to the runtime type. */
    boolean hasDisplayFormat() {
        return displayFormat != null && !displayFormat.isBlank();
    }
    /** Returns the display format. */
    public String displayFormat() {
        if (hasDisplayFormat()) {
            return displayFormat;
        }
        return Types.getDefaultFormat(dataType);
    }
    /** Sets the display format. A blank value restores the type default. */
    public GridColumnDef setDisplayFormat(String value) {
        if (!Objects.equals(displayFormat, value)) {
            displayFormat = value;
            notifyPropertyChanged("displayFormat");
        }
        return this;
    }
    /** Reports whether an explicit editor pattern overrides the type default. */
    boolean hasEditFormat() {
        return editFormat != null && !editFormat.isBlank();
    }
    /** Returns the editor format. */
    public String editFormat() {
        if (hasEditFormat()) {
            return editFormat;
        }
        return isDateTime() ? Types.getDefaultFormat(dataType) : "";
    }
    /** Sets the editor format. A blank value restores the type default. */
    public GridColumnDef setEditFormat(String value) {
        if (!Objects.equals(editFormat, value)) {
            editFormat = value;
            notifyPropertyChanged("editFormat");
        }
        return this;
    }
    /** Returns the position among visible columns. */
    public int visibleIndex() {
        return visibleIndex;
    }
    /** Sets the position among visible columns. */
    public GridColumnDef setVisibleIndex(int value) {
        if (visibleIndex != value) {
            visibleIndex = value;
            notifyPropertyChanged("visibleIndex");
        }
        return this;
    }
    /** Returns the grouping position, or -1 when unused. */
    public int groupIndex() {
        return groupIndex;
    }
    /** Sets the grouping position. */
    public GridColumnDef setGroupIndex(int value) {
        if (groupIndex != value) {
            groupIndex = value;
            notifyPropertyChanged("groupIndex");
        }
        return this;
    }
    /** Returns the sorting position, or -1 when unused. */
    public int sortIndex() {
        return sortIndex;
    }
    /** Sets the sorting position. */
    public GridColumnDef setSortIndex(int value) {
        if (sortIndex != value) {
            sortIndex = value;
            notifyPropertyChanged("sortIndex");
        }
        return this;
    }
    /** Returns the sort direction. */
    public ListSortDirection sortDirection() {
        return sortDirection;
    }
    /** Sets the sort direction. */
    public GridColumnDef setSortDirection(ListSortDirection value) {
        Objects.requireNonNull(value, "sortDirection");
        if (sortDirection != value) {
            sortDirection = value;
            notifyPropertyChanged("sortDirection");
        }
        return this;
    }
    /** Returns the summary operation. */
    public AggregateType aggregate() {
        return aggregate;
    }
    /** Sets the summary operation. */
    public GridColumnDef setAggregate(AggregateType value) {
        Objects.requireNonNull(value, "aggregate");
        if (aggregate != value) {
            aggregate = value;
            notifyPropertyChanged("aggregate");
        }
        return this;
    }
    /** Returns the registered lookup name. */
    public String lookupSource() {
        return lookupSource;
    }
    /** Sets the registered lookup name. */
    public GridColumnDef setLookupSource(String value) {
        if (!Objects.equals(lookupSource, value)) {
            lookupSource = value;
            notifyPropertyChanged("lookupSource");
        }
        return this;
    }

    //  ● Derived metadata
    /** Returns the Java type directly. Nullability is a separate column setting. */
    @JsonIgnore
    public Class<?> underlyingType() {
        return dataType;
    }
    /** Returns whether the column holds strings. */
    @JsonIgnore
    public boolean isString() {
        return dataType == String.class;
    }
    /** Returns whether the column uses date or date-time formatting. */
    @JsonIgnore
    public boolean isDateTime() {
        return dataType == LocalDate.class || dataType == LocalDateTime.class;
    }
    /** Returns whether the column holds Boolean values. */
    @JsonIgnore
    public boolean isBool() {
        return dataType == Boolean.class || dataType == boolean.class;
    }
    /** Returns whether the column holds a numeric reference or primitive type. */
    @JsonIgnore
    public boolean isNumeric() {
        return dataType != null && (Number.class.isAssignableFrom(dataType)
                || dataType == byte.class || dataType == short.class || dataType == int.class
                || dataType == long.class || dataType == float.class || dataType == double.class);
    }
    /** Returns the source null policy even before a runtime type is available. */
    @JsonIgnore
    public boolean isNullable() {
        return sourceAllowsNull;
    }
    /** Returns whether the column names a lookup. */
    @JsonIgnore
    public boolean hasLookup() {
        return lookupSource != null && !lookupSource.isBlank();
    }
}
