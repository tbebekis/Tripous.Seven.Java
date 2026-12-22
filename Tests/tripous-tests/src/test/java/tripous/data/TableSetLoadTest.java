/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises one-transaction item loading with real SQLite queries. */
class TableSetLoadTest {
    private final MemTable tblList = new MemTable("List");
    private final MemTable tblItem = new MemTable("OrderHeader");
    private final MemTable tblLines = new MemTable("OrderLine");
    private SqlStore store;
    private TableSet set;

    //  ● Fixtures
    /** Registers the relation explicitly, without relying on matching key names. */
    @BeforeEach
    void open(@TempDir Path directory) throws SQLException {
        var info = new DbConnectionInfo();
        info.setConnectionString("Database=" + directory.resolve("orders.db"));
        store = new SqlStore(info);
        store.execSql("create table OrderHeader(Id text primary key, Name text)");
        store.execSql("insert into OrderHeader values ('A','First'),('B','Other')");
        store.execSql("create table OrderLine(Id integer primary key, OrderId text, Active integer)");
        tblItem.addColumn(new DataColumn<>("Id", String.class));
        tblItem.addColumn(new DataColumn<>("Name", String.class));
        tblItem.sqls().setSelectRowSql("select Id, Name from OrderHeader where Id=:Id");
        tblLines.addColumn(new DataColumn<>("Id", Integer.class));
        tblLines.addColumn(new DataColumn<>("OrderId", String.class));
        tblLines.sqls().setSelectSql("select OrderId, Id from OrderLine order by Id");
        tblItem.details().add(tblLines, tblItem.findColumn("Id"), tblLines.findColumn("OrderId"));
        tblItem.setDetailsActive(true);
        set = new TableSet(store, tblList, tblItem);
    }
    /** Closes the work tables after each query scenario. */
    @AfterEach
    void close() {
        tblLines.close();
        tblItem.close();
        tblList.close();
    }
    /** Checks that a failure or missing item left no stale data or load suspension. */
    private void checkEmpty() {
        for (var tbl : tblItem.getTreeAsFlatList()) {
            assertEquals(0, tbl.rowCount());
            assertNull(tbl.currentRow());
            assertFalse(tbl.eventsDisabled());
            assertFalse(tbl.isLoadingData());
            assertFalse(tbl.hasChanges());
        }
    }

