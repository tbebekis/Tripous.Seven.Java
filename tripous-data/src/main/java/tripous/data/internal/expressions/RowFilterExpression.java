/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data.internal.expressions;

import tripous.data.DataColumn;
import tripous.data.DataFieldType;
import tripous.data.DataRow;
import tripous.data.DataTable;
import tripous.data.internal.DataValueComparer;

/** A Boolean expression bound once to the source schema, independently of the visible rows. */
public final class RowFilterExpression {
    private final DataExpression expression;

    //  ● Construction
    /** Resolves every reference before scanning rows, including when the source is empty. */
    public RowFilterExpression(DataTable tbl, String source) {
        expression = new DataExpression(source, DataFieldType.Boolean);
        expression.bind(tbl);
    }

    //  ● Binding
    /** Reports whether removing the given column would invalidate the filter. */
    public boolean dependsOn(DataColumn<?> col) {
        return expression.dependsOn(col);
    }

    //  ● Evaluation
    /** The Boolean destination maps true to one, false to zero and unknown to null. */
    public boolean matches(DataRow row, DataValueComparer comparer) {
        return Integer.valueOf(1).equals(expression.evaluate(row::get, comparer));
    }
}
