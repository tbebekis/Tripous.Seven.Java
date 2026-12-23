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
import org.junit.jupiter.params.provider.ValueSource;
import tripous.AppUser;
import tripous.ExecTime;
import tripous.Json;
import tripous.TripousRuntimeException;
import tripous.UserContext;

import java.nio.file.Path;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/** Verifies the module save lifecycle and persistence of versioned item trees. */
class DataModuleCommitTest {
    private final DbConnectionInfo info = new DbConnectionInfo();
    private final ModuleDef definition = new ModuleDef();

    //  ● Fixtures
    /** Uses a private file unless a dedicated external connection is selected. */
    @BeforeEach
    void prepare(@TempDir Path directory) {
        info.setName("Commit" + UUID.randomUUID());
        info.setConnectionString("Database=" + directory.resolve("commit.db"));
        definition.setName("Customers");
        definition.setConnectionName(info.name());
    }
    /** Releases the fixture connection and cached metadata. */
    @AfterEach
    void restore() {
        Db.connections().remove(info.name());
        DbSchemas.remove(info.name());
    }
    /** Creates the local schema with a database-only constraint to exercise failed writes. */
    private SqlStore createCustomers() throws SQLException {
        Db.connections().add(info);
        var store = new SqlStore(info);
        definition.table().setName("Customer");
        definition.table().addStringId();
        definition.table().addString("Caption", 40);
        store.execSql("create table Customer(Id text primary key, Caption text not null unique,"
                + " CreatedBy text, ModifiedBy text, CreatedAt datetime, ModifiedAt datetime)");
        return store;
    }

    //  ● Required fields
    /** Rejects missing values before posting and permits zero and the integer representation of false. */
    @Test
    void checksRequiredItemValues() throws SQLException {
        var store = createCustomers();
        store.execSql("alter table Customer add Active integer");
        definition.table().getField("Caption").addFlags(FieldFlags.Required);
        definition.table().addBoolean("Active").addFlags(FieldFlags.Required);
        try (var module = definition.create()) {
            module.insert();
            var row = module.currentRow();
            for (String value : new String[] {null, "", "  "}) {
                row.set("Caption", value);
                var error = assertThrows(TripousBusinessException.class, () -> module.commit(false));
                assertTrue(error.getMessage().contains("Caption"));
                assertTrue(error.getMessage().contains("Customer"));
                assertNull(module.lastTableSetResult());
            }
            row.set("Caption", "Active test");
            assertThrows(TripousBusinessException.class, () -> module.commit(false));
            row.set("Active", 0);
            module.commit(false);
            row.set("Caption", " ");
            assertThrows(TripousBusinessException.class, () -> module.commit(true));
            assertEquals(1, store.integerResult("select count(*) from Customer where Active=0", -1));
            row.set("Caption", "Corrected");
            module.commit(true);
            assertEquals("Corrected", module.currentRow().get("Caption"));
        }
    }
    /** Checks filtered grandchildren but leaves unchanged and removed rows alone. */
    @Test
    void checksRequiredDetailTree() throws SQLException {
        createCustomers();
        var lines = definition.table().addDetail("Lines", "Id", "ParentId");
        defineTable(lines, false, false);
        var parts = lines.addDetail("Parts", "Id", "ParentId");
        defineTable(parts, false, false);
        parts.getField("Caption").addFlags(FieldFlags.Required);
        try (var module = definition.create()) {
            module.insert();
            module.currentRow().set("Caption", "Customer");
            module.getTable("Lines").addNewRow().set("Caption", "First");
            var tbl = module.getTable("Parts");
            var part = tbl.addNewRow();
            module.getTable("Lines").addNewRow().set("Caption", "Second");
            assertEquals(0, tbl.dataView().count());
            var error = assertThrows(TripousBusinessException.class, () -> module.commit(false));
            assertTrue(error.getMessage().contains("Parts"));
            tbl.acceptChanges();
            module.checkCanCommit(false);
            part.set("Caption", "   ");
            assertThrows(TripousBusinessException.class, () -> module.checkCanCommit(false));
            part.remove();
            module.checkCanCommit(false);
        }
    }
    /** The server validates reconstructed JSON against its own field definitions. */
    @Test
    void checksRequiredJsonFields() throws SQLException {
        createCustomers();
        definition.table().getField("Caption").addFlags(FieldFlags.Required);
        JsonDataModule packet;
        try (var module = definition.create()) {
            packet = module.jsonInitialize();
        }
        addPacketRow(definition, packet, 0, null, " ");
        try (var module = definition.create()) {
            assertThrows(TripousBusinessException.class, () -> module.jsonCommit(transfer(packet)));
            assertNull(module.lastTableSetResult());
        }
    }

