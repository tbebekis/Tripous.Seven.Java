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
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import tripous.TripousRuntimeException;

import java.nio.file.Path;
import java.sql.SQLException;
import java.util.Locale;
import java.util.NoSuchElementException;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/** Exercises list selection, filtering and persistence independently of the current item. */
class DataModuleListTest {
    private final DbConnectionInfo info = new DbConnectionInfo();
    private final ModuleDef definition = new ModuleDef();
    private final int previousLimit = Db.settings().defaultRowLimit();

    //  ● Fixtures
    /** Uses a private file unless a provider test explicitly selects a dedicated server. */
    @BeforeEach
    void prepare(@TempDir Path directory) {
        info.setName("List" + UUID.randomUUID());
        info.setConnectionString("Database=" + directory.resolve("list.db"));
        definition.setName("Customers");
        definition.setConnectionName(info.name());
        definition.table().setName("Customer");
        definition.table().addStringId();
        definition.table().addString("Name", 24);
        Db.settings().setDefaultRowLimit(400);
    }
    /** Releases registrations and restores the application limit even on failure. */
    @AfterEach
    void restore() {
        Db.settings().setDefaultRowLimit(previousLimit);
        Db.connections().remove(info.name());
        DbSchemas.remove(info.name());
    }
    /** Creates three customers whose names and keys sort differently. */
    private void populate(SqlStore store, String name) throws SQLException {
        store.execSql("insert into " + name + " values ('a', 'Alice', 0)");
        store.execSql("insert into " + name + " values ('b', 'Zoe', 1)");
        store.execSql("insert into " + name + " values ('c', 'Bob', 0)");
    }
    /** Registers and seeds the SQLite fixture. */
    private DataModule open() throws SQLException {
        Db.connections().add(info);
        var store = new SqlStore(info);
        store.execSql("create table Customer(Id text primary key, Name varchar(24) unique, IsActive integer)");
        populate(store, "Customer");
        return definition.create();
    }

    //  ● List definitions
    /** The first declaration wins even if a later declaration is named DEFAULT. */
    @Test
    void resolvesListDefinitions() throws SQLException {
        definition.selectList().add("ByName", "select Name from Customer");
        definition.selectList().add("DEFAULT", "select Id from Customer");
        try (var module = open()) {
            var selects = module.moduleDef().selectList();
            assertSame(selects.getFirst(), module.getListSelectDef(null));
            assertSame(selects.getFirst(), module.getListSelectDef(" "));
            assertSame(selects.getLast(), module.getListSelectDef("default"));
            assertThrows(NoSuchElementException.class, () -> module.getListSelectDef("Unknown"));
            selects.clear();
            assertThrows(IllegalStateException.class, () -> module.getListSelectDef(null));
        }
    }
    /** Suggestions are transient, while explicit filters are shared even when the UI hides them. */
    @Test
    void resolvesAndValidatesFilters() throws SQLException {
        try (var module = open()) {
            var select = module.getListSelectDef(null).setUseFilters(false);
            var suggested = module.getListFilterDefinitions(select);
            assertTrue(suggested.containsName("Name"));
            assertNotSame(suggested, module.getListFilterDefinitions(select));
            assertTrue(select.filterDefs().isEmpty());
            select.addFilter("IsActive", "IsActive", DataFieldType.Boolean);
            assertSame(select.filterDefs(), module.getListFilterDefinitions(select));
            select.addFilter("Name", "Name", DataFieldType.Boolean);
            assertThrows(IllegalStateException.class, () -> module.getListFilterDefinitions(select));
            assertThrows(NullPointerException.class, () -> module.getListFilterDefinitions(null));
        }
    }

