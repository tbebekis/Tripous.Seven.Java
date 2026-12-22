/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

import java.sql.SQLException;
import java.util.List;

/** Supplies named data tables for an application's dashboard. */
public abstract class DashboardBase {
    //  ● Construction
    /** Initializes the dashboard base for application subclasses. */
    protected DashboardBase() {
    }

    //  ● Dashboard data
    /**
     * Loads the dashboard data and returns an unmodifiable list of named tables.
     * The caller owns the returned tables and must close them after use.
     * If loading fails, the implementation must close any tables it already created.
     *
     * @return the tables in dashboard order
     * @throws SQLException if a database operation fails
     */
    public abstract List<DataTable> load() throws SQLException;
}
