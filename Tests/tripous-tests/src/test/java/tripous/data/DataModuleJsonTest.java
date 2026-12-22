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
import tripous.Json;

import java.nio.file.Path;
import java.sql.SQLException;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.UUID;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/** Exercises JSON item operations through the same local editing session as application code. */
public class DataModuleJsonTest {
    private final DbConnectionInfo info = new DbConnectionInfo();
    private final ModuleDef definition = new ModuleDef();

    //  ● Fixtures
    /** Uses a private SQLite file unless the provider test selects a dedicated server. */
    @BeforeEach
    void prepare(@TempDir Path directory) {
        info.setName("JsonItems" + UUID.randomUUID());
        info.setConnectionString("Database=" + directory.resolve("items.db"));
        definition.setName("Customers");
        definition.setConnectionName(info.name());
        definition.table().setName("Customer");
        definition.factBoxes().findOrAdd("Info").setProviderClassName(ItemInfoFactBoxProvider.class.getName());
    }
    /** Releases only registrations owned by this test. */
    @AfterEach
    void restore() {
        Db.connections().remove(info.name());
        DbSchemas.remove(info.name());
    }
    /** Creates a local fixture whose key can be declared with different Java widths. */
    private SqlStore seed(String type, String key) throws SQLException {
        Db.connections().add(info);
        var store = new SqlStore(info);
        store.execSql("create table Customer (Id " + type + " primary key, Caption text)");
        store.execSql("insert into Customer values (" + key + ", 'First')");
        definition.table().addString("Caption", 40);
        return store;
    }
    /** Requests the built-in summary and reads its typed values. */
    private static Map<?, ?> summary(DataModule module, String id) throws SQLException {
        var boxes = module.jsonGetFactBoxes(id);
        assertEquals(1, boxes.size());
        assertEquals("Info", boxes.getFirst().name());
        return (Map<?, ?>) boxes.getFirst().data();
    }