    //  ● List selection
    /** An empty call preserves the rows and clears stale results even when fallback SQL exists. */
    @Test
    void handlesEmptyInputAndSelectionFailures() throws SQLException {
        try (var module = open()) {
            var tblList = module.listTable();
            tblList.sqls().setSelectSql("select Id from Customer where 1=0");
            assertEquals(3, module.listSelect("select Id from Customer"));
            assertEquals(3, module.lastTableSetResult().rowCount());
            assertEquals(0, module.listSelect(" "));
            assertNull(module.lastTableSetResult());
            assertEquals(0, module.listSelect((String) null));
            assertEquals(3, tblList.rowCount());
            var failure = assertThrows(SQLException.class, () -> module.listSelect("select * from MissingTable"));
            assertSame(failure, module.lastTableSetResult().exception());
            assertEquals(TableSetResultStatus.ListSelectFailed, module.lastTableSetResult().status());
            assertThrows(NullPointerException.class, () -> module.listSelect((SelectDef) null));
            assertNull(module.lastTableSetResult());
            assertThrows(NullPointerException.class, () -> module.listSelect(null, new SqlFilterDefs()));
        }
    }
    /** Both paths reject an explicit list limit before the SELECT can be nested. */
    @Test
    void rejectsExplicitLimit() throws SQLException {
        try (var module = open()) {
            var select = new SelectDef().setSqlText("select Name from Customer limit 2");
            var filters = new SqlFilterDefs();
            filters.add("Name").setValue("Bob");
            assertThrows(IllegalStateException.class, () -> module.listSelect(select));
            assertEquals(3, module.listSelect("select Name from Customer"));
            assertThrows(IllegalStateException.class, () -> module.listSelect(select, filters));
            assertNull(module.lastTableSetResult());
            assertEquals(3, module.listTable().rowCount());
        }
    }
    /** Only the outer sort moves. Window numbering still includes the filtered-out rows. */
    @Test
    void preservesNestedOrdering() throws SQLException {
        try (var module = open()) {
            Db.settings().setDefaultRowLimit(1);
            var select = new SelectDef().setSqlText("""
                    select C.Id, C.Name as Customer, C.IsActive,
                           row_number() over (order by C.Name) as PositionNumber
                    from (select * from Customer order by Id desc) C
                    where 'order by' = 'order by'
                    order -- ignore ORDER BY Id
                    by C.Name desc, C.Id; -- end
                    """);
            var filters = new SqlFilterDefs();
            filters.add("IsActive", "IsActive", DataFieldType.Integer).setValue(0);
            assertEquals(1, module.listSelect(select, filters));
            var row = module.listTable().rows().getFirst();
            assertEquals("Bob", row.get("Customer"));
            assertEquals(2, ((Number) row.get("PositionNumber")).intValue());
        }
    }

    //  ● List editing
    /** A failed update rolls back the preceding deletion and leaves edits available for correction. */
    @Test
    void rollsBackAndRetriesListChanges() throws SQLException {
        try (var module = open()) {
            var tblList = module.listTable();
            var item = module.itemTable().addNewRow();
            item.set("Name", "Pending");
            module.listSelect("select Id, Name from Customer order by Id");
            tblList.rows().getFirst().remove();
            var row = tblList.rows().getFirst();
            row.set("Name", "Bob");
            var missing = assertThrows(IllegalStateException.class, module::listSave);
            assertSame(missing, module.lastTableSetResult().exception());
            tblList.sqls().setDeleteRowSql("delete from Customer where Id=:Id");
            tblList.sqls().setUpdateRowSql("update Customer set Name=:Name where Id=:Id");
            tblList.sqls().setInsertRowSql("insert into Customer(Id, Name) values (:Id, :Name)");
            var failure = assertThrows(SQLException.class, module::listSave);
            assertSame(failure, module.lastTableSetResult().exception());
            assertEquals(TableSetResultStatus.ListSaveFailed, module.lastTableSetResult().status());
            assertEquals("Alice", module.store().stringResult("select Name from Customer where Id='a'"));
            assertTrue(tblList.hasChanges());
            row.set("Name", "Alice");
            var added = tblList.addNewRow();
            added.set("Id", "d");
            added.set("Name", "Zoe");
            module.listSave();
            assertEquals(TableSetResultStatus.Success, module.lastTableSetResult().status());
            assertFalse(tblList.hasChanges());
            assertEquals("Alice", module.store().stringResult("select Name from Customer where Id='b'"));
            assertEquals("Zoe", module.store().stringResult("select Name from Customer where Id='d'"));
            assertEquals(DataRowState.Added, item.state());
            assertEquals("Pending", item.get("Name"));
        }
    }
    /** A failure during acceptance leaves the confirmed database change distinguishable from rollback. */
    @Test
    void reportsAcceptanceFailureAfterCommit() throws SQLException {
        try (var module = open()) {
            module.listSelect("select Id, Name from Customer where Id='a'");
            var tblList = module.listTable();
            tblList.sqls().setUpdateRowSql("update Customer set Name=:Name where Id=:Id");
            tblList.rows().getFirst().set("Name", "Changed");
            var cause = new IllegalStateException("Acceptance failed");
            tblList.addTableListener(event -> {
                if (event.kind() == DataTableEvent.Kind.ChangesAccepting) {
                    throw cause;
                }
            });
            assertSame(cause, assertThrows(IllegalStateException.class, module::listSave));
            assertEquals(TableSetResultStatus.AfterCommitFailed, module.lastTableSetResult().status());
            assertSame(cause, module.lastTableSetResult().exception());
            assertEquals("Changed", module.store().stringResult("select Name from Customer where Id='a'"));
        }
    }
    /** The store prepares a single JDBC statement without altering quoted semicolons. */
    @Test
    void preparesPostgreSqlTerminator() {
        info.setDbServerType(DbServerType.PostgreSql);
        var store = new SqlStore(info);
        assertEquals("select $$;$$ LIMIT 2 -- end;\n", store.applyRowLimit("select $$;$$; -- end;", 2));
    }
    /** Simulates an unusual checked failure after the transaction was already committed. */
    @Test
    void retainsConfirmedCommitStatus() throws SQLException {
        try (var module = open()) {
            var cause = new Exception("After commit");
            module.tableSet = new TableSet(module.store(), module.listTable(), module.itemTable()) {
                /** Reports the confirmed transaction without repeating the write. */
                @Override
                public TableSetResult listSave() {
                    return new TableSetResult(TableSetResultStatus.AfterCommitFailed, null, cause);
                }
            };
            var failure = assertThrows(TripousRuntimeException.class, module::listSave);
            assertSame(cause, failure.getCause());
            assertSame(cause, module.lastTableSetResult().exception());
            assertEquals(TableSetResultStatus.AfterCommitFailed, module.lastTableSetResult().status());
        }
    }

