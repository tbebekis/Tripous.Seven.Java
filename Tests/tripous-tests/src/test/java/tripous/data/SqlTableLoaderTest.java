/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.sql.SQLException;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises schema discovery and reloads with the actual SQLite JDBC driver. */
class SqlTableLoaderTest {
    private final SqlProvider provider = SqlProviders.sqlite();

    //  ● Private methods
    /** Runs one query inside the supplied transaction. */
    private int load(SqlTransactionContext context, DataTable tbl, String sql) throws SQLException {
        try (var command = provider.createCommand(context, sql, new SqlParams(), 5);
             var rows = command.statement().executeQuery()) {
            return SqlTableLoader.load(provider, tbl, rows);
        }
    }
    /** Creates a private test database that survives across queries in the same context. */
    private SqlTransactionContext begin() throws SQLException {
        var info = new DbConnectionInfo();
        info.setConnectionString("Database=:memory:");
        return provider.beginTransactionContext(info);
    }

    //  ● Metadata
    /** Copies and schema assignments keep independent property maps with shared values. */
    @Test
    void copiesExtendedProperties() {
        var tbl = new DataTable();
        var col = new DataColumn<>("Name", String.class);
        tbl.addColumn(col);
        Object value = new Object();
        tbl.extendedProperties().put("table", value);
        col.extendedProperties().put("column", value);
        var target = new DataTable();
        target.extendedProperties().put("old", 1);
        target.assign(tbl);
        for (var copy : List.of(tbl.clone(), tbl.copy(), target)) {
            assertSame(value, copy.extendedProperties().get("table"));
            assertFalse(copy.extendedProperties().containsKey("old"));
            assertSame(value, copy.findColumn(0).extendedProperties().get("column"));
            copy.extendedProperties().clear();
            copy.findColumn(0).extendedProperties().clear();
            assertEquals(1, tbl.extendedProperties().size());
            assertEquals(1, col.extendedProperties().size());
        }
    }

    //  ● Nullability
    /** A database constraint does not make a projected column required on later loads. */
    @Test
    void keepsProjectedColumnsNullable() throws SQLException {
        try (var context = begin(); var tbl = new MemTable()) {
            try (var command = context.activeConnection().createStatement()) {
                command.executeUpdate("create table T(Name text not null, Code text not null)");
                command.executeUpdate("insert into T values ('Italy', 'IT')");
            }
            assertEquals(0, load(context, tbl, "select Code from T where 0"));
            assertTrue(tbl.findColumn("Code").allowDbNull());
            assertEquals(1, load(context, tbl, "select Name, Name as Label from T"));
            var colName = tbl.findColumn("Name");
            assertTrue(colName.allowDbNull());
            assertTrue(tbl.findColumn("Label").allowDbNull());
            assertEquals(1, load(context, tbl, "select Code from T"));
            assertSame(colName, tbl.findColumn("Name"));
            assertNull(tbl.rows().getFirst().get("Name"));
            assertEquals("IT", tbl.rows().getFirst().get("Code"));
        }
    }
    /** An outer join can return null even when JDBC reports a required source column. */
    @Test
    void acceptsMissingOuterJoinValues() throws SQLException {
        try (var context = begin(); var tbl = new DataTable()) {
            try (var command = context.activeConnection().createStatement()) {
                command.executeUpdate("create table T(Id integer primary key, Name text not null)");
                command.executeUpdate("insert into T values (1, 'Italy')");
            }
            String sql = "select L.Id, R.Name from T L left join T R on R.Id = ";
            assertEquals(1, load(context, tbl, sql + "1"));
            assertEquals("Italy", tbl.rows().getFirst().get("Name"));
            assertEquals(1, load(context, tbl, sql + "0"));
            assertNull(tbl.rows().getFirst().get("Name"));
        }
    }
    /** A nullable source cannot relax an explicit constraint on the destination. */
    @Test
    void preservesRequiredDestinationColumn() throws SQLException {
        try (var context = begin(); var tbl = new MemTable()) {
            var colName = new DataColumn<>("Name", String.class);
            colName.setAllowDbNull(false);
            tbl.addColumn(colName);
            assertThrows(NoNullAllowedException.class, () -> load(context, tbl, "select null as Name"));
            assertFalse(colName.allowDbNull());
            assertFalse(tbl.isLoadingData());
            assertEquals(1, load(context, tbl, "select 'Italy' as Name"));
            assertSame(colName, tbl.findColumn("Name"));
        }
    }

