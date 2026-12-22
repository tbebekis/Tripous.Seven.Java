/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import tripous.AppUser;
import tripous.Json;
import tripous.UserContext;
import tripous.UserLevel;

import java.nio.file.Path;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/** Exercises the administrative profile projection on isolated system tables. */
class SysAppUserDataModuleTest {
    private final String languages = DbConfig.sysLangTableName();
    private final String users = DbConfig.sysAppUserTableName();
    private final boolean completion = DbConfig.allowUpdatingTableSchema();
    private final UserContext admin = actor("ADMIN", UserLevel.Admin, true);
    private ModuleDef definition;

    /** Drops only a table successfully created by this fixture. */
    private static final class TestTable implements AutoCloseable {
        private final SqlStore store;
        private final String name;

        //  ● Construction
        /** Uses the same portable DDL as the system installer. */
        TestTable(SqlStore store, DataTableDef schema) throws SQLException {
            this.store = store;
            name = schema.name();
            store.createTable(schema.getDefText());
        }

        //  ● Cleanup
        /** Removes the table before any tables it references. */
        @Override
        public void close() throws SQLException {
            store.execSql("drop table " + name + (store.serverType() == DbServerType.Oracle ? " purge" : ""));
        }
    }

    //  ● Fixture
    /** Builds a caller with a known account identity. */
    private static UserContext actor(String id, UserLevel level, boolean active) {
        return new UserContext(AppUser.builder().id(id).userLevel(EnumSet.of(level)).isActive(active).build());
    }
    /** Restores system names and removes temporary registrations. */
    @AfterEach
    void cleanup() {
        DbConfig.setSysLangTableName(languages);
        DbConfig.setSysAppUserTableName(users);
        DbConfig.setAllowUpdatingTableSchema(completion);
        if (definition != null) {
            DataRegistry.modules().remove(definition);
            DataRegistry.lookups().remove(DataRegistry.lookups().get("UserLevel"));
            DataRegistry.lookups().remove(DataRegistry.lookups().get("AppUserCulture"));
        }
    }
    /** Seeds accounts with dummy credentials and languages with missing or inactive culture names. */
    private void seed(SqlStore store) throws SQLException {
        for (String values : List.of("'staff', 'staff', 'Staff', 2", "'admin', 'admin', 'Admin', 4",
                "'god', 'god', 'God', 4096")) {
            store.execSql("insert into " + DbConfig.sysAppUserTableName()
                    + " (Id, UserName, FullName, UserLevelId, Password, Salt) values (" + values + ", 'dummy', 'salt')");
        }
        int index = 0;
        for (String values : List.of("'el-GR', 1, 0", "'en-US', 0, 0", "null, 1, 0", "'', 1, 0",
                "'   ', 1, 0", "'de-DE', 2, 0", "'fr-FR', -1, -1")) {
            String id = "L" + index++;
            store.execSql("insert into " + DbConfig.sysLangTableName()
                    + " (Id, Code, Name, CultureName, IsActive, IsDefault) values ('" + id + "', '" + id + "', '" + id
                    + "', " + values + ")");
        }
    }

