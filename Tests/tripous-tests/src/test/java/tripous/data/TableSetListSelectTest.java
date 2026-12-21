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

import static org.junit.jupiter.api.Assertions.*;

/** Exercises list loading through SqlStore and SQLite. */
class TableSetListSelectTest {
    //  ● Fixtures
    /** Creates a store for an isolated SQLite database. */
    private static SqlStore store(String database) {
        var info = new DbConnectionInfo();
        info.setConnectionString("Database=" + database);
        return new SqlStore(info);
    }

    //  ● List loading
    /** Explicit SQL takes precedence while blank input reuses the configured statement. */
    @Test
    void replacesRowsAndKeepsItemChanges() {
        try (var tblList = new MemTable(); var tblItem = new MemTable()) {
            var set = new TableSet(store(":memory:"), tblList, tblItem);
            tblItem.addColumn(new DataColumn<>("Name", String.class));
            var item = tblItem.addNewRow();
            item.set("Name", "Pending");
            tblList.sqls().setSelectSql("select 'Italy' as Name union all select 'Greece'");
            assertEquals(new TableSetResult(TableSetResultStatus.Success, null, null, 2), set.listSelect(" "));
            assertEquals(2, tblList.rows().size());
            var result = set.listSelect("select :Name as Name", new SqlParams().add("Name", "France"));
            assertEquals(new TableSetResult(TableSetResultStatus.Success, null, null, 1), result);
            assertEquals(1, tblList.rows().size());
            assertEquals("France", tblList.currentRow().get("Name"));
            assertFalse(tblList.hasChanges());
            assertEquals(new TableSetResult(TableSetResultStatus.Success, null, null),
                    set.listSelect("select 'Greece' as Name where 0"));
            assertTrue(tblList.rows().isEmpty());
            assertNull(tblList.currentRow());
            assertEquals(2, set.listSelect(null).rowCount());
            assertFalse(tblList.eventsDisabled());
            assertSame(item, tblItem.currentRow());
            assertEquals("Pending", item.get("Name"));
            assertTrue(set.hasChanges());
        }
    }
    /** Missing SQL leaves the list untouched. A failed query releases only its own suspension. */
    @Test
    void reportsMissingAndInvalidSql() {
        try (var tblList = new MemTable(); var tblItem = new MemTable()) {
            var set = new TableSet(store(":memory:"), tblList, tblItem);
            assertEquals(1, set.listSelect("select 1 as N").rowCount());
            var row = tblList.currentRow();
            assertEquals(new TableSetResult(TableSetResultStatus.ListSelectSqlEmpty, null, null),
                    set.listSelect(""));
            assertSame(row, tblList.currentRow());
            tblList.setEventsDisabled(true);
            try {
                var result = set.listSelect("select * from MissingTable");
                assertEquals(TableSetResultStatus.ListSelectFailed, result.status());
                assertInstanceOf(SQLException.class, result.exception());
                assertEquals(0, result.rowCount());
                assertTrue(tblList.eventsDisabled());
            } finally {
                tblList.setEventsDisabled(false);
            }
            assertFalse(tblList.eventsDisabled());
            assertFalse(tblList.isBatch());
        }
    }
    /** Only an explicit list constraint rejects a subsequent projection that omits Name. */
    @Test
    void keepsColumnsAndHonorsExplicitNullability(@TempDir Path directory) throws SQLException {
        var store = store(directory.resolve("list.db").toString());
        store.execSql("create table Customer(Id text primary key, Name text not null, Code text not null)");
        store.execSql("insert into Customer values ('1', 'Alice', 'A')");
        try (var tblList = new MemTable(); var tblItem = new MemTable()) {
            var set = new TableSet(store, tblList, tblItem);
            String names = "select Id, Name from Customer";
            String codes = "select Id, Code from Customer";
            assertEquals(1, set.listSelect(names).rowCount());
            var colName = tblList.findColumn("Name");
            assertEquals(1, set.listSelect(codes).rowCount());
            assertSame(colName, tblList.findColumn("Name"));
            assertNull(tblList.currentRow().get("Name"));
            assertEquals("A", tblList.currentRow().get("Code"));
            assertEquals(1, set.listSelect(names).rowCount());
            colName.setAllowDbNull(false);
            var result = set.listSelect(codes);
            assertEquals(TableSetResultStatus.ListSelectFailed, result.status());
            assertInstanceOf(NoNullAllowedException.class, result.exception());
            assertFalse(tblList.eventsDisabled());
            assertFalse(tblList.isLoadingData());
            assertEquals(1, set.listSelect(names).rowCount());
        }
    }
}
