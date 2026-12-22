/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

import org.junit.jupiter.api.Test;

import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises a dashboard implementation with two independent SQLite queries. */
class DashboardBaseTest {
    /** Loads two named tables and retains the first for cleanup assertions. */
    private static final class SampleDashboard extends DashboardBase {
        private final String secondQuery;
        private DataTable tblFirst;

        //  ● Construction
        /** Allows the second query to fail after the first table has loaded. */
        SampleDashboard(String secondQuery) {
            this.secondQuery = secondQuery;
        }

        //  ● Dashboard data
        /** Transfers table ownership only when all queries succeed. */
        @Override
        public List<DataTable> load() throws SQLException {
            var info = new DbConnectionInfo();
            info.setConnectionString("Database=:memory:");
            var store = new SqlStore(info);
            var tables = new ArrayList<DataTable>();
            try {
                tblFirst = store.select("select 'Sales' as Metric");
                tables.add(tblFirst);
                tblFirst.setName("Metrics");
                var tblSecond = store.select(secondQuery);
                tables.add(tblSecond);
                tblSecond.setName("Products");
                return List.copyOf(tables);
            } catch (SQLException | RuntimeException error) {
                tables.forEach(DataTable::close);
                throw error;
            }
        }
    }

    //  ● Ownership
    /** The caller receives the open tables in display order and closes them after use. */
    @Test
    void transfersNamedTablesToCaller() throws SQLException {
        DashboardBase dashboard = new SampleDashboard("select 'Paper' as Product");
        var tables = dashboard.load();
        try {
            assertEquals(List.of("Metrics", "Products"), tables.stream().map(DataTable::name).toList());
            assertTrue(tables.stream().noneMatch(DataTable::isClosed));
            assertEquals("Sales", tables.getFirst().rows().getFirst().get("Metric"));
            assertEquals("Paper", tables.getLast().rows().getFirst().get("Product"));
            assertThrows(UnsupportedOperationException.class, tables::clear);
        } finally {
            tables.forEach(DataTable::close);
        }
        assertTrue(tables.stream().allMatch(DataTable::isClosed));
    }
    /** A failed query leaves cleanup of previously loaded tables to the implementation. */
    @Test
    void closesPartialResultsOnFailure() {
        var dashboard = new SampleDashboard("select * from MissingProducts");
        assertThrows(SQLException.class, dashboard::load);
        assertNotNull(dashboard.tblFirst);
        assertTrue(dashboard.tblFirst.isClosed());
    }
}
