/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.tests;

import java.nio.file.Path;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import minicrm.lib.*;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tripous.AppUser;
import tripous.Json;
import tripous.UserContext;
import tripous.UserLevel;
import tripous.data.*;
import tripous.remoteops.RemOp;
import tripous.remoteops.RemoteOperations;
import tripous.remoteops.RemoteRequest;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises the shared sample against a fresh SQLite database. */
class MiniCrmTest {
    private final String previous = DbConfig.defaultConnectionName();
    private final String name = "CRM" + UUID.randomUUID().toString().replace("-", "");
    private final List<Runnable> restores = new ArrayList<>();
    private final Host host = new Host();
    private SqlStore store;
    private Path file;

    /** Supplies a desktop-style first run with a saved connection. */
    private static class Host extends AppDbBase {
        //  ● Construction
        /** Enables the optional seed records. */
        Host() {
            super(true);
        }

        //  ● Startup
        /** Uses the first-run path when the connection has not been saved yet. */
        void open(Path file) throws Exception {
            initializeConnection(loadSavedConnection(file, null, null), file, false);
        }
    }

    //  ● Fixture
    /** Restores the process-wide registrations after each sample run. */
    private <T> void isolate(List<T> list) {
        var old = new ArrayList<>(list);
        list.clear();
        restores.add(() -> {
            list.clear();
            list.addAll(old);
        });
    }
    /** Prepares both schemas and registers all descriptors. */
    @BeforeEach
    void prepare(@TempDir Path directory) throws Exception {
        isolate(DataRegistry.modules());
        isolate(DataRegistry.locators());
        isolate(DataRegistry.lookups());
        isolate(DataRegistry.configProperties());
        isolate(DataRegistry.codeProviders());
        DbConfig.setDefaultConnectionName(name);
        file = directory.resolve("connections.json");
        host.open(file);
        assertNull(host.getReadyConnection());
        host.createDatabase(DbServerType.Sqlite, "Database=" + directory.resolve("crm.db"));
        store = SqlStores.createDefaultSqlStore();
        Registry.registerDescriptors();
        AppSettings.registerDesktopPreferences();
        DataRegistry.modules().checkDescriptors();
    }
    /** Removes the private connection and restores the original descriptors. */
    @AfterEach
    void restore() {
        DbConfig.setDefaultConnectionName(previous);
        Db.connections().remove(name);
        DbSchemas.remove(name);
        Schemas.list().removeIf(schema -> name.equals(schema.connectionName()));
        restores.forEach(Runnable::run);
    }
    /** Creates the registered module through its public factory. */
    private DataModule open(String module) throws SQLException {
        return DataRegistry.modules().get(module).create();
    }

