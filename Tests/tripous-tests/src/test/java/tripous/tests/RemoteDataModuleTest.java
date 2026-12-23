/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.tests;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tripous.*;
import tripous.data.*;
import tripous.remoteops.*;

import java.nio.file.Path;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises registered module operations across independent requests against private SQLite files. */
public class RemoteDataModuleTest {
    private final ModuleDef definition = new ModuleDef();
    private final DbConnectionInfo info = new DbConnectionInfo();
    private final String stamp = UUID.randomUUID().toString();
    private SqlStore store;

    /** Fails after a confirmed commit to distinguish persistence from request success. */
    public static class RemoteAfterCommitModule extends DataModule {
        //  ● Transaction callbacks
        /** Simulates an application error after SQLite confirms the commit. */
        @Override
        protected void tableSetTransactionStageCommit(TransactionEventArgs args) throws SQLException {
            if (args.stage() == TransactionStage.Commit && args.execTime() == ExecTime.After) {
                throw new SQLException("Post-commit failure");
            }
        }
    }

    /** Simulates cleanup failure after releasing the real module resources. */
    public static class RemoteCloseFailureModule extends DataModule {
        //  ● Lifecycle
        /** Fails after the module has cleared its operation state. */
        @Override
        public void close() {
            super.close();
            throw new IllegalStateException("Cleanup failure");
        }
    }

    /** Combines a failed post-commit callback with a later cleanup failure. */
    public static class RemoteDoubleFailureModule extends RemoteAfterCommitModule {
        //  ● Lifecycle
        /** Raises a different error from the transaction callback. */
        @Override
        public void close() {
            super.close();
            throw new IllegalStateException("Cleanup failure");
        }
    }

    //  ● Fixtures
    /** Defines a versioned customer module, one registered query and one summary provider. */
    @BeforeEach
    void prepare(@TempDir Path directory) throws SQLException {
        RemOp.initialize();
        info.setName("Remote" + UUID.randomUUID());
        info.setConnectionString("Database=" + directory.resolve("remote.db"));
        Db.connections().add(info);
        store = new SqlStore(info);
        store.execSql("create table Customer (Id text primary key, Caption text unique, Stamp text not null)");
        store.execSql("insert into Customer values ('C1', 'Alice', :Stamp)", new SqlParams().add("Stamp", stamp));
        definition.setName(info.name());
        definition.setConnectionName(info.name());
        definition.setRowVersionFieldName("Stamp");
        definition.table().setName("Customer");
        definition.table().addStringId();
        definition.table().addString("Caption", 40).setDefaultValue("New customer");
        definition.table().addString("Stamp", 36);
        definition.factBoxes().findOrAdd("Info").setProviderClassName(ItemInfoFactBoxProvider.class.getName());
        var select = definition.selectList().add("ByName", "select Id, Caption from Customer order by Caption");
        select.addFilter("Search", "Caption", DataFieldType.String, BoolOp.And, ConditionOp.Contains, "Caption");
        DataRegistry.modules().add(definition);
    }
    /** Removes only the registrations owned by this test. */
    @AfterEach
    void restore() {
        DataRegistry.modules().remove(definition);
        Db.connections().remove(info.name());
        DbSchemas.remove(info.name());
    }
    /** Builds a request with an independent operation and record identity. */
    private RemoteRequest request(String operation) {
        var request = new RemoteRequest();
        request.setId(UUID.randomUUID().toString());
        request.setOperationName("DataModule." + operation);
        request.setParam("ModuleName", definition.name());
        return request;
    }
    /** Dispatches a JSON request and checks that even null status survives the response boundary. */
    private RemoteResponse send(RemoteRequest request) {
        var response = RemoteOperations.execute(Json.deserialize(Json.serialize(request), RemoteRequest.class));
        var packet = Json.deserialize(Json.serialize(response.toJsonObject()), Map.class);
        assertTrue(packet.containsKey("TableSetResultStatus"), response.errorText());
        assertEquals(response.findResult("TableSetResultStatus"), packet.get("TableSetResultStatus"));
        return response;
    }
    /** Extracts the typed packet only after successful execution. */
    private JsonDataModule packet(RemoteResponse response) {
        assertTrue(response.isSuccess(), response.errorText());
        return assertInstanceOf(JsonDataModule.class, response.findResult("DataModule"));
    }
    /** Starts a new item in an independent request. */
    private JsonDataModule draft(String caption) {
        var item = packet(send(request("Insert")));
        assertEquals(DataMode.Insert.value(), item.state());
        var row = item.tables().getFirst().rows().getFirst();
        assertEquals("New customer", row.data()[1]);
        row.data()[1] = caption;
        return item;
    }