    //  ● Local operations
    /** Preserves whitespace in string keys and uses current edits for blank FactBox IDs. */
    @Test
    void keepsCurrentContext() throws SQLException {
        definition.table().addStringId();
        seed("text", "' 007 '");
        try (var module = definition.create()) {
            assertEquals("", summary(module, null).get("Key"));
            module.jsonEdit(" 007 ");
            assertEquals(" 007 ", module.lastEditedId());
            var result = module.lastTableSetResult();
            module.currentRow().set("Caption", "Pending");
            var snapshot = module.jsonInitialize();
            assertSame(result, module.lastTableSetResult());
            assertEquals("Pending", snapshot.tables().getFirst().rows().getFirst().data()[1]);
            assertEquals("Modified", summary(module, "  ").get("RowState"));
            assertNull(module.lastTableSetResult());
            assertEquals(" 007 ", summary(module, null).get("Key"));
            assertTrue(module.hasChanges());
            module.cancel();
            module.jsonDelete(" 007 ");
            assertEquals(" 007 ", module.lastDeletedId());
        }
    }
    /** Rejects empty IDs and integer conversion errors before a new load or delete. */
    @Test
    void checksIntegerWidthAndStatus() throws SQLException {
        definition.table().addIntegerId();
        seed("integer", "42");
        try (var module = definition.create()) {
            module.jsonEdit(" +42 ");
            assertEquals(42, module.lastEditedId());
            assertThrows(IllegalArgumentException.class, () -> module.jsonEdit(null));
            assertNull(module.lastTableSetResult());
            module.jsonEdit("42");
            assertThrows(IllegalArgumentException.class, () -> module.jsonDelete(" "));
            assertNull(module.lastTableSetResult());
            module.jsonEdit("42");
            assertThrows(NumberFormatException.class, () -> module.jsonGetFactBoxes("2147483648"));
            assertNull(module.lastTableSetResult());
            assertThrows(NumberFormatException.class, () -> module.jsonDelete("42.5"));
            String version = UUID.randomUUID().toString();
            assertThrows(IllegalArgumentException.class, () -> module.jsonDelete(" ", version));
            assertThrows(NumberFormatException.class, () -> module.jsonDelete("42.5", version));
            assertThrows(IllegalStateException.class, () -> module.jsonDelete("42", version));
            assertNull(module.lastTableSetResult());
            assertEquals(42, module.id());
            assertEquals(42, summary(module, "42").get("Key"));
        }
    }
    /** A subclass can customize ID conversion and the normal insertion defaults. */
    @Test
    void honorsApplicationHooks() throws SQLException {
        definition.table().addStringId();
        var store = seed("text", "'C1'");
        try (var module = new DataModule() {
            /** Maps public numeric text to the local key format. */
            @Override
            protected Object jsonConvertRowId(String id) {
                return "C" + id;
            }
            /** Supplies a default before creating the packet. */
            @Override
            protected void setDefaultValues() {
                currentRow().set("Caption", "New customer");
            }
        }) {
            module.initialize(definition);
            module.jsonEdit("1");
            assertEquals("C1", module.lastEditedId());
            assertEquals("C1", summary(module, "1").get("Key"));
            var draft = module.jsonInsert();
            assertEquals("New customer", draft.tables().getFirst().rows().getFirst().data()[1]);
            assertEquals(1, store.int64Result("select count(*) from Customer", -1));
            module.cancel();
            module.jsonDelete("1");
            assertEquals("C1", module.lastDeletedId());
        }
    }
    /** Both adapters dispatch to the versioned overload and preserve the original version. */
    @Test
    void dispatchesVersionedDelete() throws SQLException {
        definition.table().addIntegerId();
        seed("integer", "42");
        String version = UUID.randomUUID().toString();
        try (var module = new DataModule() {
            private int calls;

            //  ● Delete overrides
            /** Detects any loss of the version in the adapters. */
            @Override
            public void delete(Object rowId) {
                fail("The expected version was discarded.");
            }
            /** Checks that JSON text IDs are converted before dispatch. */
            @Override
            public void delete(Object rowId, String expectedRowVersion) {
                assertEquals(42, rowId);
                assertEquals(version, expectedRowVersion);
                calls++;
            }
        }) {
            module.initialize(definition);
            module.jsonDelete("42", version);
            module.deleteAsync(42, version).toCompletableFuture().join();
            assertEquals(2, module.calls);
        }
    }
    /** A SQL failure must retain its status instead of becoming a missing-item exception. */
    @Test
    void preservesLoadFailure() throws SQLException {
        definition.table().addInt64Id();
        var store = seed("integer", "1");
        try (var module = definition.create()) {
            module.jsonEdit("1");
            assertThrows(NumberFormatException.class, () -> module.jsonEdit("9223372036854775808"));
            assertNull(module.lastTableSetResult());
            store.execSql("drop table Customer");
            assertThrows(SQLException.class, () -> module.jsonEdit("1"));
            assertEquals(TableSetResultStatus.LoadFailed, module.lastTableSetResult().status());
        }
    }