    //  ● Shared services
    /** All hosts install session storage in the first CRM schema version. */
    @Test
    void sessionSchema() throws Exception {
        var schema = Registry.registerSchemas(name);
        assertEquals(1, schema.versions().size());
        assertTrue(schema.exists(1));
        var ini = new DbIni(host.getReadyConnection());
        assertEquals(1, ini.readInteger("Database.Version." + name + "." + Registry.SchemaDomain, -1));
        assertEquals("Id,FriendlyName,Xml", store.stringResult(
                "select group_concat(name) from pragma_table_info('DataProtectionKey')"));
        assertEquals(1, store.integerResult("""
                select count(*) from pragma_foreign_key_list('AppUserSession')
                where "table" = 'SYS_APP_USER' and "from" = 'AppUserId' and "to" = 'Id'
                """, -1));
        for (String column : List.of("AppUserId", "ExpiresAt", "RevokedAt")) {
            String index = "IX_AppUserSession_" + column;
            assertEquals(column, store.stringResult("select name from pragma_index_info('" + index + "')"));
        }
    }
    /** Checks the sample version, system registrations and all four lists. */
    @Test
    void startsAndLists() throws Exception {
        SampleData.load(host.getReadyConnection());
        assertTrue(store.tableExists("DataProtectionKey"));
        assertTrue(store.tableExists("AppUserSession"));
        assertArrayEquals(new String[]{"en-US", "el-GR"}, AppDbBase.loadLoginCultures());
        assertEquals(10, MiniCrmCommands.create(true).size());
        assertEquals(9, MiniCrmCommands.create().size());
        for (String module : List.of("Customer", "Contact", "Activity", "ActivityType")) {
            try (var data = open(module)) {
                assertEquals(module.equals("ActivityType") ? 4 : 2, data.listSelect(data.moduleDef().selectList().getFirst()));
            }
        }
        var ini = new DbIni(host.getReadyConnection());
        ini.writeInteger("MiniCrm.SampleData.Version", 1);
        store.execSql("update SYS_NUMBER_SERIES set Pattern = 'C-{0000}' where Id = 'CUSTOMER'");
        SampleData.load(host.getReadyConnection());
        assertEquals("C-{XXXX}", store.stringResult("select Pattern from SYS_NUMBER_SERIES where Id = 'CUSTOMER'"));
    }
    /** A second host reopens the saved connection and respects existing rows. */
    @Test
    void reopensDatabase() throws Exception {
        store.execSql("update Customer set City = 'Patras' where Id = 'CUST-001'");
        Db.connections().remove(name);
        var second = new Host();
        second.open(file);
        assertNotNull(second.getAccounts());
        assertEquals("Patras", SqlStores.createDefaultSqlStore().stringResult("select City from Customer where Id='CUST-001'"));
    }
    /** The outer projections support filters on joined labels. */
    @Test
    void filtersJoinedNames() throws Exception {
        for (String module : List.of("Contact", "Activity")) {
            try (var data = open(module)) {
                var select = data.moduleDef().selectList().getFirst();
                var filters = new SqlFilterDefs();
                filters.add((SqlFilterDef) select.filterDefs().get("Customer").clone());
                filters.get("Customer").setValue("Acme");
                if ("Activity".equals(module)) {
                    filters.add((SqlFilterDef) select.filterDefs().get("Contact").clone());
                    filters.get("Contact").setValue("Maria");
                }
                assertEquals(1, data.listSelect(select, filters));
                assertEquals("CUST-001", data.listTable().rows().getFirst().get("CustomerId"));
            }
        }
    }
    /** Accepts padded Boolean text only through the local settings path. */
    @Test
    void localBooleanSettings() throws Exception {
        var context = new UserContext(host.createFirstAccount("crmadmin", "CRM Admin", "Demo!Pass12345"));
        var def = DataRegistry.addConfigProperty("UseUsers");
        def.setTitleKey("Use Users");
        def.setKind(ConfigValueKind.Boolean).setScopes(EnumSet.of(ConfigScope.System));
        for (String value : List.of("\u00a0TrUe\u0085", " false\t")) {
            String changes = Json.serialize(new ConfigDialogChanges(ConfigScope.System, Map.of("UseUsers", value)));
            assertThrows(SecurityException.class, () -> AppSettings.saveJson(changes, context));
            AppSettings.saveJson(changes, context, true);
            assertEquals(value, Config.getValue("UseUsers", ConfigScope.System, context));
        }
        for (String value : List.of(" ", "tr ue", "1")) {
            String changes = Json.serialize(new ConfigDialogChanges(ConfigScope.System, Map.of("UseUsers", value)));
            assertEquals("Invalid value for 'Use Users'.", assertThrows(IllegalArgumentException.class,
                    () -> AppSettings.saveJson(changes, context, true)).getMessage());
        }
    }
    /** Validates scoped settings, login and session cleanup. */
    @Test
    void accountAndSettings() throws Exception {
        var user = host.createFirstAccount("crmadmin", "CRM Admin", "Demo!Pass12345");
        assertNotNull(user);
        assertNull(host.createFirstAccount("second", "Another Admin", "Other!Pass12345"));
        var context = new UserContext(user);
        var packet = Json.deserialize(AppSettings.loadJson(context), ConfigDialogPacket.class);
        assertTrue(packet.scopes().containsKey(ConfigScope.User));
        AppSettings.saveJson(Json.serialize(new ConfigDialogChanges(ConfigScope.User,
                Map.of(AppSettings.DefaultActivityType, "2", AppSettings.Theme, "Forest"))), context);
        assertEquals("Forest", Config.getValue(AppSettings.Theme, context));
        try (var data = DataRegistry.modules().get("Activity").create(context)) {
            data.insert();
            assertEquals(2, data.currentRow().get("ActivityTypeId"));
        }
        assertThrows(IllegalArgumentException.class, () -> AppSettings.saveJson(Json.serialize(
                new ConfigDialogChanges(ConfigScope.User, Map.of(AppSettings.DefaultActivityType, "99"))), context));
        var regular = new UserContext(AppUser.builder().id("regular").isActive(true).userLevel(UserLevel.User).build());
        assertThrows(SecurityException.class, () -> AppSettings.saveJson(Json.serialize(
                new ConfigDialogChanges(ConfigScope.System, Map.of(AppSettings.DefaultActivityType, "1"))), regular));
        var sessions = new WebApiUserSessions(host.getReadyConnection());
        var now = LocalDateTime.now();
        for (String id : List.of("one", "two", "three")) {
            store.execSql("insert into AppUserSession (Id,AppUserId,CreatedAt,ExpiresAt,RefreshTokenVersion)"
                    + " values (:Id,:User,:StartTime,:EndTime,1)", new SqlParams().add("Id", id)
                    .add("User", user.id()).add("StartTime", now).add("EndTime", now.plusDays(1)));
        }
        store.execSql(tx -> sessions.revokeForUser(tx, user.id(), "two"));
        assertEquals(1, sessions.deleteInactiveBatch(now, 1));
        assertEquals(1, sessions.deleteInactiveBatch(now, 10));
        assertEquals("two", store.stringResult("select Id from AppUserSession"));
        assertEquals(1, sessions.deleteInactiveBatch(now.plusDays(2), 10));
    }