    //  ● Metadata and reads
    /** Uses only the host context to authorize module construction. */
    @Test
    void enforcesAccess() {
        definition.setSecurityLevel(UserLevel.Admin);
        var request = request("Initialize");
        request.setParam("UserContext", Map.of("UserLevel", "Admin"));
        var denied = send(request);
        assertFalse(denied.isSuccess());
        assertNull(denied.findResult("TableSetResultStatus"));
        var admin = AppUser.builder().userLevel(EnumSet.of(UserLevel.Admin)).build();
        var result = packet(RemoteOperations.execute(request, new UserContext(admin)));
        assertEquals(definition.name(), result.name());
        request.setParam("ModuleName", " ");
        assertFalse(send(request).isSuccess());
    }
    /** Passes the initial typed packet to the row-default adapter under its legacy name. */
    @Test
    void readsDefaults() throws SQLException {
        var initial = send(request("Initialize"));
        var item = packet(initial);
        assertNull(initial.findResult("TableSetResultStatus"));
        assertTrue(item.tables().getFirst().rows().isEmpty());
        var defaults = request("GetRowDefaults");
        defaults.setParam("TableName", "Customer");
        defaults.setParam("Packet", item);
        for (var response : List.of(RemoteOperations.execute(defaults), send(defaults))) {
            assertTrue(response.isSuccess(), response.errorText());
            var table = assertInstanceOf(JsonDataTable.class, response.findResult("Table"));
            assertEquals("New customer", table.rows().getFirst().data()[1]);
        }
        assertEquals(1, store.integerResult("select count(*) from Customer", -1));
    }
    /** Applies registered filters and returns the resolved query name. */
    @Test
    void selectsRows() {
        var select = request("SelectList");
        select.setParam("SelectName", "byname");
        select.setParam("Filters", List.of(Map.of("Name", "Search", "Value", "lic")));
        var response = send(select);
        assertTrue(response.isSuccess(), response.errorText());
        assertEquals("ByName", response.findResult("SelectName"));
        var table = assertInstanceOf(JsonDataTable.class, response.findResult("Table"));
        assertEquals("Alice", table.rows().getFirst().data()[1]);
        select.setParam("Filters", List.of(Map.of("Name", "Search", "Value", "missing")));
        assertTrue(((JsonDataTable) send(select).findResult("Table")).rows().isEmpty());
        select.setParam("Filters", List.of(Map.of("Name", "Unknown", "Value", "Alice")));
        assertFalse(send(select).isSuccess());
    }
    /** Prefers KeyValue and falls back to Id for a blank key. */
    @Test
    void loadsFactBoxes() {
        var request = request("GetFactBoxes");
        request.setParam("KeyValue", "C1");
        request.setParam("Id", "missing");
        var first = send(request);
        assertTrue(first.isSuccess(), first.errorText());
        assertEquals(1, first.findResult("FactBoxCount"));
        var box = (JsonItemFactBox) ((List<?>) first.findResult("FactBoxes")).getFirst();
        assertEquals("C1", ((Map<?, ?>) box.data()).get("Key"));
        request.setParam("KeyValue", " ");
        request.setParam("Id", "C1");
        assertTrue(send(request).isSuccess());
    }