    //  ● JSON packet validation
    /** Both entry points must reject structural errors before applying any rows. */
    @Test
    void checksCompleteTreeBeforeRestore() throws SQLException {
        definition.table().addStringId();
        var store = seed("text", "'C1'");
        var detail = definition.table().addDetail("Lines", "Id", "ParentId");
        detail.addStringId();
        detail.addString("ParentId", 40);
        store.execSql("create table Lines(Id text primary key, ParentId text)");
        try (var module = definition.create()) {
            var packet = module.jsonEdit("C1");
            var result = module.lastTableSetResult();
            packet.tables().removeLast();
            assertThrows(IllegalArgumentException.class, () -> module.jsonCommit(packet));
            assertNotNull(result);
            assertNull(module.lastTableSetResult());
            assertEquals("C1", module.id());
        }
        try (var module = definition.create()) {
            var invalid = List.<Consumer<JsonDataModule>>of(
                    packet -> packet.setName("Other"),
                    packet -> packet.setTables(null),
                    packet -> packet.tables().removeLast(),
                    packet -> packet.tables().add(null),
                    packet -> packet.tables().getLast().setName(" "),
                    packet -> packet.tables().getLast().setName("customer"),
                    packet -> {
                        var extra = new JsonDataTable();
                        extra.setName("Other");
                        packet.tables().add(extra);
                    },
                    packet -> packet.tables().getLast().setColumns(null),
                    packet -> packet.tables().getLast().columns().removeLast(),
                    packet -> packet.tables().getLast().columns().add(new JsonDataColumn()),
                    packet -> packet.tables().getLast().columns().set(0, null),
                    packet -> Collections.swap(packet.tables().getLast().columns(), 0, 1));
            for (var change : invalid) {
                var packet = module.jsonInitialize();
                packet.setState(DataMode.Edit.value());
                var row = new JsonDataRow();
                row.setState(DataRowState.Unchanged.value());
                row.setData(new Object[]{"C1", "First"});
                packet.tables().getFirst().rows().add(row);
                change.accept(packet);
                assertThrows(IllegalArgumentException.class, () -> module.jsonCommit(packet));
                assertThrows(IllegalArgumentException.class, () -> module.jsonGetRowDefaults("Lines", "C1", packet));
                assertEquals(DataMode.None, module.state());
                assertEquals(0, module.itemTable().rowCount());
                assertFalse(module.itemTable().isLoadingData());
            }
        }
    }
    /** A top default requires an empty tree, including the list of deleted rows. */
    @Test
    void checksTopDefaults() throws SQLException {
        definition.table().addStringId();
        var store = seed("text", "'C1'");
        try (var module = new DataModule() {
            /** Supplies an application-specific default for the response. */
            @Override
            protected void setDefaultValues() {
                currentRow().set("Caption", "Default");
            }
        }) {
            module.initialize(definition);
            var packet = module.jsonInitialize();
            assertThrows(IllegalArgumentException.class, () -> module.jsonGetRowDefaults(" ", null, packet));
            assertThrows(IllegalArgumentException.class, () -> module.jsonGetRowDefaults("Customer", " ", packet));
            var table = packet.tables().getFirst();
            table.deleted().add(new JsonDataRow());
            assertThrows(IllegalArgumentException.class, () -> module.jsonGetRowDefaults("Customer", null, packet));
            table.deleted().clear();
            table.rows().add(new JsonDataRow());
            assertThrows(IllegalArgumentException.class, () -> module.jsonGetRowDefaults("Customer", null, packet));
            table.rows().clear();
            var defaults = module.jsonGetRowDefaults("customer", "", packet);
            assertEquals("Default", defaults.rows().getFirst().data()[1]);
            assertTrue(table.rows().isEmpty());
            assertEquals(1, store.int64Result("select count(*) from Customer", -1));
        }
    }
    /** Reads name-only column descriptions, enforces parent selection and releases failed loads. */
    @Test
    void restoresBrowserDefaults() throws SQLException {
        definition.table().addStringId();
        var store = seed("text", "'C1'");
        var detail = definition.table().addDetail("Lines", "Id", "ParentId");
        detail.addStringId();
        detail.addString("ParentId", 40);
        detail.addString("Label", 40);
        store.execSql("create table Lines(Id text primary key, ParentId text, Label text)");
        var packet = Json.deserialize("""
                {"Name":"customers","State":4,"Tables":[
                  {"Name":"lines","Columns":[{"Name":"Id"},{"Name":"ParentId"},{"Name":"Label"}]},
                  {"Name":"customer","Columns":[{"Name":"ID"},{"Name":"caption"}],
                   "Rows":[{"State":2,"Data":["C1","First"]}]}
                ]}
                """, JsonDataModule.class);
        try (var module = new DataModule() {
            /** Derives the default from the selected master. */
            @Override
            protected void setDefaultValues(MemTable tbl, DataRow row) {
                row.set("Label", currentRow().get("Caption"));
            }
        }) {
            module.initialize(definition);
            assertThrows(IllegalArgumentException.class, () -> module.jsonGetRowDefaults("Lines", "", packet));
            packet.setState(0);
            assertThrows(IllegalArgumentException.class, () -> module.jsonGetRowDefaults("Lines", "C1", packet));
            packet.setState(4);
            var result = module.jsonGetRowDefaults("LINES", "c1", packet);
            assertEquals("C1", result.rows().getFirst().data()[1]);
            assertEquals("First", result.rows().getFirst().data()[2]);
            assertEquals(0, store.int64Result("select count(*) from Lines", -1));
        }
        try (var module = definition.create()) {
            assertThrows(IllegalArgumentException.class, () -> module.jsonGetRowDefaults("Lines", "C2", packet));
        }
        try (var module = definition.create()) {
            packet.tables().getFirst().rows().add(new JsonDataRow());
            assertThrows(IllegalArgumentException.class, () -> module.jsonCommit(packet));
            assertFalse(module.itemTable().isLoadingData());
            assertFalse(module.getTable("Lines").isLoadingData());
            assertNull(module.lastTableSetResult());
        }
    }

