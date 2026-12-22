/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

import java.sql.SQLException;

/** Supplies presentation-independent data for one item FactBox. */
public abstract class ItemFactBoxProvider {
    //  ● Construction
    /** Initializes the provider base for application subclasses. */
    protected ItemFactBoxProvider() {
    }

    //  ● Item data
    /** Returns data suitable for transport, optionally querying through the context module. */
    public abstract Object getData(ItemFactBoxContext context) throws SQLException;
}