    //  ● Lifecycle
    /** Completes edits, audits and validates before entering the operation and its transaction. */
    @Test
    void followsHookOrderAndReselectsTriggerValues() throws SQLException {
        var store = createCustomers();
        store.execSql("create trigger SetCaption after insert on Customer begin "
                + "update Customer set Caption=upper(new.Caption) where Id=new.Id; end");
        var calls = new ArrayList<String>();
        try (var module = new DataModule() {
            //  ● Commit hooks
            /** Supplies a final value before audit and validation. */
            @Override
            protected void endEdit() {
                assertNull(lastTableSetResult());
                assertFalse(isCommitting());
                currentRow().set("Caption", "Final");
                calls.add("endEdit");
            }
            /** Distinguishes insert preparation from the second audit before commit. */
            @Override
            protected void setAuditValues() throws SQLException {
                super.setAuditValues();
                if (!isInserting()) {
                    assertFalse(isCommitting());
                    assertEquals("Final", currentRow().get("Caption"));
                    calls.add("audit");
                }
            }
            /** Checks that validation observes all preceding changes. */
            @Override
            public void checkCanCommit(boolean reselect) {
                assertTrue(reselect);
                assertFalse(isCommitting());
                assertEquals("Final", currentRow().get("Caption"));
                calls.add("check");
            }
            /** Records the mode before starting the transaction. */
            @Override
            protected void committing(boolean reselect) {
                assertTrue(isCommitting());
                assertTrue(reselect);
                calls.add("committing:" + state());
            }
            /** Marks transaction boundaries independently of module hooks. */
            @Override
            protected void tableSetTransactionStageCommit(TransactionEventArgs args) {
                assertTrue(isCommitting());
                if (args.stage() == TransactionStage.Start && args.execTime() == ExecTime.Before) {
                    calls.add("start");
                }
                if (args.stage() == TransactionStage.Commit && args.execTime() == ExecTime.After) {
                    calls.add("commit");
                }
            }
            /** Checks that the reloaded row and published result are observable. */
            @Override
            protected void committed(boolean reselect, Object rowId) {
                assertTrue(isCommitting());
                assertTrue(reselect);
                assertEquals("FINAL", currentRow().get("Caption"));
                assertEquals(rowId, lastCommittedId());
                assertEquals(TableSetResultStatus.Success, lastTableSetResult().status());
                calls.add("committed:" + state());
            }
        }) {
            module.initialize(definition);
            module.insert();
            module.listSelect("select * from Customer");
            var id = module.id();
            assertEquals(id, module.commit(true));
            assertEquals(List.of("endEdit", "audit", "check", "committing:Insert", "start", "commit",
                    "committed:Edit"), calls);
            assertFalse(module.isCommitting());
            assertEquals(0, module.listTable().rowCount());
        }
    }
    /** The next commit may run without edits and cannot accept pending list changes. */
    @Test
    void commitsUnchangedItemIndependentlyOfList() throws SQLException {
        createCustomers();
        try (var module = definition.create()) {
            module.insert();
            module.currentRow().set("Caption", "Initial");
            var id = module.commit(false);
            module.listSelect("select * from Customer");
            var listRow = module.listTable().rows().getFirst();
            listRow.set("Caption", "Pending");
            assertFalse(module.hasChanges());
            assertEquals(id, module.commit(true));
            assertEquals("Initial", module.currentRow().get("Caption"));
            assertEquals("Pending", listRow.get("Caption"));
            assertTrue(module.listTable().hasChanges());
        }
    }
    /** The default validation leaves the active-row requirement to the table set. */
    @Test
    void delegatesMissingRowCheckToTableSet() throws SQLException {
        createCustomers();
        try (var module = definition.create()) {
            var failure = assertThrows(IllegalStateException.class, () -> module.commit(false));
            assertEquals(TableSetResultStatus.CommitFailed, module.lastTableSetResult().status());
            assertSame(failure, module.lastTableSetResult().exception());
            assertNull(module.lastCommittedId());
            assertFalse(module.isCommitting());
            assertEquals(DataMode.None, module.state());
        }
    }
    /** Keeps user-facing text separate from the cause and diagnostic context. */
    @Test
    void preservesBusinessExceptionDetails() {
        assertNull(new TripousBusinessException().getMessage());
        var message = "Enter a document date before saving.";
        assertEquals(message, new TripousBusinessException(message).getMessage());
        var cause = new SQLException("Technical details");
        var error = new TripousBusinessException(message, cause);
        error.data().put("field", "DocumentDate");
        var wrapped = TripousRuntimeException.wrap(error);
        assertSame(error, wrapped);
        assertEquals(message, wrapped.getMessage());
        assertSame(cause, wrapped.getCause());
        assertEquals("DocumentDate", wrapped.data().get("field"));
    }
    /** Rejects an edit during validation or after posting and retries the corrected row. */
    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void preservesBusinessFailureAndPendingEdit(boolean afterPost) throws SQLException {
        var store = createCustomers();
        var error = new TripousBusinessException("Choose another caption.");
        try (var module = new DataModule() {
            private boolean started;

            //  ● Commit hooks
            /** Applies the rule before the transaction in the validation case. */
            @Override
            public void checkCanCommit(boolean reselect) {
                if (!afterPost && "Pending".equals(currentRow().get("Caption"))) {
                    throw error;
                }
            }
            /** Applies the same rule after the update in the rollback case. */
            @Override
            protected void tableSetTransactionStageCommit(TransactionEventArgs args) {
                if (args.stage() == TransactionStage.Start) {
                    started = true;
                }
                if (afterPost && args.stage() == TransactionStage.Post && args.execTime() == ExecTime.After
                        && "Pending".equals(currentRow().get("Caption"))) {
                    throw error;
                }
            }
        }) {
            module.initialize(definition);
            module.insert();
            module.currentRow().set("Caption", "Saved");
            var id = module.commit(false);
            module.started = false;
            module.currentRow().set("Caption", "Pending");
            assertSame(error, assertThrows(TripousBusinessException.class, () -> module.commit(false)));
            assertEquals(afterPost, module.started);
            if (afterPost) {
                assertEquals(TableSetResultStatus.CommitFailed, module.lastTableSetResult().status());
                assertSame(error, module.lastTableSetResult().exception());
            } else {
                assertNull(module.lastTableSetResult());
            }
            assertFalse(module.isCommitting());
            assertTrue(module.hasChanges());
            assertEquals("Pending", module.currentRow().get("Caption"));
            assertEquals("Saved", store.stringResult("select Caption from Customer"));
            module.currentRow().set("Caption", "Corrected");
            assertEquals(id, module.commit(false));
            assertFalse(module.hasChanges());
            assertEquals("Corrected", store.stringResult("select Caption from Customer"));
        }
    }
    /** A failure before posting leaves the previous successful key and the pending row intact. */
    @ParameterizedTest
    @ValueSource(strings = {"endEdit", "audit", "committing"})
    void unwindsBeforePosting(String failurePoint) throws SQLException {
        var store = createCustomers();
        var error = new SQLException("Not posted");
        try (var module = new DataModule() {
            private boolean fail;

            //  ● Commit hooks
            /** Rejects a pending edit before preparing audit fields. */
            @Override
            protected void endEdit() throws SQLException {
                if (fail && failurePoint.equals("endEdit")) {
                    throw error;
                }
            }
            /** Rejects audit assignment before validation. */
            @Override
            protected void setAuditValues() throws SQLException {
                if (fail && failurePoint.equals("audit")) {
                    throw error;
                }
                super.setAuditValues();
            }
            /** Rejects the operation after the counter has been incremented. */
            @Override
            protected void committing(boolean reselect) throws SQLException {
                if (fail && failurePoint.equals("committing")) {
                    assertTrue(isCommitting());
                    throw error;
                }
            }
        }) {
            module.initialize(definition);
            module.insert();
            module.currentRow().set("Caption", "Saved");
            var id = module.commit(false);
            module.currentRow().set("Caption", "Pending");
            module.fail = true;
            assertSame(error, assertThrows(SQLException.class, () -> module.commit(false)));
            assertNull(module.lastTableSetResult());
            assertEquals(id, module.lastCommittedId());
            assertEquals(DataMode.Edit, module.state());
            assertFalse(module.isCommitting());
            assertTrue(module.hasChanges());
            assertEquals("Pending", module.currentRow().get("Caption"));
            assertEquals("Saved", store.stringResult("select Caption from Customer"));
        }
    }
    /** A nested failure leaves the outer operation active until its finally block runs. */
    @Test
    void tracksNestedCommits() throws SQLException {
        createCustomers();
        var error = new SQLException("Nested");
        try (var module = new DataModule() {
            //  ● Commit hooks
            /** Uses the reselect argument to distinguish the two invocations. */
            @Override
            protected void committing(boolean reselect) throws SQLException {
                assertTrue(isCommitting());
                if (reselect) {
                    throw error;
                }
                assertSame(error, assertThrows(SQLException.class, () -> commit(true)));
                assertTrue(isCommitting());
            }
        }) {
            module.initialize(definition);
            module.insert();
            module.currentRow().set("Caption", "Outer");
            assertEquals(module.id(), module.commit(false));
            assertFalse(module.isCommitting());
        }
    }

