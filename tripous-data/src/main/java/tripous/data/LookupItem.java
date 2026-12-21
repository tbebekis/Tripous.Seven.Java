/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

/** A lookup choice with an optional reference to the complete source row. */
public record LookupItem(Object value, String displayText, boolean isNullItem, DataRow row) {
    //  ● Construction
    /** Creates a choice without a source row. */
    public LookupItem(Object value, String displayText) {
        this(value, displayText, false, null);
    }
    /** Creates a choice that may represent the explicit empty option. */
    public LookupItem(Object value, String displayText, boolean isNullItem) {
        this(value, displayText, isNullItem, null);
    }
    /** Associates a choice with the source row used for additional field lookups. */
    public LookupItem(Object value, String displayText, DataRow row) {
        this(value, displayText, false, row);
    }

    //  ● Display
    /** Returns the display text or an empty string. */
    @Override
    public String toString() {
        return displayText == null ? "" : displayText;
    }
}
