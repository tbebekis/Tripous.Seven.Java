/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.desktop.fx;

import tripous.data.DataColumn;
import tripous.data.DataRow;
import tripous.data.FieldDef;
import tripous.data.LocatorDef;
import tripous.data.LocatorMapPlan;
import tripous.data.LocatorMapper;

/** Describes a projected locator column and the reference shared by its sibling columns. */
record GridLocator(FieldDef reference, FieldDef target, LocatorDef definition, String sourceField,
                   LocatorMapPlan displayPlan, IDetailReferenceSource references) {
    /** Posts the typed key before applying mappings to the same row, even if filtering moves it. */
    void apply(DataRow row, DataColumn<?> colKey, Object key, DataRow source) {
        row.set(colKey.name(), key);
        if (LookupValues.retainsKey(row, colKey, key)) {
            new LocatorMapper().apply(displayPlan, key == null ? null : source, row);
        }
    }
}