    //  ● Profile policy
    /** Checks the two lookups, filtered list and credential exclusions. */
    private void checkRegistration() throws SQLException {
        assertThrows(SecurityException.class, definition::create);
        assertThrows(SecurityException.class, () -> definition.create(actor("staff", UserLevel.User, true)));
        var cultures = DataRegistry.lookups().get("AppUserCulture").create();
        assertEquals(4, cultures.getList().size());
        assertEquals(List.of("fr-FR", "el-GR", "de-DE"), cultures.getList().stream()
                .filter(item -> !item.isNullItem()).map(LookupItem::value).toList());
        assertTrue(cultures.findItem(null).isNullItem());
        assertEquals("L0", cultures.findItem("el-GR").displayText());
        var levels = DataRegistry.lookups().get("UserLevel").create();
        assertEquals("User", levels.findItem(2).displayText());
        try (var module = definition.create(admin)) {
            assertInstanceOf(SysAppUserDataModule.class, module);
            var filters = new JsonSelectFilters();
            var filter = new JsonSelectFilter();
            filter.setName("UserLevel");
            filter.setValue("User");
            filters.add(filter);
            var result = module.jsonSelectList("Default", filters).table();
            assertEquals(1, result.rows().size());
            assertTrue(Arrays.asList(result.rows().getFirst().data()).contains("User"));
            assertFalse(module.listTable().containsColumn("UserLevelId"));
            for (String name : List.of("Password", "Salt")) {
                assertFalse(module.itemTable().containsColumn(name));
                assertFalse(module.listTable().containsColumn(name));
            }
            for (String name : List.of("UserName", "Password", "Salt", "LastLoginAt", "PasswordChangedAt")) {
                assertFalse(module.itemTable().sqls().updateRowSql().toLowerCase(Locale.ROOT)
                        .contains(name.toLowerCase(Locale.ROOT)));
            }
            assertThrows(UnsupportedOperationException.class, module::insert);
            assertThrows(UnsupportedOperationException.class, () -> module.delete("staff"));
            assertThrows(UnsupportedOperationException.class, module::listSave);
            module.itemTable().addNewRow();
            assertThrows(UnsupportedOperationException.class, () -> module.checkCanCommit(true));
        }
    }
    /** Interleaves an account service write with a local edit and checks protected columns. */
    private void checkLocal(SqlStore store) throws SQLException {
        try (var module = definition.create(admin)) {
            assertTrue(module.edit("staff"));
            store.execSql("update " + DbConfig.sysAppUserTableName()
                    + " set LastLoginAt=CURRENT_TIMESTAMP, PasswordChangedAt=CURRENT_TIMESTAMP where Id='staff'");
            module.currentRow().set("Phone", "123");
            module.commit(true);
            assertEquals("123", module.currentRow().get("Phone"));
            assertNotNull(module.currentRow().get("LastLoginAt"));
            assertNotNull(module.currentRow().get("PasswordChangedAt"));
        }
        for (String name : List.of("UserName", "LastLoginAt", "PasswordChangedAt")) {
            var field = definition.table().getField(name);
            assertTrue(field.isReadOnlyUI());
            assertTrue(field.isNoInsertOrUpdate());
            try (var module = definition.create(admin)) {
                assertTrue(module.edit("staff"));
                module.currentRow().set(name, name.equals("UserName") ? "renamed" : null);
                assertThrows(IllegalStateException.class, () -> module.commit(true));
            }
        }
        try (var module = definition.create(admin)) {
            assertTrue(module.edit("staff"));
            module.currentRow().remove();
            assertThrows(UnsupportedOperationException.class, () -> module.checkCanCommit(true));
        }
    }
    /** Tests forbidden changes against the original identity and user level. */
    private void denied(UserContext actor, String id, String field, Object value) throws SQLException {
        try (var module = definition.create(actor)) {
            assertTrue(module.edit(id));
            module.currentRow().set(field, value);
            assertThrows(SecurityException.class, () -> module.commit(true));
        }
    }
    /** Covers self-deactivation, administrator status and the bootstrap account. */
    private void checkActivation() throws SQLException {
        var god = actor("god", UserLevel.God, true);
        denied(admin, "admin", "IsActive", 0);
        denied(admin, "staff", "UserLevelId", UserLevel.God.value() | UserLevel.Admin.value());
        denied(admin, "god", "FullName", "Changed");
        denied(god, "god", "UserLevelId", UserLevel.Admin.value());
        denied(god, "god", "IsActive", 0);
        denied(actor("admin", UserLevel.Admin, false), "staff", "IsActive", 0);
    }
    /** Preserves stored flag values while filtering by logical activation. */
    private void checkIntegerFlags() throws SQLException {
        var filters = new JsonSelectFilters();
        var filter = new JsonSelectFilter();
        filter.setName("IsActive");
        filter.setValue(true);
        filters.add(filter);
        try (var module = definition.create(admin); var list = definition.create(admin)) {
            for (int active : new int[]{2, -1, 0, 1}) {
                assertTrue(module.edit("staff"));
                module.currentRow().set("IsActive", active);
                module.commit(true);
                assertEquals(active, module.currentRow().get("IsActive"));
                assertEquals(active == 0 ? 2 : 3, list.jsonSelectList("Default", filters).table().rows().size());
            }
        }
    }
    /** Rejects undefined bits locally and remotely while retaining None and valid combinations. */
    private void checkUserLevels() throws SQLException {
        try (var module = definition.create(admin); var server = definition.create(admin)) {
            for (int level : new int[]{16, 18, -1}) {
                assertTrue(module.edit("staff"));
                module.currentRow().set("UserLevelId", level);
                var packet = new JsonDataModule(module);
                assertThrows(IllegalArgumentException.class, () -> server.jsonCommit(packet));
                server.cancel();
                assertThrows(IllegalArgumentException.class, () -> module.commit(true));
                module.cancel();
            }
            for (int level : new int[]{0, UserLevel.User.value() | UserLevel.Admin.value(), UserLevel.User.value()}) {
                assertTrue(module.edit("staff"));
                module.currentRow().set("UserLevelId", level);
                module.commit(true);
                assertEquals(level, module.currentRow().get("UserLevelId"));
            }
        }
    }