    //  ● Provider integration
    /** Runs the same ordered, filtered and editable list on each dedicated fixture connection. */
    @ParameterizedTest
    @EnumSource(DbServerType.class)
    void selectsAndSavesList(DbServerType type) throws SQLException {
        if (type != DbServerType.Sqlite) {
            String key = "TRIPOUS_TEST_" + type.name().toUpperCase(Locale.ROOT) + "_MODULE_CONNECTION_STRING";
            String source = System.getenv(key);
            assumeTrue(source != null && !source.isBlank(), key + " is not configured.");
            info.setDbServerType(type);
            info.setConnectionString(source);
        }
        Db.connections().add(info);
        var store = new SqlStore(info);
        String name = "TPL" + UUID.randomUUID().toString().replace("-", "").substring(0, 12).toUpperCase(Locale.ROOT);
        String text = type == DbServerType.Oracle ? "varchar2(24 char)" : "varchar(24)";
        definition.table().setName(name);
        store.execSql("create table " + name + "(Id " + text + " primary key, Name " + text + ", IsActive integer)");
        try {
            populate(store, name);
            try (var module = definition.create()) {
                checkSelection(module, name);
                checkEditing(module, name);
            }
        } finally {
            store.execSql("drop table " + name);
        }
    }
    /** Applies filters to projected aliases before sorting and limiting, with no implicit filter values. */
    private void checkSelection(DataModule module, String name) throws SQLException {
        Db.settings().setDefaultRowLimit(1);
        var tblList = module.listTable();
        var select = new SelectDef().setSqlText("select C.Id, C.Name as Customer from " + name
                + " C order by C.Name; -- list");
        select.addFilter("Customer").setValue("Zoe");
        assertEquals(1, module.listSelect(select));
        assertEquals("Alice", tblList.rows().getFirst().get("Customer"));
        var filters = new SqlFilterDefs();
        var filter = filters.add("Customer").setConditionOp(ConditionOp.Contains).setValue("o");
        assertEquals(1, module.listSelect(select, filters));
        assertEquals("Bob", tblList.rows().getFirst().get("Customer"));
        filter.setValue("oe");
        assertEquals(1, module.listSelect(select, filters));
        assertEquals("Zoe", tblList.rows().getFirst().get("Customer"));
        filter.setValue("O'Reilly");
        assertEquals(0, module.listSelect(select, filters));
        assertEquals(1, module.listSelect(select, null));
        assertEquals(1, module.listSelect(select, new SqlFilterDefs()));
        assertSame(tblList, module.listTable());
        assertEquals("Alice", tblList.rows().getFirst().get("Customer"));
    }
    /** Checks parameter binding, cancellation and explicit list SQL while an item is pending. */
    private void checkEditing(DataModule module, String name) throws SQLException {
        var item = module.itemTable().addNewRow();
        item.set("Name", "Pending");
        String sql = "select Id, Name from " + name + " where Id=:Id";
        assertEquals(1, module.listSelect(sql, new SqlParams().add("Id", "b")));
        var result = module.lastTableSetResult();
        var tblList = module.listTable();
        var row = tblList.rows().getFirst();
        assertEquals("Zoe", row.get("Name"));
        row.set("Name", "Discard");
        module.listCancel();
        assertSame(result, module.lastTableSetResult());
        assertEquals("Zoe", row.get("Name"));
        assertFalse(tblList.hasChanges());
        tblList.sqls().setUpdateRowSql("update " + name + " set Name=:Name where Id=:Id");
        row.set("Name", "O'Reilly");
        module.listSave();
        assertFalse(tblList.hasChanges());
        assertEquals("O'Reilly", module.store().stringResult("select Name from " + name + " where Id='b'"));
        assertEquals(DataRowState.Added, item.state());
        assertEquals("Pending", item.get("Name"));
    }
}