    //  ● Audit and validation
    /** Both creation and modification values are reapplied before a failed insert check. */
    @Test
    void retainsAuditChangesOnValidationFailure() throws SQLException {
        var store = createCustomers();
        definition.table().addDateTime("CreatedAt");
        definition.table().addDateTime("ModifiedAt");
        var denied = new SQLException("Invalid");
        var old = LocalDateTime.of(2000, 1, 1, 0, 0);
        try (var module = new DataModule() {
            //  ● Commit checks
            /** Rejects the already audited item. */
            @Override
            public void checkCanCommit(boolean reselect) throws SQLException {
                assertFalse(isCommitting());
                assertNotEquals(old, currentRow().get("CreatedAt"));
                assertEquals(currentRow().get("CreatedAt"), currentRow().get("ModifiedAt"));
                throw denied;
            }
        }) {
            module.initialize(definition);
            module.insert();
            module.currentRow().set("CreatedAt", old);
            module.currentRow().set("ModifiedAt", old);
            module.listSelect("select Id from Customer");
            assertSame(denied, assertThrows(SQLException.class, () -> module.commit(false)));
            assertNotEquals(old, module.currentRow().get("CreatedAt"));
            assertNull(module.lastTableSetResult());
            assertEquals(DataMode.Insert, module.state());
            assertTrue(module.hasChanges());
            assertEquals(0, store.integerResult("select count(*) from Customer", -1));
        }
    }
    /** An update by another user preserves the original creation metadata in the database. */
    @Test
    void preservesCreatorAcrossSessions() throws SQLException {
        createCustomers();
        definition.table().addString("CreatedBy");
        definition.table().addString("ModifiedBy");
        definition.table().addDateTime("CreatedAt");
        definition.table().addDateTime("ModifiedAt");
        Object id;
        Object created;
        try (var module = definition.create(new UserContext(AppUser.builder().id("creator").build()))) {
            module.insert();
            module.currentRow().set("Caption", "Initial");
            id = module.commit(true);
            created = module.currentRow().get("CreatedAt");
            assertNotNull(created);
        }
        try (var module = definition.create(new UserContext(AppUser.builder().id("editor").build()))) {
            assertTrue(module.edit(id));
            module.currentRow().set("Caption", "Updated");
            assertEquals(id, module.commit(true));
            assertEquals("creator", module.currentRow().get("CreatedBy"));
            assertEquals("editor", module.currentRow().get("ModifiedBy"));
            assertEquals(created, module.currentRow().get("CreatedAt"));
            assertNotNull(module.currentRow().get("ModifiedAt"));
        }
    }