    //  ● Contact ownership
    /** Both the standalone form and the customer grid resolve the same registered inputs. */
    @Test
    void restrictsRemoteContacts() {
        RemOp.initialize();
        var user = new UserContext(AppUser.builder().id("test").isActive(true).userLevel(UserLevel.Admin).build());
        for (String module : List.of("Activity", "Customer")) {
            var request = new RemoteRequest();
            request.setId(UUID.randomUUID().toString());
            request.setOperationName("Locator.Execute");
            request.setParam("ModuleName", module);
            request.setParam("TableName", "Activity");
            request.setParam("ReferenceField", "ContactId");
            assertEquals("NoResult", RemoteOperations.execute(request, user).findResult("Status"));
            request.setParam("Parameters", Map.of("CustomerId", "CUST-001"));
            var response = RemoteOperations.execute(Json.deserialize(Json.serialize(request), RemoteRequest.class), user);
            assertTrue(response.isSuccess(), response.errorText());
            assertEquals("SingleResult", response.findResult("Status"));
            request.setParam("KeyValue", "CONT-002");
            assertEquals("NoResult", RemoteOperations.execute(request, user).findResult("Status"));
        }
    }
    /** Scopes contact selection by customer and clears the previous selection on change. */
    @Test
    void changesCustomer() throws Exception {
        try (var data = open("Activity")) {
            assertTrue(data.edit("ACT-001"));
            var row = data.currentRow();
            assertEquals("Maria", row.get("Contact__FirstName"));
            var search = new LocatorRequest();
            search.setContext(LocatorContext.fromRow(DataRegistry.locators().get("Contact"), row));
            try (var result = Locators.execute(search)) {
                assertEquals(1, result.count());
                assertEquals("CONT-001", result.table().rows().getFirst().get("Id"));
            }
            search.setKeyValue("CONT-002");
            try (var result = Locators.execute(search)) {
                assertEquals(LocatorResultStatus.NoResult, result.status());
            }
            row.set("CustomerId", "CUST-002");
            assertNull(row.get("ContactId"));
            assertNull(row.get("Contact__FirstName"));
            assertNull(row.get("Contact__LastName"));
            data.commit(false);
            assertNull(store.stringResult("select ContactId from Activity where Id='ACT-001'"));
        }
    }
    /** Rejects a mismatched contact in standalone, packet and detail saves. */
    @Test
    void rejectsWrongContact() throws Exception {
        try (var data = open("Activity")) {
            data.edit("ACT-001");
            data.currentRow().set("ContactId", "CONT-002");
            try (var server = open("Activity")) {
                var packet = Json.deserialize(Json.serialize(new JsonDataModule(data)), JsonDataModule.class);
                assertThrows(TripousBusinessException.class, () -> server.jsonCommit(packet));
            }
            assertThrows(TripousBusinessException.class, () -> data.commit(false));
        }
        try (var data = open("Customer")) {
            data.edit("CUST-001");
            data.currentRow().set("City", "Changed");
            data.getTable("Activity").rows().getFirst().set("ContactId", "CONT-002");
            assertThrows(TripousBusinessException.class, () -> data.commit(false));
        }
        assertEquals("Athens", store.stringResult("select City from Customer where Id='CUST-001'"));
        assertEquals("CONT-001", store.stringResult("select ContactId from Activity where Id='ACT-001'"));
    }
    /** Allows an unused contact to move and rejects a referenced one. */
    @Test
    void checksContactMove() throws Exception {
        try (var data = open("Contact")) {
            data.edit("CONT-001");
            data.currentRow().set("CustomerId", "CUST-002");
            assertThrows(TripousBusinessException.class, () -> data.commit(false));
            assertEquals("CUST-001", store.stringResult("select CustomerId from Contact where Id='CONT-001'"));
            store.execSql("delete from Activity where ContactId='CONT-001'");
            data.commit(false);
            assertEquals("CUST-002", store.stringResult("select CustomerId from Contact where Id='CONT-001'"));
        }
    }
    /** Confirms the linked pair was removed while the second customer tree remains intact. */
    private void checkRemovedDetails(int customers) throws SQLException {
        assertEquals(customers, store.integerResult("select count(*) from Customer", -1));
        assertEquals(0, store.integerResult("select count(*) from Contact where CustomerId='CUST-001'", -1));
        assertEquals(0, store.integerResult("select count(*) from Activity where CustomerId='CUST-001'", -1));
        assertEquals(1, store.integerResult("select count(*) from Activity a join Contact c on a.ContactId=c.Id"
                + " where a.CustomerId='CUST-002' and c.CustomerId='CUST-002'", -1));
    }
    /** Marks both sibling details for removal in the same post. */
    private void removeLinkedDetails(DataModule data) throws SQLException {
        assertTrue(data.edit("CUST-001"));
        data.getTable("Activity").deleteAll(false);
        data.getTable("Contact").deleteAll(false);
    }
    /** A customer delete must remove activities before their contacts. */
    @Test
    void deletesCustomerWithLinkedDetails() throws SQLException {
        assertEquals(1, store.integerResult("pragma foreign_keys", -1));
        try (var data = open("Customer")) {
            data.delete("CUST-001");
        }
        checkRemovedDetails(1);
    }
    /** An item commit may remove both linked details and retain the master. */
    @Test
    void commitsLinkedDetailDeletes() throws SQLException {
        try (var data = open("Customer")) {
            removeLinkedDetails(data);
            data.commit(false);
        }
        checkRemovedDetails(2);
    }
    /** Batch posting follows the same dependency order as a single commit. */
    @Test
    void batchCommitsLinkedDetailDeletes() throws SQLException {
        try (var data = open("Customer")) {
            removeLinkedDetails(data);
            var result = data.commitBatch(new BatchCommitArgs(args -> true, (args, id) -> false));
            assertEquals(new BatchCommitResult(BatchCommitStatus.Success, 1, 0, null), result);
        }
        checkRemovedDetails(2);
    }
    /** A customer and both newly linked details can be posted together. */
    @Test
    void insertsCustomerTree() throws Exception {
        try (var data = open("Customer")) {
            data.insert();
            data.currentRow().set("Name", "New customer");
            var contact = data.getTable("Contact").addRow();
            contact.set("FirstName", "John");
            contact.set("LastName", "Smith");
            var activity = data.getTable("Activity").addRow();
            activity.set("Subject", "Call back");
            activity.set("ContactId", contact.get("Id"));
            assertNotNull(activity.get("ContactId"));
            assertEquals(1, activity.get("ActivityTypeId"));
            assertEquals(0, activity.get("IsClosed"));
            assertEquals(0, contact.get("IsPrimaryContact"));
            data.commit(false);
            assertEquals("C-0003", store.stringResult("select Code from Customer where Name='New customer'"));
            assertEquals(1, store.integerResult("select count(*) from Activity a join Contact c on c.Id=a.ContactId"
                    + " where a.CustomerId=c.CustomerId and a.Subject='Call back'", 0));
        }
    }
}