    //  ● Packet ownership
    /** A well-formed packet cannot claim a foreign line or use it as an unchanged ancestor. */
    @ParameterizedTest
    @ValueSource(strings = {"update", "delete", "added child", "orphan", "reparent"})
    void rejectsInvalidOwnership(String change) throws SQLException {
        definition.table().addStringId();
        var store = seed("text", "'A'");
        var address = definition.table().addDetail("Address", "Id", "CustomerId");
        address.addStringId();
        address.addString("CustomerId", 40);
        address.addString("City", 40);
        var note = address.addDetail("AddressNote", "Id", "AddressId");
        note.addStringId();
        note.addString("AddressId", 40);
        store.execSql("create table Address(Id text primary key, CustomerId text, City text)");
        store.execSql("create table AddressNote(Id text primary key, AddressId text)");
        store.execSql("insert into Customer values('B','Other')");
        store.execSql("insert into Address values('X','A','Athens'),('Y','B','Patras'),('Z','A','Rome')");
        store.execSql("insert into AddressNote values('N','X')");
        try (var client = definition.create(); var server = definition.create()) {
            assertTrue(client.edit("A"));
            client.currentRow().set("Caption", "Pending");
            var tblAddress = client.getTable("Address");
            var tblNote = client.getTable("AddressNote");
            switch (change) {
                case "update" -> tblAddress.loadRow("Y", "A", "Patras").set("City", "Changed");
                case "delete" -> tblAddress.loadRow("Y", "A", "Patras").remove();
                case "added child", "orphan" -> {
                    if (change.equals("added child")) {
                        tblAddress.loadRow("Y", "A", "Patras");
                    }
                    // Set the submitted link after MemTable assigns the current parent's key.
                    var noteRow = tblNote.addNewRow();
                    noteRow.set("AddressId", change.equals("orphan") ? "Missing" : "Y");
                }
                case "reparent" -> tblNote.rows().getFirst().set("AddressId", "Z");
                default -> fail(change);
            }
            var packet = Json.deserialize(Json.serialize(client.jsonInitialize()), JsonDataModule.class);
            var error = assertThrows(IllegalStateException.class, () -> server.jsonCommit(packet));
            assertEquals(TableSetResultStatus.CommitFailed, server.lastTableSetResult().status());
            assertSame(error, server.lastTableSetResult().exception());
            assertTrue(error.getMessage().contains(change.equals("orphan") ? "Invalid parent" : "ownership"),
                    error::getMessage);
            assertEquals("First", store.stringResult("select Caption from Customer where Id='A'"));
            assertEquals("Patras", store.stringResult("select City from Address where Id='Y'"));
            assertEquals("B", store.stringResult("select CustomerId from Address where Id='Y'"));
            assertEquals("X", store.stringResult("select AddressId from AddressNote where Id='N'"));
            assertEquals(1, store.integerResult("select count(*) from AddressNote", -1));
        }
    }

