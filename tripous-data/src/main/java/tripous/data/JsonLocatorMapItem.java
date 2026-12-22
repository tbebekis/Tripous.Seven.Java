/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

/** Transfers one source and destination column pair. */
public class JsonLocatorMapItem {
    private String sourceField = "";
    private String targetField = "";

    //  ● Construction
    /** Creates an empty packet for JSON input. */
    public JsonLocatorMapItem() {
    }
    /** Copies a mapping without retaining its plan. */
    public JsonLocatorMapItem(LocatorMapItem source) {
        if (source != null) {
            sourceField = source.sourceField();
            targetField = source.targetField();
        }
    }

    //  ● Properties
    /** Returns the source field. */
    public String sourceField() {
        return sourceField;
    }
    /** Sets the source field. */
    public void setSourceField(String value) {
        sourceField = value;
    }
    /** Returns the target field. */
    public String targetField() {
        return targetField;
    }
    /** Sets the target field. */
    public void setTargetField(String value) {
        targetField = value;
    }
}
