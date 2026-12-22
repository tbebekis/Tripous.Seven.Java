/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import tripous.ExecTime;
import tripous.Json;

import java.nio.file.Path;
import java.sql.SQLException;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.CompletionException;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/** Exercises versioned deletion across the local, asynchronous and JSON entry points. */
class DataModuleDeleteTest {
    private final DbConnectionInfo info = new DbConnectionInfo();
    private final ModuleDef definition = new ModuleDef();
    private final String suffix = UUID.randomUUID().toString().replace("-", "").substring(0, 12).toUpperCase(Locale.ROOT);
    private final String root = "TPR" + suffix;
    private final String detail = "TPD" + suffix;
    private final String initial = UUID.randomUUID().toString();

    /** Counts calls so rejected versions cannot accidentally reach application hooks. */
    private static class RecordingModule extends DataModule {
        private int checks;
        private int deletions;

        //  ● Hooks
        /** Records the first application check. */
        @Override
        public void checkCanDelete(Object rowId) throws SQLException {
            checks++;
            super.checkCanDelete(rowId);
        }
        /** Records only successful completions. */
        @Override
        protected void deleted(Object rowId) {
            assertTrue(isDeleting());
            deletions++;
        }
    }

    //  ● Fixture
    /** Registers an isolated connection and defines a versioned master with a single detail. */
    private SqlStore prepare(DbServerType type, Path directory) {
        info.setName("Delete" + suffix);
        info.setDbServerType(type);
        if (type == DbServerType.Sqlite) {
            info.setConnectionString("Database=" + directory.resolve("delete.db"));
        } else {
            String key = "TRIPOUS_TEST_" + type.name().toUpperCase(Locale.ROOT) + "_MODULE_CONNECTION_STRING";
            String source = System.getenv(key);
            assumeTrue(source != null && !source.isBlank(), key + " is not configured.");
            info.setConnectionString(source);
        }
        Db.connections().add(info);
        definition.setName("Customers");
        definition.setConnectionName(info.name());
        definition.setRowVersionFieldName("Stamp");
        definition.table().setName(root);
        definition.table().addStringId();
        definition.table().addString("Caption", 40);
        definition.table().addString("Stamp", 36);
        var lines = definition.table().addDetail(detail, "Id", "ParentId");
        lines.addStringId();
        lines.addString("ParentId", 40);
        lines.addString("City", 40);
        return new SqlStore(info);
    }
    /** Releases the registration and cached schema for this run. */
    @AfterEach
    void cleanup() {
        Db.connections().remove(info.name());
        DbSchemas.remove(info.name());
    }