    //  ● Provider integration
    /** Loads and deletes a master and detail using a text ID beyond the signed 32-bit range. */
    @ParameterizedTest
    @EnumSource(DbServerType.class)
    void exchangesItems(DbServerType type) throws SQLException {
        if (type != DbServerType.Sqlite) {
            String key = "TRIPOUS_TEST_" + type.name().toUpperCase(Locale.ROOT) + "_MODULE_CONNECTION_STRING";
            String source = System.getenv(key);
            assumeTrue(source != null && !source.isBlank(), key + " is not configured.");
            info.setDbServerType(type);
            info.setConnectionString(source);
        }
        Db.connections().add(info);
        var store = new SqlStore(info);
        String suffix = UUID.randomUUID().toString().replace("-", "").substring(0, 12).toUpperCase(Locale.ROOT);
        String root = "TPJ" + suffix;
        String child = "TPK" + suffix;
        String number = type == DbServerType.Oracle ? "number(18,0)" : "bigint";
        String text = type == DbServerType.Oracle ? "varchar2(40 char)" : "varchar(40)";
        definition.table().setName(root);
        definition.table().addInt64Id();
        definition.table().addString("Caption", 40);
        var detail = definition.table().addDetail(child, "Id", "ParentId");
        detail.addInt64Id();
        detail.addInt64("ParentId");
        store.execSql("create table " + root + " (Id " + number + " primary key, Caption " + text + ")");
        try {
            store.execSql("create table " + child + " (Id " + number + " primary key, ParentId "
                    + number + " not null, foreign key (ParentId) references " + root + "(Id))");
            try {
                store.execSql("insert into " + root + " values (5000000000, 'First')");
                store.execSql("insert into " + root + " values (5000000001, 'Second')");
                store.execSql("insert into " + child + " values (10, 5000000000)");
                try (var module = definition.create()) {
                    exercisePackets(module);
                    assertEquals(1, store.int64Result("select count(*) from " + root, -1));
                    assertEquals(0, store.int64Result("select count(*) from " + child, -1));
                }
            } finally {
                store.execSql("drop table " + child);
            }
        } finally {
            store.execSql("drop table " + root);
        }
    }
    /** Checks packet contents, current state, typed lookups and repeated deletion. */
    private void exercisePackets(DataModule module) throws SQLException {
        var initial = module.jsonInitialize();
        assertEquals(DataMode.None.value(), initial.state());
        assertEquals(2, initial.tables().size());
        assertTrue(initial.tables().getFirst().rows().isEmpty());
        var draft = module.jsonInsert();
        assertEquals(DataMode.Insert.value(), draft.state());
        assertEquals(DataRowState.Added.value(), draft.tables().getFirst().rows().getFirst().state());
        assertEquals("Added", summary(module, "").get("RowState"));
        module.cancel();
        var loaded = Json.deserialize(Json.serialize(module.jsonEdit("5000000000")), JsonDataModule.class);
        assertEquals(DataMode.Edit.value(), loaded.state());
        assertEquals(5000000000L, module.lastEditedId());
        assertEquals("First", loaded.tables().getFirst().rows().getFirst().data()[1]);
        assertEquals(5000000000L, loaded.tables().getLast().rows().getFirst().data()[1]);
        assertEquals(5000000001L, summary(module, "5000000001").get("Key"));
        assertEquals("Second", module.currentRow().get("Caption"));
        assertThrows(NoSuchElementException.class, () -> module.jsonGetFactBoxes("5000000002"));
        assertEquals(TableSetResultStatus.NotFound, module.lastTableSetResult().status());
        module.jsonDelete("5000000000");
        assertEquals(TableSetResultStatus.Success, module.lastTableSetResult().status());
        assertEquals(5000000000L, module.lastDeletedId());
        assertThrows(NoSuchElementException.class, () -> module.jsonEdit("5000000000"));
        assertEquals(TableSetResultStatus.NotFound, module.lastTableSetResult().status());
        module.jsonDelete("5000000000");
        assertEquals(TableSetResultStatus.NotFound, module.lastTableSetResult().status());
    }
}