    //  ● Tree loading
    /** All 205 parent rows feed three parameter batches even when the view shows one parent. */
    @Test
    void loadsThreeLevelsWithFiveQueries() throws SQLException {
        store.execSql("with recursive N(X) as (values(1) union all select X+1 from N where X<205) "
                + "insert into OrderLine select X,'A',1 from N");
        store.execSql("insert into OrderLine values(206,'B',1)");
        store.execSql("create table OrderPart(Id integer primary key, LineId integer)");
        store.execSql("insert into OrderPart select 2147483647+Id, Id from OrderLine");
        var def = new TableDef();
        def.setName("OrderPart");
        def.addInt64Id();
        def.addInteger("LineId");
        def.addInteger("NextLine").setExpression("LineId + 1");
        def.addJoin("LineId", "OrderLine", "L").addString("OrderId");
        try (var tblParts = def.createDescriptorTable()) {
            tblParts.sqls().assignFrom(def.buildSql(store.oidMode()));
            tblParts.setDetailField("LineId");
            tblLines.details().add(tblParts);
            var statements = new ArrayList<String>();
            boolean previous = Db.settings().logSqlStatements();
            TableSetResult result;
            try {
                Db.settings().setLogSqlStatements(true);
                result = SqlStore.captureSqlStatements(() -> set.load("A"), statements::add);
            } finally {
                Db.settings().setLogSqlStatements(previous);
            }
            assertNull(result.exception(), () -> String.valueOf(result.exception()));
            assertEquals(new TableSetResult(TableSetResultStatus.Success, "A", null), result);
            assertEquals(List.of(1L, 1L, 100L, 100L, 5L), statements.stream()
                    .map(sql -> sql.chars().filter(ch -> ch == '?').count()).toList());
            assertEquals(205, tblLines.rowCount());
            assertEquals(205, tblParts.rowCount());
            assertEquals(1, tblParts.dataView().rows().size());
            assertEquals(2147483648L, tblParts.currentRow().get("Id"));
            tblLines.dataView().moveTo(204);
            assertEquals(205, tblParts.currentRow().get("LineId"));
            assertEquals(206, tblParts.currentRow().get("NextLine"));
            assertEquals("A", tblParts.currentRow().get("L__OrderId"));
            assertFalse(set.hasChanges());
            assertEquals(TableSetResultStatus.Success, set.load("B").status());
            assertEquals(1, tblParts.rowCount());
            assertEquals(206, tblParts.currentRow().get("LineId"));
            assertEquals(TableSetResultStatus.NotFound, set.load("missing").status());
            checkEmpty();
        }
    }
    /** A pre-existing OR filter and sort survive the master restriction and duplicate joins. */
    @Test
    void preservesFilterOrderAndDistinctKeys() throws SQLException {
        store.execSql("insert into OrderLine values (1,'A',1),(2,'A',0),(3,'A',2),(4,'B',1)");
        tblLines.sqls().setSelectSql("select OrderId, Id from OrderLine cross join (select 1 union all select 2) D "
                + "where Active=1 or Active=2 order by Id desc");
        assertEquals(TableSetResultStatus.Success, set.load("A").status());
        assertEquals(List.of(3, 1), tblLines.rows().stream().map(row -> row.get("Id")).toList());
        assertEquals("A", tblLines.currentRow().get("OrderId"));
        assertTrue(tblLines.rows().stream().allMatch(row -> row.state() == DataRowState.Unchanged));
    }
    /** Invalid identifiers discard edits without touching the list. An absent master skips detail SQL. */
    @Test
    void clearsOnlyItemTree() {
        tblList.addColumn(new DataColumn<>("Name", String.class));
        var pending = tblList.addNewRow();
        assertEquals(TableSetResultStatus.Success, set.load("A").status());
        tblItem.currentRow().set("Name", "Changed");
        assertEquals(TableSetResultStatus.InvalidId, set.load(null).status());
        checkEmpty();
        assertEquals(TableSetResultStatus.InvalidId, set.load("  ").status());
        tblLines.sqls().setSelectSql("");
        assertEquals(new TableSetResult(TableSetResultStatus.NotFound, "unknown", null), set.load("unknown"));
        checkEmpty();
        assertSame(pending, tblList.currentRow());
        assertTrue(tblList.hasChanges());
    }

    /** A nonstandard 64-bit key is passed unchanged to the item query and the detail restriction. */
    @Test
    void loadsLongMasterKeyAndReadOnlyDetail() throws SQLException {
        store.execSql("create table Invoice(InvoiceId integer primary key)");
        store.execSql("create table InvoiceLine(Id integer primary key, ParentId integer)");
        store.execSql("insert into Invoice values(2147483648)");
        store.execSql("insert into InvoiceLine values(7,2147483648)");
        try (var tblInvoice = new MemTable("Invoice"); var tblDetail = new MemTable("InvoiceLine")) {
            tblInvoice.setKeyField("InvoiceId");
            tblInvoice.addColumn(new DataColumn<>("InvoiceId", Long.class));
            tblInvoice.sqls().setSelectRowSql("select InvoiceId from Invoice where InvoiceId=:InvoiceId");
            var colId = new DataColumn<>("Id", Integer.class);
            colId.setReadOnly(true);
            tblDetail.addColumn(colId);
            tblDetail.addColumn(new DataColumn<>("ParentId", Long.class));
            tblDetail.sqls().setSelectSql("select ParentId, Id from InvoiceLine");
            tblInvoice.details().add(tblDetail, tblInvoice.findColumn("InvoiceId"), tblDetail.findColumn("ParentId"));
            var invoices = new TableSet(store, tblList, tblInvoice);
            long id = 2147483648L;
            assertEquals(new TableSetResult(TableSetResultStatus.Success, id, null), invoices.load(id));
            assertEquals(id, tblInvoice.currentRow().get("InvoiceId"));
            assertEquals(id, tblDetail.currentRow().get("ParentId"));
            assertEquals(7, tblDetail.currentRow().get(colId));
            assertFalse(invoices.hasChanges());
        }
    }
    /** Null and repeated parent values do not create extra query parameters. */
    @Test
    void usesDistinctNonNullMasterValues() throws SQLException {
        store.execSql("insert into OrderLine values(1,'A',1),(2,'A',1),(3,'A',null)");
        store.execSql("create table Flag(Id integer primary key, ValueId integer)");
        store.execSql("insert into Flag values (7,1),(8,null)");
        tblLines.addColumn(new DataColumn<>("Active", Integer.class));
        tblLines.sqls().setSelectSql("select * from OrderLine order by Id");
        try (var tblFlags = new MemTable("Flag")) {
            tblFlags.addColumn(new DataColumn<>("Id", Integer.class));
            tblFlags.addColumn(new DataColumn<>("ValueId", Integer.class));
            tblFlags.sqls().setSelectSql("select * from Flag");
            tblLines.details().add(tblFlags, tblLines.findColumn("Active"), tblFlags.findColumn("ValueId"));
            var statements = new ArrayList<String>();
            boolean previous = Db.settings().logSqlStatements();
            try {
                Db.settings().setLogSqlStatements(true);
                var result = SqlStore.captureSqlStatements(() -> set.load("A"), statements::add);
                assertEquals(TableSetResultStatus.Success, result.status());
            } finally {
                Db.settings().setLogSqlStatements(previous);
            }
            assertEquals(3, statements.size());
            assertEquals(1, statements.getLast().chars().filter(ch -> ch == '?').count());
            assertEquals(1, tblFlags.rowCount());
            assertEquals(7, tblFlags.currentRow().get("Id"));
        }
    }