    //  ● Delete policy
    /** A detail-only edit invalidates the version originally read from the list. */
    @ParameterizedTest
    @EnumSource(DbServerType.class)
    void deletesByVersion(DbServerType type, @TempDir Path directory) throws SQLException {
        var store = prepare(type, directory);
        String id = " (Id @NVARCHAR(40) primary key, ";
        store.createTable("create table " + root + id + "Caption @NVARCHAR(40), Stamp @NVARCHAR(36) not null)");
        try {
            store.createTable("create table " + detail + id + "City @NVARCHAR(40), ParentId @NVARCHAR(40) not null,"
                    + " foreign key (ParentId) references " + root + "(Id))");
            try {
                for (int i = 1; i <= 3; i++) {
                    store.execSql("insert into " + root + " (Id, Caption, Stamp) values ('C" + i + "', 'Test', '"
                            + initial + "')");
                }
                checkOptional(store);
                checkRequired(store);
                checkConfirmedFailure(store);
            } finally {
                store.execSql("drop table " + detail);
            }
        } finally {
            store.execSql("drop table " + root);
        }
    }
    /** Explicit invalid versions never fall back to deletion by key alone. */
    private void checkOptional(SqlStore store) throws SQLException {
        try (var module = new RecordingModule()) {
            module.initialize(definition);
            module.delete("C2");
            assertEquals("C2", module.lastDeletedId());
            assertThrows(IllegalArgumentException.class, () -> module.delete("C1", null));
            assertNull(module.lastTableSetResult());
            assertThrows(IllegalArgumentException.class, () -> module.jsonDelete("C1", " "));
            var invalid = module.deleteAsync("C1", "bad").toCompletableFuture();
            assertInstanceOf(IllegalArgumentException.class, assertThrows(CompletionException.class, invalid::join).getCause());
            assertEquals(1, module.checks);
            assertEquals(1, module.deletions);
            try (var writer = definition.create()) {
                assertTrue(writer.edit("C1"));
                writer.getTable(detail).addNewRow().set("City", "Athens");
                writer.commit(false);
            }
            assertThrows(RowVersionConflictException.class, () -> module.jsonDelete("C1", initial));
            assertEquals(TableSetResultStatus.RowVersionConflict, module.lastTableSetResult().status());
            assertEquals("C2", module.lastDeletedId());
            assertEquals(1, module.deletions);
            assertFalse(module.isDeleting());
            assertEquals(1, store.int64Result("select count(*) from " + detail, -1));
        }
    }
    /** Only the server definition controls whether omitting the version is allowed. */
    private void checkRequired(SqlStore store) throws SQLException {
        definition.setRequireRowVersionOnDelete(true);
        try (var module = new RecordingModule()) {
            module.initialize(definition);
            String json = Json.serialize(module.jsonInitialize());
            assertTrue(json.contains("\"RowVersionFieldName\""));
            assertTrue(json.contains("\"RequireRowVersionOnDelete\""));
            var packet = Json.deserialize(json, JsonDataModule.class);
            assertEquals("Stamp", packet.rowVersionFieldName());
            assertTrue(packet.requireRowVersionOnDelete());
            packet.setRequireRowVersionOnDelete(false);
            assertThrows(IllegalStateException.class, () -> module.delete("C1"));
            assertThrows(IllegalStateException.class, () -> module.jsonDelete("C1"));
            var missing = module.deleteAsync("C1").toCompletableFuture();
            assertInstanceOf(IllegalStateException.class, assertThrows(CompletionException.class, missing::join).getCause());
            assertEquals(0, module.checks);
            assertNull(module.lastTableSetResult());
            String current = store.stringResult("select Stamp from " + root + " where Id = 'C1'");
            assertNotEquals(initial, current);
            assertThrows(RowVersionConflictException.class, () -> module.delete("C1", initial));
            module.deleteAsync("C1", current).toCompletableFuture().join();
            assertEquals(TableSetResultStatus.Success, module.lastTableSetResult().status());
            assertEquals("C1", module.lastDeletedId());
            assertEquals(0, store.int64Result("select count(*) from " + detail, -1));
            module.jsonDelete("C1", current);
            assertEquals(TableSetResultStatus.NotFound, module.lastTableSetResult().status());
            assertEquals(1, module.deletions);
            assertFalse(module.isDeleting());
        }
    }
    /** The confirmed key survives an exception in the callback after commit. */
    private void checkConfirmedFailure(SqlStore store) throws SQLException {
        try (var module = new RecordingModule()) {
            module.initialize(definition);
            var failure = new SQLException("Delete callback");
            module.tableSet.addTransactionStageDeleteListener(args -> {
                if (args.stage() == TransactionStage.Commit && args.execTime() == ExecTime.After) {
                    assertTrue(module.isDeleting());
                    throw failure;
                }
            });
            assertSame(failure, assertThrows(SQLException.class, () -> module.jsonDelete("C3", initial)));
            assertEquals(TableSetResultStatus.AfterCommitFailed, module.lastTableSetResult().status());
            assertEquals("C3", module.lastDeletedId());
            assertEquals(0, module.deletions);
            assertFalse(module.isDeleting());
            assertEquals(0, store.int64Result("select count(*) from " + root, -1));
        }
    }
}