    //  ● Failure boundaries
    /** A write in the transaction hook succeeds or rolls back with the item. */
    @Test
    void rollsBackHookWritesAndPreservesEdits() throws SQLException {
        var store = createCustomers();
        store.execSql("create table Journal(Entry text)");
        try (var module = new DataModule() {
            //  ● Transaction events
            /** Writes through the transaction supplied for the current post. */
            @Override
            protected void tableSetTransactionStageCommit(TransactionEventArgs args) throws SQLException {
                if (args.stage() == TransactionStage.Post && args.execTime() == ExecTime.Before) {
                    store().execSql(args.transaction(), "insert into Journal values ('Saving')");
                }
            }
        }) {
            module.initialize(definition);
            module.insert();
            module.currentRow().set("Caption", "Unique");
            var first = module.commit(false);
            module.insert();
            module.currentRow().set("Caption", "Unique");
            var insertError = assertThrows(SQLException.class, () -> module.commit(false));
            assertSame(insertError, module.lastTableSetResult().exception());
            assertEquals(TableSetResultStatus.CommitFailed, module.lastTableSetResult().status());
            assertEquals(first, module.lastCommittedId());
            assertEquals(DataMode.Insert, module.state());
            assertTrue(module.hasChanges());
            assertEquals(1, store.integerResult("select count(*) from Journal", -1));
            module.currentRow().set("Caption", "Second");
            var second = module.commit(false);
            module.currentRow().set("Caption", "Unique");
            var updateError = assertThrows(SQLException.class, () -> module.commit(true));
            assertSame(updateError, module.lastTableSetResult().exception());
            assertEquals(TableSetResultStatus.CommitFailed, module.lastTableSetResult().status());
            assertEquals(second, module.lastCommittedId());
            assertEquals(DataMode.Edit, module.state());
            assertFalse(module.isCommitting());
            assertTrue(module.hasChanges());
            assertEquals("Unique", module.currentRow().get("Caption"));
            assertEquals(2, store.integerResult("select count(*) from Journal", -1));
            assertEquals(1, store.integerResult("select count(*) from Customer where Caption='Second'", -1));
        }
    }
    /** Transaction or reload errors follow a confirmed commit, while the last module hook runs after success. */
    @ParameterizedTest
    @ValueSource(strings = {"transaction", "reload", "committed"})
    void reportsConfirmedCommits(String failurePoint) throws SQLException {
        var store = createCustomers();
        var error = new SQLException("After commit");
        boolean finalHook = failurePoint.equals("committed");
        try (var module = new DataModule() {
            private boolean notified;

            //  ● Commit hooks
            /** Fails inside the table set after the database confirms the transaction. */
            @Override
            protected void tableSetTransactionStageCommit(TransactionEventArgs args) throws SQLException {
                if (failurePoint.equals("transaction") && args.stage() == TransactionStage.Commit
                        && args.execTime() == ExecTime.After) {
                    throw error;
                }
            }
            /** Fails only after the module has published success. */
            @Override
            protected void committed(boolean reselect, Object rowId) throws SQLException {
                notified = true;
                throw error;
            }
        }) {
            module.initialize(definition);
            module.insert();
            module.currentRow().set("Caption", "Confirmed");
            var id = module.id();
            if (failurePoint.equals("reload")) {
                module.itemTable().sqls().setSelectRowSql("select * from MissingTable where Id=:Id");
            }
            var thrown = assertThrows(SQLException.class, () -> module.commit(true));
            if (!failurePoint.equals("reload")) {
                assertSame(error, thrown);
            }
            assertEquals(finalHook, module.notified);
            assertEquals(id, module.lastCommittedId());
            assertEquals(id, module.lastTableSetResult().id());
            assertEquals(finalHook ? DataMode.Edit : DataMode.None, module.state());
            assertEquals(finalHook ? TableSetResultStatus.Success : TableSetResultStatus.AfterCommitFailed,
                    module.lastTableSetResult().status());
            assertSame(finalHook ? null : thrown, module.lastTableSetResult().exception());
            assertFalse(module.isCommitting());
            assertEquals(id, store.stringResult("select Id from Customer where Caption='Confirmed'"));
        }
    }