    //  ● Writes
    /** Commits a JSON draft, edits it in a new module and rejects a conflicting insert. */
    @Test
    void savesAndReloads() throws SQLException {
        var commit = request("Commit");
        assertFalse(send(commit).isSuccess());
        commit.setParam("DataModule", draft("Bob"));
        var saved = send(commit);
        assertEquals(DataMode.Edit.value(), packet(saved).state());
        assertEquals("Success", saved.findResult("TableSetResultStatus"));
        assertEquals(store.stringResult("select Id from Customer where Caption='Bob'"), saved.findResult("Id"));
        var edit = request("Edit");
        edit.setParam("Id", saved.findResult("Id"));
        var item = packet(send(edit));
        var row = item.tables().getFirst().rows().getFirst();
        assertEquals("Bob", row.data()[1]);
        row.data()[1] = "Updated";
        row.setState(DataRowState.Modified.value());
        commit.setParam("DataModule", item);
        var updated = packet(send(commit));
        assertEquals("Updated", updated.tables().getFirst().rows().getFirst().data()[1]);
        var stale = send(commit);
        assertFalse(stale.isSuccess());
        assertEquals("RowVersionConflict", stale.findResult("TableSetResultStatus"));
        assertFalse(stale.containsKey("Id"));
        commit.setParam("DataModule", draft("Alice"));
        var failed = send(commit);
        assertFalse(failed.isSuccess());
        assertEquals("CommitFailed", failed.findResult("TableSetResultStatus"));
        assertFalse(failed.containsKey("Id"));
    }
    /** A detail draft inherits its parent key and is saved with the master in a later request. */
    @Test
    void addsDetailToDraft() throws SQLException {
        store.execSql("create table Contact (Id text primary key, CustomerId text, Name text)");
        var detail = definition.table().addDetail("Contact", "Id", "CustomerId");
        detail.addStringId();
        detail.addString("CustomerId", 40);
        detail.addString("Name", 40);
        var item = draft("Family");
        var id = item.tables().getFirst().rows().getFirst().data()[0];
        var defaults = request("GetRowDefaults");
        defaults.setParam("TableName", "Contact");
        defaults.setParam("ParentId", id);
        defaults.setParam("DataModule", item);
        var response = send(defaults);
        assertTrue(response.isSuccess(), response.errorText());
        var row = assertInstanceOf(JsonDataTable.class, response.findResult("Table")).rows().getFirst();
        assertEquals(id, row.data()[1]);
        row.data()[2] = "Alex";
        item.tables().getLast().rows().add(row);
        var commit = request("Commit");
        commit.setParam("DataModule", item);
        var saved = packet(send(commit));
        assertEquals("Alex", saved.tables().getLast().rows().getFirst().data()[2]);
        assertEquals(id, store.stringResult("select CustomerId from Contact where Name='Alex'"));
    }
    /** A failed operation can still have a confirmed database ID. */
    @Test
    void reportsConfirmedCommit() throws SQLException {
        TypeStore.register(RemoteAfterCommitModule.class);
        definition.setClassName(RemoteAfterCommitModule.class.getName());
        var commit = request("Commit");
        commit.setParam("Packet", draft("Confirmed"));
        var response = send(commit);
        assertFalse(response.isSuccess());
        assertEquals("Post-commit failure", response.errorText());
        assertEquals("AfterCommitFailed", response.findResult("TableSetResultStatus"));
        assertNotNull(response.findResult("Id"));
        assertEquals(store.stringResult("select Id from Customer where Caption='Confirmed'"), response.findResult("Id"));
    }
    /** Closing the module cannot overwrite a completed response or hide a confirmed write. */
    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void preservesResponseOnCloseFailure(boolean postCommitFailure) throws SQLException {
        var commit = request("Commit");
        commit.setParam("DataModule", draft("Saved"));
        var type = postCommitFailure ? RemoteDoubleFailureModule.class : RemoteCloseFailureModule.class;
        TypeStore.register(type);
        definition.setClassName(type.getName());
        var logged = new ArrayList<Throwable>();
        var previous = Sys.logExceptionProc();
        RemoteResponse response;
        try {
            Sys.setLogExceptionProc(logged::add);
            response = send(commit);
        } finally {
            Sys.setLogExceptionProc(previous);
        }
        assertEquals(1, logged.size());
        assertEquals("Cleanup failure", logged.getFirst().getMessage());
        assertEquals(!postCommitFailure, response.isSuccess());
        assertEquals(postCommitFailure ? "Post-commit failure" : null, response.errorText());
        assertEquals(postCommitFailure ? "AfterCommitFailed" : "Success", response.findResult("TableSetResultStatus"));
        assertNotNull(response.findResult("Id"));
        assertEquals(store.stringResult("select Id from Customer where Caption='Saved'"), response.findResult("Id"));
        if (postCommitFailure) {
            assertFalse(response.containsKey("DataModule"));
        } else {
            assertEquals("Saved", packet(response).tables().getFirst().rows().getFirst().data()[1]);
        }
    }
    /** Explicit invalid versions never fall back to an unversioned delete. */
    @Test
    void checksDeleteVersions() throws SQLException {
        var delete = request("Delete");
        delete.setParam("Id", "C1");
        delete.setParam("ExpectedRowVersion", null);
        assertFalse(send(delete).isSuccess());
        for (String invalid : List.of("", " ", "invalid")) {
            delete.setParam("ExpectedRowVersion", invalid);
            assertFalse(send(delete).isSuccess());
        }
        definition.setRequireRowVersionOnDelete(true);
        delete.params().remove("ExpectedRowVersion");
        assertFalse(send(delete).isSuccess());
        delete.setParam("ExpectedRowVersion", UUID.randomUUID().toString());
        var conflict = send(delete);
        assertFalse(conflict.isSuccess());
        assertEquals("RowVersionConflict", conflict.findResult("TableSetResultStatus"));
        assertEquals(1, store.integerResult("select count(*) from Customer", -1));
        delete.setParam("ExpectedRowVersion", stamp);
        var deleted = send(delete);
        assertTrue(deleted.isSuccess(), deleted.errorText());
        assertEquals(true, deleted.findResult("Success"));
        assertEquals("Success", deleted.findResult("TableSetResultStatus"));
        var missing = send(delete);
        assertTrue(missing.isSuccess(), missing.errorText());
        assertEquals("NotFound", missing.findResult("TableSetResultStatus"));
    }
    /** Omission remains legal when the registered module permits it. */
    @Test
    void allowsOptionalVersion() {
        var delete = request("Delete");
        delete.setParam("Id", "C1");
        assertTrue(send(delete).isSuccess());
    }
}
