/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.sql.SQLException;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises public store queries and the lifetimes of loaded tables and transactions. */
class SqlStoreSelectTest {
    private final DbConnectionInfo info = new DbConnectionInfo();
    private final SqlStore store = new SqlStore(info);

    //  ● Queries
    /** Queries accept map and row inputs and return independent unchanged data. */
    @Test
    void selectsIntoNewTables() throws SQLException {
        info.setConnectionString("Database=:memory:");
        try (var tbl = store.select("select :n as N", Map.of("N", 41));
             var tblNext = store.select("select :N + 1 as Answer", 7, tbl.rows().getFirst())) {
            assertNotSame(tbl, tblNext);
            assertEquals(42L, tblNext.rows().getFirst().get("Answer"));
            assertEquals(DataRowState.Unchanged, tblNext.rows().getFirst().state());
            assertFalse(tblNext.hasChanges());
        }
    }
    /** A null cell in an existing first row is distinct from an absent row. */
    @Test
    void distinguishesFirstRowFromScalar() throws SQLException {
        info.setConnectionString("Database=:memory:");
        assertNull(store.selectResults("select 1 where 0"));
        var row = store.selectResults("select null as Id, :name as Name union all select 2, 'second'",
                new SqlParams().add("Name", "first"));
        assertNotNull(row);
        assertNull(row.get("Id"));
        assertEquals("first", row.get("Name"));
        assertEquals(DataRowState.Unchanged, row.state());
    }
    /** Repeated loads keep the table, columns and view even when no rows are returned. */
    @Test
    void reloadsExistingViewAndExpression() throws SQLException {
        info.setConnectionString("Database=:memory:");
        String sql = "select case when :n=1 then 'Posted' end as State where :n>0";
        try (var tbl = new DataTable()) {
            var view = tbl.defaultView();
            assertEquals(0, store.selectTo(tbl, sql, Map.of("n", 0)));
            var col = tbl.findColumn("State");
            assertEquals(Object.class, col.type());
            assertEquals(1, store.selectTo(tbl, sql, 7, new SqlParams().add("n", 1)));
            assertEquals("Posted", view.rows().getFirst().get(col));
            assertEquals(String.class, col.extendedProperties().get("Tripous.InferredType"));
            assertEquals(0, store.selectTo(tbl, sql, 7, Map.of("n", 0)));
            assertSame(view, tbl.defaultView());
            assertSame(col, tbl.findColumn("State"));
            assertEquals(0, view.count());
            assertEquals(String.class, col.extendedProperties().get("Tripous.InferredType"));
        }
    }

    //  ● Transactions
    /** All three query families read uncommitted changes without committing them. */
    @Test
    void usesCallerTransaction(@TempDir Path folder) throws SQLException {
        info.setConnectionString("Database=" + folder.resolve("queries.db"));
        store.execSql("create table sample(id integer primary key)");
        try (var context = store.beginTransactionContext(); var tbl = new DataTable()) {
            store.execSql(context, "insert into sample values(3)");
            String sql = "select id from sample where id=:id";
            var params = new SqlParams().add("id", 3);
            var row = store.selectResults(context, sql, params);
            assertEquals(3L, row.get("Id"));
            assertEquals(1, store.selectTo(context, tbl, sql, 7, row));
            try (var tblCopy = store.select(context, sql, 7, Map.of("id", 3))) {
                assertEquals(tbl.toObjectList(), tblCopy.toObjectList());
            }
            assertTrue(context.isActive());
            context.rollback();
            assertEquals(3L, tbl.rows().getFirst().get(0));
        }
        assertNull(store.selectResults("select id from sample"));
    }
    /** Nested loads defer master-detail synchronization until the outer load completes. */
    @Test
    void coordinatesMasterAndDetails() throws SQLException {
        info.setConnectionString("Database=:memory:");
        try (var context = store.beginTransactionContext();
             var tblMaster = new MemTable("Customers"); var tblDetail = new MemTable("Contacts")) {
            var colId = new DataColumn<>("Id", Long.class);
            var colParent = new DataColumn<>("CustomerId", Long.class);
            tblMaster.addColumn(colId);
            tblDetail.addColumn(colParent);
            tblMaster.details().add(tblDetail, colId, colParent);
            tblMaster.setDetailsActive(true);
            tblMaster.beginDataLoad();
            try {
                assertEquals(2, store.selectTo(context, tblDetail, "select 2 as CustomerId union all select 1"));
                assertEquals(2, store.selectTo(context, tblMaster, "select 1 as Id union all select 2"));
                assertTrue(tblDetail.isLoadingData());
            } finally {
                tblMaster.endDataLoad();
            }
            assertEquals(List.of(tblDetail.rows().getLast()), tblDetail.dataView().rows());
            tblMaster.setCurrentRow(tblMaster.rows().getLast());
            assertEquals(List.of(tblDetail.rows().getFirst()), tblDetail.dataView().rows());
            assertFalse(tblMaster.hasChanges());
            assertFalse(tblDetail.hasChanges());
            context.commit();
        }
    }
}