    //  ● Failure handling
    /** A failing sub-detail releases the connection and clears all partially loaded tables. */
    @Test
    void releasesTransactionAndAllowsRetry() throws SQLException {
        store.execSql("insert into OrderLine values (1,'A',1)");
        try (var tblParts = new MemTable("OrderPart")) {
            tblParts.addColumn(new DataColumn<>("Id", Integer.class));
            tblParts.addColumn(new DataColumn<>("LineId", Integer.class));
            tblParts.setDetailField("LineId");
            tblParts.sqls().setSelectSql("select Id, LineId from OrderPart");
            tblLines.details().add(tblParts);
            var result = set.load("A");
            assertEquals(TableSetResultStatus.LoadFailed, result.status());
            assertEquals("A", result.id());
            assertInstanceOf(SQLException.class, result.exception());
            checkEmpty();
            store.execSql("create table OrderPart(Id integer primary key, LineId integer)");
            assertEquals(TableSetResultStatus.Success, set.load("A").status());
            assertEquals(1, tblLines.rowCount());
        }
    }
    /** A missing detail key is invalid even for an empty projection. */
    @Test
    void rejectsMissingOrNullKey() throws SQLException {
        tblLines.sqls().setSelectSql("select OrderId from OrderLine");
        assertEquals(TableSetResultStatus.LoadFailed, set.load("A").status());
        checkEmpty();
        store.execSql("insert into OrderLine values (1,'A',1)");
        tblLines.sqls().setSelectSql("select null as Id, OrderId from OrderLine");
        assertEquals(TableSetResultStatus.LoadFailed, set.load("A").status());
        checkEmpty();
    }
    /** Missing SQL and ambiguous master results cannot leave a partial item. */
    @Test
    void rejectsInvalidStatements() {
        tblItem.sqls().setSelectRowSql("");
        assertEquals(TableSetResultStatus.LoadFailed, set.load("A").status());
        tblItem.sqls().setSelectRowSql("select Id, Name from OrderHeader where :Id is not null");
        assertEquals(TableSetResultStatus.LoadFailed, set.load("A").status());
        checkEmpty();
        tblItem.sqls().setSelectRowSql("select Id from OrderHeader where Id=:Id");
        tblLines.sqls().setSelectSql("");
        assertEquals(TableSetResultStatus.LoadFailed, set.load("A").status());
        checkEmpty();
    }
    /** Deferred validation failures honor the caller's outer event suspension. */
    @Test
    void restoresNotificationsAfterConstraintFailure() throws SQLException {
        store.execSql("insert into OrderLine values (1,'A',1)");
        tblLines.findColumn("OrderId").setAllowDbNull(false);
        tblLines.sqls().setSelectSql("select Id, null as OrderId from OrderLine");
        tblItem.setEventsDisabled(true);
        try {
            var result = set.load("A");
            assertEquals(TableSetResultStatus.LoadFailed, result.status());
            assertInstanceOf(NoNullAllowedException.class, result.exception());
            assertTrue(tblItem.eventsDisabled());
            assertTrue(tblLines.eventsDisabled());
        } finally {
            tblItem.setEventsDisabled(false);
        }
        checkEmpty();
    }
}
