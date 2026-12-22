/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

/** Associates a locator result column with one destination column. */
public class LocatorMapItem {
    private String sourceField;
    private String targetField;

    //  ● Construction
    /** Creates an empty mapping. */
    public LocatorMapItem() {
    }
    /** Associates the two named columns. */
    public LocatorMapItem(String sourceField, String targetField) {
        this.sourceField = sourceField;
        this.targetField = targetField;
    }

    //  ● Properties
    /** Returns the result column name. */
    public String sourceField() {
        return sourceField;
    }
    /** Sets the result column name. */
    public void setSourceField(String value) {
        sourceField = value;
    }
    /** Returns the destination column name. */
    public String targetField() {
        return targetField;
    }
    /** Sets the destination column name. */
    public void setTargetField(String value) {
        targetField = value;
    }
}
