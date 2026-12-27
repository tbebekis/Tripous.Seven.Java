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
import java.util.Objects;

import tripous.BaseDef;

/** Maps a work-row field to a named scalar input of a locator. */
public class LocatorParameterDef extends BaseDef {
    private DataFieldType dataType = DataFieldType.String;
    private String sourceField;

    //  ● Conversion
    /** Accepts invariant numeric text without lossy floating point conversion of keys. */
    private static String integerText(Object value) {
        String text = value.toString();
        if (!text.matches("[+-]?[0-9]+")) {
            throw new IllegalArgumentException("Expected an integer locator parameter.");
        }
        return text;
    }

    //  ● Construction
    /** Creates a string parameter. */
    public LocatorParameterDef() {
    }

    //  ● Validation
    /** Keeps application input separate from the engine and local context. */
    @Override
    public void checkDescriptor() {
        super.checkDescriptor();
        DataTableDef.validateIdentifier(name());
        if ("Row".equalsIgnoreCase(name()) || "DataRow".equalsIgnoreCase(name())
                || "ConnectionName".equalsIgnoreCase(name()) || "TripousLocatorValue".equalsIgnoreCase(name())) {
            throw new IllegalArgumentException("Reserved locator parameter: " + name());
        }
        if (sourceField == null || sourceField.isBlank() || dataType == null
                || dataType == DataFieldType.None || dataType == DataFieldType.Blob) {
            throw new IllegalStateException("Locator parameter requires a source field and scalar type: " + name());
        }
    }
    /** Converts local and JSON input to the declared storage type. */
    Object convert(Object value) {
        if (value == null || value instanceof String text && text.isBlank()) {
            return null;
        }
        if (dataType == DataFieldType.Boolean && value instanceof Boolean flag) {
            return flag ? 1 : 0;
        }
        if (dataType == DataFieldType.Date && value instanceof LocalDateTime date) {
            return date.toLocalDate();
        }
        if (dataType == DataFieldType.DateTime && value instanceof LocalDate date) {
            return date.atStartOfDay();
        }
        if (dataType.getJavaType().isInstance(value) && dataType != DataFieldType.Double) {
            return value;
        }
        if (value instanceof String || value instanceof Number && (dataType.isNumeric() || dataType == DataFieldType.Boolean)) {
            switch (dataType) {
                case Integer, Boolean: return Integer.valueOf(integerText(value));
                case Int64: return Long.valueOf(integerText(value));
                case Decimal, Decimal_: return new BigDecimal(value.toString());
                case Double:
                    double number = new BigDecimal(value.toString()).doubleValue();
                    if (Double.isFinite(number)) {
                        return number;
                    }
                    break;
                case Date: return LocalDate.parse(value.toString());
                case DateTime: return LocalDateTime.parse(value.toString());
                default: break;
            }
        }
        throw new IllegalArgumentException("Invalid locator parameter: " + name());
    }

    //  ● Properties
    /** Returns the expected SQL input type. */
    public DataFieldType dataType() {
        return dataType;
    }
    /** Sets the expected SQL input type. */
    public LocatorParameterDef setDataType(DataFieldType value) {
        if (dataType != value) {
            dataType = value;
            notifyPropertyChanged("dataType");
        }
        return this;
    }
    /** Returns the column read from the edited row. */
    public String sourceField() {
        return sourceField;
    }
    /** Sets the column read from the edited row. */
    public LocatorParameterDef setSourceField(String value) {
        if (!Objects.equals(sourceField, value)) {
            sourceField = value;
            notifyPropertyChanged("sourceField");
        }
        return this;
    }
}