    //  ● Provider integration
    /** Exercises both key strategies on each provider, with and without reloading. */
    @ParameterizedTest
    @EnumSource(DbServerType.class)
    void commitsTree(DbServerType type) throws SQLException {
        var store = providerStore(type);
        exerciseTree(store, false, false);
        exerciseTree(store, true, false);
    }
    /** Selects a dedicated provider database or the local SQLite fixture. */
    private SqlStore providerStore(DbServerType type) {
        if (type != DbServerType.Sqlite) {
            String key = "TRIPOUS_TEST_" + type.name().toUpperCase(Locale.ROOT) + "_MODULE_CONNECTION_STRING";
            String source = System.getenv(key);
            assumeTrue(source != null && !source.isBlank(), key + " is not configured.");
            info.setDbServerType(type);
            info.setConnectionString(source);
        }
        Db.connections().add(info);
        return new SqlStore(info);
    }
    /** Declares matching key widths and links at each level. */
    private static void defineTable(TableDef table, boolean integer, boolean root) {
        if (integer) {
            table.addIntegerId();
            if (!root) {
                table.addInteger("ParentId");
            }
        } else {
            table.addStringId();
            if (!root) {
                table.addString("ParentId", 40);
            }
        }
        table.addString("Caption", 40);
        if (root) {
            table.addString("Stamp", 36);
        }
    }
    /** Creates three related tables with immediate constraints and drops them in reverse order. */
    private void exerciseTree(SqlStore store, boolean integer, boolean json) throws SQLException {
        String suffix = UUID.randomUUID().toString().replace("-", "").substring(0, 12).toUpperCase(Locale.ROOT);
        String root = "TPR" + suffix;
        String detail = "TPD" + suffix;
        String leaf = "TPL" + suffix;
        var def = new ModuleDef();
        def.setName("Tree" + suffix);
        def.setConnectionName(info.name());
        def.setRowVersionFieldName("Stamp");
        def.table().setName(root);
        defineTable(def.table(), integer, true);
        var lines = def.table().addDetail(detail, "Id", "ParentId");
        defineTable(lines, integer, false);
        defineTable(lines.addDetail(leaf, "Id", "ParentId"), integer, false);
        try (var first = new TreeTable(store, root, null, integer);
                var second = new TreeTable(store, detail, root, integer);
                var third = new TreeTable(store, leaf, detail, integer)) {
            if (json) {
                exchangeTree(def, integer);
            } else {
                try (var module = def.create()) {
                    insertTree(module, detail, leaf, integer);
                    updateTree(module, detail, leaf);
                }
            }
        }
    }

