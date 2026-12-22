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
import java.util.Comparator;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises calculated values through work views, detail relations and JDBC. */
class ExpressionIntegrationTest {
    //  ● Views
    /** One edit publishes the final chain to both sorted and filtered views. */
    @Test
    void viewsFollowCalculatedResultsAndKeepIndependentSelections() {
        try (var tbl = new MemTable("Lines")) {
            var colUnits = new DataColumn<>("Units", Integer.class);
            var colTotal = new DataColumn<>("Total", Integer.class);
            var colNet = new DataColumn<>("Net", Integer.class);
            tbl.addColumn(colUnits);
            tbl.addColumn(colTotal);
            tbl.addColumn(colNet);
            colTotal.setExpression("Units * 10");
            colNet.setExpression("Total - 1");
            var first = tbl.loadRow(2, null, null);
            var second = tbl.loadRow(3, null, null);
            var DS = tbl.dataView();
            DS.sort(Comparator.comparing(row -> row.get(colNet)));
            DS.select(first);
            var filtered = tbl.defaultView();
            filtered.filter(row -> row.get(colNet) >= 15);
            filtered.select(second);
            var snapshots = new ArrayList<List<Integer>>();
            DS.addChangeListener(() -> snapshots.add(DS.rows().stream().map(row -> row.get(colNet)).toList()));

            first.set(colUnits, 4);
            assertEquals(List.of(List.of(29, 39)), snapshots);
            assertSame(first, tbl.currentRow());
            assertEquals(1, DS.position());
            assertSame(second, filtered.current());
            first.set(colUnits, 1);
            assertEquals(List.of(second), filtered.rows());
            tbl.rejectChanges();
            assertEquals(List.of(first, second), filtered.rows());
            assertSame(second, filtered.current());
            assertEquals(List.of(19, 29), snapshots.getLast());
        }
    }
    /** A computed detail key moves a row between masters and rejection restores its membership. */
    @Test
    void masterDetailFollowsComputedForeignKey() {
        try (var tblMaster = new MemTable("Groups"); var tblDetail = new MemTable("Items")) {
            var colId = new DataColumn<>("Id", Integer.class);
            var colGroupId = new DataColumn<>("GroupId", Integer.class);
            tblMaster.addColumn(colId);
            tblDetail.addColumn(new DataColumn<>("Code", Integer.class));
            tblDetail.addColumn(colGroupId);
            colGroupId.setExpression("Code + 1");
            tblMaster.details().add(tblDetail, colId, colGroupId);
            tblMaster.setDetailsActive(true);
            tblMaster.beginDataLoad();
            try {
                tblDetail.loadRow(1, null);
                tblMaster.loadRow(2);
                tblMaster.loadRow(3);
            } finally {
                tblMaster.endDataLoad();
            }
            var item = tblDetail.rows().getFirst();
            assertSame(item, tblDetail.currentRow());
            item.set("Code", 2);
            assertTrue(tblDetail.dataView().rows().isEmpty());
            tblMaster.dataView().last();
            assertSame(item, tblDetail.currentRow());
            tblMaster.rejectChangesAll();
            assertTrue(tblDetail.dataView().rows().isEmpty());
            tblMaster.dataView().first();
            assertSame(item, tblDetail.currentRow());
            assertEquals(2, item.get(colGroupId));
        }
    }

    //  ● JDBC
    /** Reloads a live filtered view from the same SQLite transaction, including an empty result. */
    @Test
    void sqliteReloadKeepsLocalFormulaAndFilter() throws SQLException {
        var info = new DbConnectionInfo();
        info.setConnectionString("Database=:memory:");
        var store = new SqlStore(info);
        try (var tbl = new MemTable("Lines")) {
            var colTotal = new DataColumn<>("Total", Integer.class);
            tbl.addColumn(new DataColumn<>("Units", Integer.class));
            tbl.addColumn(colTotal);
            colTotal.setExpression("Units * 10");
            var DS = tbl.dataView();
            DS.filter(row -> row.get(colTotal) >= 20);
            store.execSql(context -> {
                store.execSql(context, "create table Lines (Units integer)");
                store.execSql(context, "insert into Lines values (1), (3)");
                String sql = "select Units, 'ignored' as Total from Lines order by Units";
                assertEquals(2, store.selectTo(context, tbl, sql));
                assertEquals(30, DS.current().get(colTotal));
                DS.current().set("Units", 1);
                assertNull(DS.current());
                tbl.rejectChanges();
                assertEquals(30, DS.current().get(colTotal));
                assertEquals(0, store.selectTo(context, tbl, "select Units from Lines where 1 = 0"));
                assertNull(DS.current());
                store.execSql(context, "update Lines set Units = 5 where Units = 3");
                assertEquals(2, store.selectTo(context, tbl, sql));
                assertEquals(1, DS.count());
                assertEquals(50, DS.current().getOriginal(colTotal));
                assertFalse(tbl.hasChanges());
            });
        }
    }
}