    //  ● JSON
    /** Rejects invalid structure and state before any profile can be changed. */
    private void checkPackets(DataModule server, JsonDataModule packet) throws SQLException {
        var tblPacket = packet.tables().getFirst();
        var row = tblPacket.rows().getFirst();
        for (var state : List.of(DataRowState.Added, DataRowState.Unchanged, DataRowState.Deleted)) {
            row.setState(state.value());
            assertThrows(IllegalArgumentException.class, () -> server.jsonCommit(packet));
        }
        row.setState(DataRowState.Modified.value());
        tblPacket.setDeleted(List.of(row));
        assertThrows(IllegalArgumentException.class, () -> server.jsonCommit(packet));
        tblPacket.setDeleted(List.of());
        tblPacket.setRows(List.of(row, row));
        assertThrows(IllegalArgumentException.class, () -> server.jsonCommit(packet));
        tblPacket.setRows(List.of(row));
        packet.setName("Other");
        assertThrows(IllegalArgumentException.class, () -> server.jsonCommit(packet));
        packet.setName("sysappusers");
        tblPacket.setName(DbConfig.sysAppUserTableName().toLowerCase(Locale.ROOT));
        Collections.swap(tblPacket.columns(), 0, 1);
        assertThrows(IllegalArgumentException.class, () -> server.jsonCommit(packet));
        Collections.swap(tblPacket.columns(), 0, 1);
        var last = tblPacket.columns().removeLast();
        assertThrows(IllegalArgumentException.class, () -> server.jsonCommit(packet));
        tblPacket.columns().add(last);
    }
    /** Uses a fresh server and a packet that misrepresents protected fields. */
    private void checkJson(SqlStore store) throws SQLException {
        try (var client = definition.create(admin); var server = definition.create(admin)) {
            var packet = Json.deserialize(Json.serialize(client.jsonEdit("staff")), JsonDataModule.class);
            checkPackets(server, packet);
            var data = packet.tables().getFirst().rows().getFirst().data();
            var tbl = client.itemTable();
            data[tbl.indexOfColumn("UserName")] = "forged";
            data[tbl.indexOfColumn("LastLoginAt")] = null;
            data[tbl.indexOfColumn("PasswordChangedAt")] = null;
            data[tbl.indexOfColumn("UserLevelId")] = UserLevel.God.value();
            assertThrows(SecurityException.class, () -> server.jsonCommit(packet));
            server.cancel();
            var names = List.of("FullName", "UserLevelId", "CultureCode", "Email", "Phone", "IsActive", "Remarks");
            var values = List.of("Edited", 4, "el-GR", "staff@example.org", "456", 0, "Notes");
            for (int i = 0; i < names.size(); i++) {
                data[tbl.indexOfColumn(names.get(i))] = values.get(i);
            }
            var result = server.jsonCommit(packet).tables().getFirst().rows().getFirst().data();
            for (int i = 0; i < names.size(); i++) {
                assertEquals(values.get(i), result[tbl.indexOfColumn(names.get(i))], names.get(i));
            }
            assertEquals("staff", result[tbl.indexOfColumn("UserName")]);
            assertNotNull(result[tbl.indexOfColumn("LastLoginAt")]);
            assertNotNull(result[tbl.indexOfColumn("PasswordChangedAt")]);
        }
        try (var tbl = store.select("select Id from " + DbConfig.sysAppUserTableName()
                + " where Id='staff' and Password='dummy' and Salt='salt' and IsActive=0")) {
            assertEquals(1, tbl.rows().size());
        }
    }

