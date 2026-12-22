/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

import java.util.ArrayList;
import java.util.List;

/** Transfers the assignments for one locator reference. */
public class JsonLocatorMapPlan {
    private String locatorName = "";
    private String referenceField = "";
    private List<JsonLocatorMapItem> items = new ArrayList<>();

    //  ● Construction
    /** Creates an empty packet for JSON input. */
    public JsonLocatorMapPlan() {
    }
    /** Copies the assignments in their execution order. */
    public JsonLocatorMapPlan(LocatorMapPlan source) {
        if (source != null) {
            locatorName = source.locatorName();
            referenceField = source.referenceField();
            for (var item : source.items()) {
                items.add(new JsonLocatorMapItem(item));
            }
        }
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
    /** Returns the reference field. */
    public String referenceField() {
        return referenceField;
    }
    /** Sets the reference field. */
    public void setReferenceField(String value) {
        referenceField = value;
    }
    /** Returns the items. */
    public List<JsonLocatorMapItem> items() {
        return items;
    }
    /** Sets the items. */
    public void setItems(List<JsonLocatorMapItem> value) {
        items = value;
    }
}
