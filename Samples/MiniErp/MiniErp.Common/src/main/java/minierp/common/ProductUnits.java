/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package minierp.common;

import java.math.BigDecimal;
import java.util.Set;
import java.util.TreeSet;

import tripous.Strings;
import tripous.Sys;
import tripous.data.DataRow;
import tripous.data.DataRowState;

/** Selects the units available for a product's commercial defaults. */
public final class ProductUnits {
    //  ● Construction
    /** Prevents construction of this utility class. */
    private ProductUnits() {
    }

    //  ● Unit selection
    /** Returns the base unit and active alternate units with a positive conversion ratio. */
    public static Set<String> getApplicableIds(DataRow product, Iterable<DataRow> alternateUnits) {
        var result = new TreeSet<String>(String.CASE_INSENSITIVE_ORDER);
        if (product != null && product.get("PrimaryUnitOfMeasureId") instanceof String primary && !Strings.isBlank(primary)) {
            result.add(primary);
        }
        for (var row : alternateUnits) {
            if (row.state() != DataRowState.Deleted && Sys.toBoolean(row.get("IsActive"))
                    && row.get("Ratio") instanceof BigDecimal ratio && ratio.signum() > 0
                    && row.get("UnitId") instanceof String unitId) {
                result.add(unitId);
            }
        }
        return result;
    }
}
