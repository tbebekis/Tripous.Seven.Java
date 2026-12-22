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
import tripous.Json;

import java.nio.file.Path;
import java.sql.SQLException;
import java.util.Locale;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.UUID;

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