    /** Owns a single test table and its conventional sequence when required. */
    private static class TreeTable implements AutoCloseable {
        private final SqlStore store;
        private final String name;
        private final boolean generator;

        //  ● Construction
        /** Keeps the primary key generator separate from the foreign key declaration. */
        TreeTable(SqlStore store, String name, String parent, boolean integer) throws SQLException {
            this.store = store;
            this.name = name;
            generator = integer && store.oidMode() == OidMode.Generator;
            String key = integer ? "integer" : "@NVARCHAR(40)";
            String auto = integer && !generator ? " @AUTO_INC" : "";
            String fields = parent == null ? "Stamp @NVARCHAR(36) not null"
                    : "ParentId " + key + " not null, foreign key (ParentId) references " + parent + "(Id)";
            store.createTable("create table " + name + " (Id " + key + auto
                    + " primary key, Caption @NVARCHAR(40) not null, " + fields + ")");
            if (generator) {
                try {
                    store.execSql("create sequence G_" + name);
                } catch (SQLException ex) {
                    store.execSql("drop table " + name);
                    throw ex;
                }
            }
        }

        //  ● Cleanup
        /** Drops only the objects created by this fixture. */
        @Override
        public void close() throws SQLException {
            try {
                store.execSql("drop table " + name);
            } finally {
                if (generator) {
                    store.execSql("drop sequence G_" + name);
                }
            }
        }
    }

