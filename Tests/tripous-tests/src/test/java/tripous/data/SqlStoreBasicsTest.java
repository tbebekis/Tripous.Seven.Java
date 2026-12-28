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
import tripous.TripousRuntimeException;

import java.nio.file.Path;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises SQLite identifiers, schema lookups, UTC time and list query limits. */
class SqlStoreBasicsTest {
    private final DbConnectionInfo info = new DbConnectionInfo();
    private final SqlProvider provider = info.getSqlProvider();
    private final SqlStore store = new SqlStore(info);

    //  ● Database identity
    /** Database names retain placeholders and exclude JDBC query options. */
    @Test
    void readsUnexpandedDatabaseName() {
        info.setConnectionString("Data Source=[Data]/app.db?busy_timeout=25");
        assertEquals("[Data]/app.db", provider.getDatabaseName(info));
        assertEquals("[Data]/app.db", provider.getDatabaseName(info.jdbcConnectionSettings()));
        info.setConnectionString("Pooling=False");
        assertEquals("", provider.getDatabaseName(info));
        info.setConnectionString("Database=:memory:");
        assertEquals(":memory:", provider.getDatabaseName(info));
    }
    /** Quoted identifiers and bound lookup names work with embedded quotes and case changes. */
    @Test
    void looksUpObjectsInTheCorrectTransaction(@TempDir Path folder) throws SQLException {
        info.setConnectionString("Database=" + folder.resolve("schema.db"));
        String name = "Order's \"Lines";
        String table = provider.quoteName(name);
        String field = provider.quoteName("New \"Name");
        assertEquals("\"Order's \"\"Lines\"", table);
        assertEquals("\"a.b\"", provider.quoteName("a.b"));
        assertThrows(IllegalArgumentException.class, () -> provider.quoteName(" "));
        assertThrows(IllegalArgumentException.class, () -> store.tableExists(""));
        assertFalse(store.tableExists(name));
        try (var context = store.beginTransactionContext()) {
            store.execSql(context, "create table " + table + " (" + field + " text)");
            store.execSql(context, "insert into " + table + " values ('one')");
            store.execSql(context, "create view Summary as select * from " + table);
            assertTrue(store.tableExists(context, "order's \"lines"));
            assertFalse(store.tableExists(context, "Summary"));
            assertTrue(store.viewExists(context, "SUMMARY"));
            assertFalse(store.viewExists(context, name));
            assertThrows(IllegalArgumentException.class, () -> store.viewExists(context, " "));
            String sql = "select " + provider.concat(field, "' two'") + " from " + table;
            assertEquals("one two", store.selectResult(context, sql, null));
            assertTrue(context.isActive());
            context.rollback();
        }
        assertFalse(store.tableExists(name));
        store.execSql("create table " + table + " (id integer)");
        assertTrue(store.tableExists(name));
    }
    /** SQLite stores both calendar dates and timestamps in DATETIME columns. */
    @Test
    void reloadsDateOnlyValuesIntoDateTimeColumns(@TempDir Path folder) throws SQLException {
        info.setConnectionString("Database=" + folder.resolve("dates.db"));
        store.execSql("create table Tasks (Id integer primary key, DueDate datetime)");
        String sql = "select DueDate from Tasks order by Id";
        var tbl = store.select(sql);
        assertEquals(LocalDateTime.class, tbl.findColumn("DueDate").type());
        store.execSql("insert into Tasks values (1, '2026-12-17'), (2, '2026-12-18 15:30:45'), (3, null)");
        assertEquals(3, store.selectTo(tbl, sql));
        assertEquals(LocalDateTime.of(2026, 12, 17, 0, 0), tbl.rows().get(0).get("DueDate"));
        assertEquals(LocalDateTime.of(2026, 12, 18, 15, 30, 45), tbl.rows().get(1).get("DueDate"));
        assertTrue(tbl.rows().get(2).isNull("DueDate"));
        assertEquals(LocalDate.of(2026, 12, 17), store.convertColumnValue(tbl.rows().get(0).get("DueDate"), LocalDate.class));
        assertThrows(IllegalArgumentException.class,
                () -> store.convertColumnValue(tbl.rows().get(1).get("DueDate"), LocalDate.class));
        store.execSql("insert into Tasks values (4, '2026-02-30')");
        var failure = assertThrows(TripousRuntimeException.class, () -> store.selectTo(tbl, sql));
        assertInstanceOf(IllegalArgumentException.class, failure.getCause());
    }
    /** The returned SQLite timestamp is UTC with one-second resolution. */
    @Test
    void readsServerTimeAsInstant() throws SQLException {
        info.setConnectionString("Database=:memory:");
        Instant before = Instant.now().minusSeconds(1);
        Instant server = store.getServerDateTime();
        assertFalse(server.isBefore(before));
        assertFalse(server.isAfter(Instant.now()));
        assertEquals(0, server.getNano());
    }

    //  ● List queries
    /** Only an actual top-level LIMIT conflicts with a framework limit. */
    @Test
    void recognizesTopLevelLimits() {
        assertEquals("select Id from Customer LIMIT 5; -- list",
                provider.applyRowLimit("select Id from Customer; -- list", 5));
        assertEquals("select 'limit' as Value LIMIT 5 -- limit is a comment",
                store.applyRowLimit("select 'limit' as Value -- limit is a comment", 5));
        String sql = "select :limit, \"limit\", [limit], `limit` from (select 1 limit 10) X";
        assertEquals(sql + " LIMIT 5 /* LIMIT 1 */", store.applyRowLimit(sql + " /* LIMIT 1 */", 5));
        assertThrows(IllegalStateException.class, () -> store.applyRowLimit("select 1 LiMiT 10", 5));
        assertThrows(IllegalArgumentException.class, () -> store.applyRowLimit("select 1", 0));
        assertThrows(IllegalArgumentException.class, () -> store.applyRowLimit("select 1", -1));
        assertThrows(IllegalArgumentException.class, () -> store.applyRowLimit(" ", 1));
    }
    /** Executes a list query and leaves the original SQL reusable without a limit. */
    @Test
    void appliesOnlyTheRequestedListLimit() throws SQLException {
        info.setConnectionString("Database=:memory:");
        String sql = "with t(n) as (select :limit union all select 2) select n from t order by n; -- list";
        var params = new SqlParams().add("limit", 1);
        try (var tbl = store.select(store.applyRowLimit(sql, 1), params);
             var tblFull = store.select(sql, params)) {
            assertEquals(1, tbl.rowCount());
            assertEquals(1L, tbl.rows().getFirst().get(0));
            assertEquals(2, tblFull.rowCount());
        }
    }
}