    //  ● User level combinations
    /** Counts distinct bits only and checks both sides of the registration limit. */
    @Test
    void limitsIndividualFlags() {
        var declarations = new ArrayList<UserLevelLookupSource.Level>();
        for (int i = 9; i >= 0; i--) {
            declarations.add(new UserLevelLookupSource.Level(1 << i, "Flag" + i));
        }
        declarations.add(new UserLevelLookupSource.Level(0, "None"));
        declarations.add(new UserLevelLookupSource.Level(1, "Alias"));
        declarations.add(new UserLevelLookupSource.Level(3, "Composite"));
        var levels = UserLevelLookupSource.buildLevels(declarations);
        assertEquals(1024, levels.size());
        assertEquals("Flag0, Flag1", levels.get(3).text());
        assertEquals(1023, levels.getLast().value());
        declarations.add(new UserLevelLookupSource.Level(4096, "God"));
        assertThrows(IllegalStateException.class, () -> UserLevelLookupSource.buildLevels(declarations));
    }
    /** Builds expected labels independently and stores one profile for each possible mask. */
    private void checkLevelLabels(SqlStore store) throws SQLException {
        var expected = new LinkedHashMap<String, String>();
        var choices = new ArrayList<LookupItem>();
        var lookup = DataRegistry.lookups().get("UserLevel").create();
        assertInstanceOf(UserLevelLookupSource.class, lookup);
        try (var transaction = store.beginTransactionContext()) {
            for (int mask = 0; mask <= 0x110F; mask++) {
                if ((mask & ~0x110F) != 0) {
                    continue;
                }
                var names = new ArrayList<String>();
                for (var level : UserLevel.values()) {
                    if ((level.value() & mask) != 0) {
                        names.add(level.name());
                    }
                }
                String label = mask == 0 ? "None" : String.join(", ", names);
                String id = "U" + mask;
                expected.put(id, label);
                if (mask <= 4096) {
                    choices.add(new LookupItem(mask, label));
                } else {
                    assertNull(lookup.findItem(mask));
                }
                store.execSql(transaction, "insert into " + DbConfig.sysAppUserTableName()
                        + " (Id, UserName, FullName, UserLevelId, Password, Salt)"
                        + " values (:Id, :UserName, 'Profile', :UserLevelId, 'dummy', 'salt')",
                        new SqlParams().add("Id", id).add("UserName", id).add("UserLevelId", mask));
            }
            transaction.commit();
        }
        assertEquals(33, choices.size());
        var items = lookup.getList();
        assertEquals(choices, items);
        lookup.clearList();
        lookup.reload();
        assertSame(items, lookup.getList());
        assertEquals(choices, items);
        try (var module = definition.create(admin)) {
            var select = definition.selectList().get("Default");
            module.listSelect(select);
            assertEquals(64, module.listTable().rowCount());
            for (var row : module.listTable().rows()) {
                assertEquals(expected.remove(row.get("Id")), row.get("UserLevel"));
            }
            assertTrue(expected.isEmpty());
            assertEquals(ConditionOp.Contains, select.filterDefs().get("UserLevel").conditionOp());
            var filters = new JsonSelectFilters();
            var filter = new JsonSelectFilter();
            filter.setName("UserLevel");
            filters.add(filter);
            for (String value : List.of("Admin", "Adm")) {
                filter.setValue(value);
                assertEquals(32, module.jsonSelectList("Default", filters).table().rows().size());
            }
            filter.setConditionOp("Equal");
            filter.setValue("Admin");
            var rows = module.jsonSelectList("Default", filters).table().rows();
            assertEquals(1, rows.size());
            assertTrue(Arrays.asList(rows.getFirst().data()).contains("U4"));
        }
    }
    /** Preserves the stored mask across local and JSON edits even when the lookup omits it. */
    private void checkLevelEdits() throws SQLException {
        var god = actor("U4096", UserLevel.God, true);
        for (int mask : new int[]{6, 4096, 4100}) {
            String id = "U" + mask;
            try (var module = definition.create(god); var server = definition.create(god);
                 var reloaded = definition.create(god)) {
                assertTrue(module.edit(id));
                module.currentRow().set("Phone", "123");
                module.commit(true);
                assertEquals(mask, module.currentRow().get("UserLevelId"));
                assertTrue(module.edit(id));
                module.currentRow().set("Phone", "456");
                server.jsonCommit(new JsonDataModule(module));
                assertTrue(reloaded.edit(id));
                assertEquals("456", reloaded.currentRow().get("Phone"));
                assertEquals(mask, reloaded.currentRow().get("UserLevelId"));
                reloaded.currentRow().set("UserLevelId", mask == 6 ? 4100 : 6);
                assertThrows(SecurityException.class, () -> reloaded.commit(true));
            }
        }
    }