    //  ● SQLite metadata
    /** Empty and all-null results cannot erase a previously inferred type or replace a column. */
    @Test
    void retainsColumnIdentityAcrossEmptyResults() throws SQLException {
        try (var context = begin(); var tbl = new DataTable()) {
            try (var command = context.activeConnection().createStatement()) {
                command.executeUpdate("create table T(id integer primary key, payload blob, note text)");
                command.executeUpdate("insert into T values (1,null,null),(2147483648,x'1234','A')");
            }
            String sql = "select id as k,payload,note,case when id>1 then 'Posted' end as state from T";
            assertEquals(0, load(context, tbl, sql + " where 0"));
            assertEquals(Long.class, tbl.findColumn("k").type());
            assertEquals(byte[].class, tbl.findColumn("payload").type());
            assertEquals(String.class, tbl.findColumn("note").type());
            var col = tbl.findColumn("state");
            assertEquals(Object.class, col.type());
            assertEquals(Object.class, col.extendedProperties().get("Tripous.InferredType"));
            assertEquals(2, load(context, tbl, sql + " order by id"));
            assertEquals(1L, tbl.rows().getFirst().get("k"));
            assertEquals(2147483648L, tbl.rows().getLast().get("k"));
            assertArrayEquals(new byte[]{0x12, 0x34}, (byte[]) tbl.rows().getLast().get("payload"));
            assertNull(tbl.rows().getFirst().get("state"));
            assertEquals("Posted", tbl.rows().getLast().get("state"));
            assertSame(col, tbl.findColumn("state"));
            assertEquals(Object.class, col.type());
            assertEquals(String.class, col.extendedProperties().get("Tripous.InferredType"));
            assertEquals(1, load(context, tbl, sql + " where id=1"));
            assertEquals(0, load(context, tbl, sql + " where 0"));
            assertSame(col, tbl.findColumn("state"));
            assertEquals(String.class, col.extendedProperties().get("Tripous.InferredType"));
            assertFalse(tbl.hasChanges());
        }
    }
    /** All rows contribute to type selection, including mixed SQLite storage classes. */
    @Test
    void observesAllValuesAndReservesAliases() throws SQLException {
        try (var context = begin(); var tbl = new DataTable()) {
            load(context, tbl, "select null as status,1 as price,2 as x,3 as x,4 as x1 "
                    + "union all select 'Posted',2.5,'abc',5,6");
            assertEquals(String.class, tbl.findColumn("status").type());
            assertEquals(BigDecimal.class, tbl.findColumn("price").type());
            assertEquals(new BigDecimal("2.5"), tbl.rows().getLast().get("price"));
            assertEquals(Object.class, tbl.findColumn("x").type());
            assertEquals("abc", tbl.rows().getLast().get("x"));
            assertEquals(3L, tbl.rows().getFirst().get("x2"));
            assertEquals(4L, tbl.rows().getFirst().get("x1"));
        }
    }

    //  ● Existing schema
    /** A failed numeric conversion cannot discard current rows or replace bound columns. */
    @Test
    void respectsPartialSchemaAndNestedLoading() throws SQLException {
        try (var context = begin(); var tbl = new MemTable("Customer")) {
            var col = new DataColumn<>("Id", Integer.class);
            tbl.addColumn(col);
            tbl.setKeyField("Id");
            var view = tbl.dataView();
            tbl.beginDataLoad();
            try {
                load(context, tbl, "select 'Maria' as name, 12 as id");
                assertTrue(tbl.isLoadingData());
            } finally {
                tbl.endDataLoad();
            }
            var row = tbl.rows().getFirst();
            assertEquals(12, row.get(col));
            assertEquals("Maria", row.get("name"));
            assertEquals(DataRowState.Unchanged, row.state());
            assertSame(col, tbl.findColumn(0));
            assertSame(view, tbl.dataView());
            for (var value : List.of("2147483648", "12.5")) {
                assertThrows(IllegalArgumentException.class,
                        () -> load(context, tbl, "select 1 as extra, " + value + " as id"));
                assertSame(row, tbl.rows().getFirst());
                assertNull(tbl.findColumn("extra"));
            }
            tbl.deleteRow(row);
            load(context, tbl, "select 13 as id");
            assertEquals(13, tbl.rows().getFirst().get(col));
            assertNull(tbl.rows().getFirst().get("name"));
            assertTrue(tbl.deletedRows().isEmpty());
            assertFalse(tbl.hasChanges());
        }
    }
}
