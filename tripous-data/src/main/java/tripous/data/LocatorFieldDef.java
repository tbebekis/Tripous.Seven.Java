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

/** Describes a field available to a locator. */
public class LocatorFieldDef extends BaseDef {
    private DataFieldType dataType = DataFieldType.String;
    private LocatorDef locatorDef;

    //  ● Construction
    /** Creates a string field. */
    public LocatorFieldDef() {
    }

    //  ● Validation
    /** Requires a name and a concrete field type. */
    @Override
    public void checkDescriptor() {
        super.checkDescriptor();
        if (dataType == null || dataType == DataFieldType.None) {
            throw new IllegalStateException("Locator field '" + name() + "' requires a valid data type.");
        }
    }

    //  ● Properties
    /** Returns the logical field type. */
    public DataFieldType dataType() {
        return dataType;
    }
    /** Sets the logical field type. */
    public LocatorFieldDef setDataType(DataFieldType value) {
        if (dataType != value) {
            dataType = value;
            notifyPropertyChanged("dataType");
        }
        return this;
    }
    /** Returns the owning locator, if attached. */
    @JsonIgnore
    public LocatorDef locatorDef() {
        return locatorDef;
    }
    /** Restores the runtime owner link. */
    public void setLocatorDef(LocatorDef value) {
        locatorDef = value;
    }
}