    //  ● Providers
    /** Exercises local and remote edits on the actual system schema. */
    @ParameterizedTest
    @EnumSource(DbServerType.class)
    void updatesProfiles(DbServerType type, @TempDir Path directory) throws SQLException {
        runProfiles(type, directory, false);
    }
    /** Exercises the level projection, lookup, filtering and profile protections on each provider. */
    @ParameterizedTest
    @EnumSource(DbServerType.class)
    void displaysUserLevels(DbServerType type, @TempDir Path directory) throws SQLException {
        runProfiles(type, directory, true);
    }
    /** Installs isolated tables for one profile scenario. */
    private void runProfiles(DbServerType type, Path directory, boolean combinations) throws SQLException {
        String suffix = UUID.randomUUID().toString().replace("-", "").substring(0, 10).toUpperCase(Locale.ROOT);
        var info = new DbConnectionInfo();
        info.setName("SystemDefs" + suffix);
        info.setDbServerType(type);
        if (type == DbServerType.Sqlite) {
            info.setConnectionString("Database=" + directory.resolve("system.db"));
        } else {
            String key = "TRIPOUS_TEST_" + type.name().toUpperCase(Locale.ROOT) + "_MODULE_CONNECTION_STRING";
            String source = System.getenv(key);
            assumeTrue(source != null && !source.isBlank(), key + " is not configured.");
            info.setConnectionString(source);
        }

        DbConfig.setSysLangTableName("TPL" + suffix);
        DbConfig.setSysAppUserTableName("TPU" + suffix);
        Db.connections().add(info);
        var store = new SqlStore(info);
        try (var appUsers = new TestTable(store, SystemSchemaVersion1.createAppUserTable());
                var languages = new TestTable(store, SystemSchemaVersion1.createLanguageTable())) {
            assertNull(DataRegistry.lookups().find("UserLevel"));
            assertNull(DataRegistry.lookups().find("AppUserCulture"));
            definition = SystemDefs.registerAppUsersModule(info.name());
            DbConfig.setAllowUpdatingTableSchema(true);
            if (combinations) {
                checkLevelLabels(store);
                checkLevelEdits();
                return;
            }
            seed(store);
            checkRegistration();
            checkLocal(store);
            checkActivation();
            checkIntegerFlags();
            checkUserLevels();
            DbConfig.setAllowUpdatingTableSchema(false);
            checkJson(store);
        } finally {
            Db.connections().remove(info.name());
            DbSchemas.remove(info.name());
        }
    }
}
