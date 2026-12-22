/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

import tripous.BaseDef;
import tripous.JsonIgnore;

import java.util.Objects;

/** Describes a condition on a SELECT field or a data view column. */
public class SqlFilterDef extends BaseDef {
    private String fieldName;
    private DataFieldType filterDataType = DataFieldType.String;
    private BoolOp boolOp = BoolOp.None;
    private ConditionOp conditionOp = ConditionOp.None;
    private Object value;
    private Object value2;

    //  ● Construction
    /** Creates a string equality filter with the standalone Or default. */
    public SqlFilterDef() {
    }

    //  ● Validation
    /** Checks the declaration without requiring runtime values. */
    @Override
    public void checkDescriptor() {
        super.checkDescriptor();
        if (fieldName() == null || fieldName().isBlank()) {
            throw new IllegalStateException("A filter field name is required.");
        }
        if (filterDataType == null || filterDataType == DataFieldType.None || filterDataType.isBlob()) {
            throw new IllegalStateException("Invalid filter data type: " + filterDataType);
        }
        if (boolOp() == null || conditionOp() == null) {
            throw new IllegalStateException("Filter '" + name() + "' requires both operators.");
        }
        if (filterDataType == DataFieldType.Boolean && conditionOp() != ConditionOp.Equal) {
            throw new IllegalStateException("Boolean filter '" + name() + "' requires the Equal condition operator.");
        }
    }
    /** Checks required values without consuming an iterable supplied for In. */
    public void checkDescriptorWithValues() {
        checkDescriptor();
        if (conditionOp() == ConditionOp.Null) {
            return;
        }
        if (conditionOp() == ConditionOp.Between && (value == null || value2 == null)) {
            throw new IllegalStateException("Filter '" + name() + "' requires two values.");
        }
        if (value == null) {
            throw new IllegalStateException("Filter '" + name() + "' requires a value.");
        }
        if (conditionOp() == ConditionOp.In && !(value instanceof Iterable<?>) && !value.getClass().isArray()) {
            throw new IllegalStateException("Filter '" + name() + "' requires an iterable or array.");
        }
    }

    //  ● Properties
    /** Returns the configured column name or the filter name. */
    public String fieldName() {
        return fieldName == null || fieldName.isBlank() ? name() : fieldName;
    }
    /** Sets the column name, using the filter name for blank input. */
    public SqlFilterDef setFieldName(String value) {
        if (!Objects.equals(fieldName, value)) {
            fieldName = value;
            notifyPropertyChanged("fieldName");
        }
        return this;
    }
    /** Returns the logical type of the filter values. */
    public DataFieldType filterDataType() {
        return filterDataType;
    }
    /** Sets the logical type of the filter values. */
    public SqlFilterDef setFilterDataType(DataFieldType value) {
        if (filterDataType != value) {
            filterDataType = value;
            notifyPropertyChanged("filterDataType");
        }
        return this;
    }
    /** Returns the connecting operator, defaulting to Or for None. */
    public BoolOp boolOp() {
        return boolOp == BoolOp.None ? BoolOp.Or : boolOp;
    }
    /** Sets the operator connecting this filter to the preceding condition. */
    public SqlFilterDef setBoolOp(BoolOp value) {
        if (boolOp != value) {
            boolOp = value;
            notifyPropertyChanged("boolOp");
        }
        return this;
    }
    /** Returns the comparison operator, defaulting to Equal for None. */
    public ConditionOp conditionOp() {
        return conditionOp == ConditionOp.None ? ConditionOp.Equal : conditionOp;
    }
    /** Sets the comparison operator. */
    public SqlFilterDef setConditionOp(ConditionOp value) {
        if (conditionOp != value) {
            conditionOp = value;
            notifyPropertyChanged("conditionOp");
        }
        return this;
    }

    //  ● Runtime values
    /** Returns the first value or the collection for In. */
    @JsonIgnore
    public Object value() {
        return value;
    }
    /** Supplies the first value or the collection for In. */
    public SqlFilterDef setValue(Object value) {
        this.value = value;
        return this;
    }
    /** Returns the upper bound for Between. */
    @JsonIgnore
    public Object value2() {
        return value2;
    }
    /** Supplies the upper bound for Between. */
    public SqlFilterDef setValue2(Object value) {
        value2 = value;
        return this;
    }
}
