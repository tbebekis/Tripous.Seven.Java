/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

import tripous.JsonProperty;

import java.util.ArrayList;
import java.util.List;

/** Ordered mappings for a locator used by a particular reference field. */
public class LocatorMapPlan {
    private String locatorName;
    private String referenceField;
    private final List<LocatorMapItem> items = new ArrayList<>();

    //  ● Construction
    /** Creates an empty plan. */
    public LocatorMapPlan() {
    }

    //  ● Mappings
    /** Appends a mapping and returns the new item. */
    public LocatorMapItem add(String sourceField, String targetField) {
        var item = new LocatorMapItem(sourceField, targetField);
        items.add(item);
        return item;
    }

    //  ● Properties
    /** Returns the locator name. */
    public String locatorName() {
        return locatorName;
    }
    /** Sets the locator name. */
    public void setLocatorName(String value) {
        locatorName = value;
    }
    /** Returns the destination field that receives the locator key. */
    public String referenceField() {
        return referenceField;
    }
    /** Sets the destination field that receives the locator key. */
    public void setReferenceField(String value) {
        referenceField = value;
    }
    /** Returns the live mappings in assignment order. */
    @JsonProperty
    public List<LocatorMapItem> items() {
        return items;
    }
}
