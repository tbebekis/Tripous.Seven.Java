/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

/** Describes a locator field with its numeric logical type. */
public class JsonLocatorField {
    private String name = "";
    private int dataType = DataFieldType.String.value();

    //  ● Construction
    /** Creates an empty packet for JSON input. */
    public JsonLocatorField() {
    }
    /** Copies the field name and type. */
    public JsonLocatorField(LocatorFieldDef source) {
        if (source != null) {
            name = source.name();
            dataType = source.dataType().value();
        }
    }

    //  ● Properties
    /** Returns the name. */
    public String name() {
        return name;
    }
    /** Sets the name. */
    public void setName(String value) {
        name = value;
    }
    /** Returns the numeric logical field type. */
    public int dataType() {
        return dataType;
    }
    /** Sets the numeric logical field type. */
    public void setDataType(int value) {
        dataType = value;
    }
}