    //  ● JSON tree transfers
    /** Exercises independent requests with both UUIDs and temporary integer keys. */
    @ParameterizedTest
    @EnumSource(DbServerType.class)
    void commitsJsonTree(DbServerType type) throws SQLException {
        var store = providerStore(type);
        exerciseTree(store, false, true);
        exerciseTree(store, true, true);
    }
    /** Emulates the browser sending tables in a different order with case variations. */
    private static JsonDataModule transfer(JsonDataModule packet) {
        var copy = Json.deserialize(Json.serialize(packet), JsonDataModule.class);
        for (var table : copy.tables()) {
            table.setName(table.name().toLowerCase(Locale.ROOT));
            for (var col : table.columns()) {
                col.setName(col.name().toUpperCase(Locale.ROOT));
            }
        }
        copy.setName(copy.name().toUpperCase(Locale.ROOT));
        java.util.Collections.reverse(copy.tables());
        return copy;
    }
    /** Requests one default row and appends it to the client tree. */
    private static JsonDataRow addPacketRow(ModuleDef def, JsonDataModule packet, int index, Object parent,
            String caption) throws SQLException {
        var table = packet.tables().get(index);
        try (var module = def.create()) {
            String id = parent == null ? null : parent.toString().toLowerCase(Locale.ROOT);
            var result = module.jsonGetRowDefaults(table.name(), id, transfer(packet));
            assertEquals(1, result.rows().size());
            assertTrue(result.deleted().isEmpty());
            var row = result.rows().getFirst();
            assertEquals(DataRowState.Added.value(), row.state());
            if (index == 0) {
                packet.setState(DataMode.Insert.value());
            } else {
                assertEquals(parent, row.data()[1]);
            }
            row.data()[index == 0 ? 1 : 2] = caption;
            table.rows().add(row);
            return row;
        }
    }
    /** Saves through the JSON entry point and verifies a reloaded session. */
    private static JsonDataModule savePacket(ModuleDef def, JsonDataModule packet) throws SQLException {
        try (var module = def.create()) {
            var result = module.jsonCommit(transfer(packet));
            assertEquals(DataMode.Edit.value(), result.state());
            assertEquals(TableSetResultStatus.Success, module.lastTableSetResult().status());
            assertFalse(module.hasChanges());
            return result;
        }
    }
    /** Saves a nested tree, checks a stale update and deletes a branch in a separate request. */
    private static void exchangeTree(ModuleDef def, boolean integer) throws SQLException {
        JsonDataModule packet;
        try (var module = def.create()) {
            packet = module.jsonInitialize();
        }
        var root = addPacketRow(def, packet, 0, null, "Root");
        var first = addPacketRow(def, packet, 1, root.data()[0], "First");
        var second = addPacketRow(def, packet, 1, root.data()[0], "Second");
        assertNotEquals(first.data()[0], second.data()[0]);
        addPacketRow(def, packet, 2, second.data()[0], "Leaf");
        if (integer) {
            assertTrue((Integer) root.data()[0] < 0);
        }
        var saved = savePacket(def, packet);
        var item = saved.tables().getFirst().rows().getFirst();
        if (integer) {
            assertTrue((Integer) item.data()[0] > 0);
        } else {
            assertEquals(root.data()[0], item.data()[0]);
        }
        var lines = saved.tables().get(1).rows();
        assertEquals(2, lines.size());
        var parent = lines.stream().filter(line -> "Second".equals(line.data()[2])).findFirst().orElseThrow();
        assertEquals(item.data()[0], parent.data()[1]);
        var leaf = saved.tables().getLast().rows().getFirst();
        assertEquals(parent.data()[0], leaf.data()[1]);
        leaf.data()[2] = "Updated";
        leaf.setState(DataRowState.Modified.value());
        var updated = savePacket(def, saved);
        assertEquals("Updated", updated.tables().getLast().rows().getFirst().data()[2]);
        assertNotEquals(item.data()[2], updated.tables().getFirst().rows().getFirst().data()[2]);
        try (var stale = def.create()) {
            assertThrows(RowVersionConflictException.class, () -> stale.jsonCommit(transfer(saved)));
            assertEquals(TableSetResultStatus.RowVersionConflict, stale.lastTableSetResult().status());
        }
        for (int i = 1; i <= 2; i++) {
            var table = updated.tables().get(i);
            int keyIndex = i == 1 ? 0 : 1;
            var row = table.rows().stream().filter(candidate -> parent.data()[0].equals(candidate.data()[keyIndex]))
                    .findFirst().orElseThrow();
            table.rows().remove(row);
            row.setState(DataRowState.Deleted.value());
            table.deleted().add(row);
        }
        var deleted = savePacket(def, updated);
        assertEquals(1, deleted.tables().get(1).rows().size());
        assertEquals("First", deleted.tables().get(1).rows().getFirst().data()[2]);
        assertTrue(deleted.tables().getLast().rows().isEmpty());
    }

    //  ● Tree assertions
    /** Fails on the last insert, verifies rollback, then saves the corrected tree without reloading. */
    private static void insertTree(DataModule module, String detail, String leaf, boolean integer) throws SQLException {
        module.insert();
        var item = module.currentRow();
        item.set("Caption", "Root");
        var line = module.getTable(detail).addNewRow();
        line.set("Caption", "Line");
        var part = module.getTable(leaf).addNewRow();
        var originalId = item.get("Id");
        var lineId = line.get("Id");
        var partId = part.get("Id");
        assertThrows(SQLException.class, () -> module.commit(false));
        assertEquals(TableSetResultStatus.CommitFailed, module.lastTableSetResult().status());
        assertEquals(DataMode.Insert, module.state());
        assertNull(module.lastCommittedId());
        assertNull(item.get("Stamp"));
        assertEquals(originalId, module.id());
        assertEquals(originalId, line.get("ParentId"));
        assertEquals(lineId, line.get("Id"));
        assertEquals(lineId, part.get("ParentId"));
        assertEquals(partId, part.get("Id"));
        for (var tbl : module.tables()) {
            assertEquals(0, module.store().int64Result("select count(*) from " + tbl.name(), -1));
            assertEquals(DataRowState.Added, tbl.currentRow().state());
        }
        part.set("Caption", "Corrected");
        var id = module.commit(false);
        assertSame(item, module.currentRow());
        assertEquals(DataMode.Edit, module.state());
        assertEquals(id, module.lastCommittedId());
        assertEquals(id, module.id());
        assertEquals(id, line.get("ParentId"));
        assertEquals(line.get("Id"), part.get("ParentId"));
        for (var tbl : module.tables()) {
            Object key = tbl.currentRow().get("Id");
            if (integer) {
                assertTrue(assertInstanceOf(Integer.class, key) > 0);
            } else {
                UUID.fromString((String) key);
            }
        }
        assertFalse(module.hasChanges());
        UUID.fromString((String) item.get("Stamp"));
    }
    /** A detail-only write advances the version and blocks another module holding the old version. */
    private static void updateTree(DataModule module, String detail, String leaf) throws SQLException {
        var id = module.id();
        var stamp = module.currentRow().get("Stamp");
        try (var stale = module.moduleDef().create()) {
            assertTrue(stale.edit(id));
            assertEquals("Corrected", stale.getTable(leaf).currentRow().get("Caption"));
            module.getTable(leaf).currentRow().set("Caption", "Updated");
            assertEquals(id, module.commit(true));
            assertNotEquals(stamp, module.currentRow().get("Stamp"));
            assertEquals("Updated", module.getTable(leaf).currentRow().get("Caption"));
            assertEquals(id, module.getTable(detail).currentRow().get("ParentId"));
            assertEquals(module.getTable(detail).currentRow().get("Id"),
                    module.getTable(leaf).currentRow().get("ParentId"));
            stale.currentRow().set("Caption", "Conflict");
            var conflict = assertThrows(RowVersionConflictException.class, () -> stale.commit(false));
            assertEquals(TableSetResultStatus.RowVersionConflict, stale.lastTableSetResult().status());
            assertSame(conflict, stale.lastTableSetResult().exception());
            assertEquals(DataMode.Edit, stale.state());
            assertEquals(stamp, stale.currentRow().get("Stamp"));
            assertTrue(stale.hasChanges());
            assertFalse(stale.isCommitting());
        }
        module.currentRow().set("Caption", "Saved");
        assertEquals(id, module.commit(true));
        assertEquals("Saved", module.currentRow().get("Caption"));
        assertFalse(module.hasChanges());
    }
}
