/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.tests.fx;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import passwordmanager.data.Registry;
import passwordmanager.services.CredentialTransferService;
import passwordmanager.services.VaultService;
import tripous.Json;
import tripous.SysConfig;
import tripous.data.Config;
import tripous.data.DataColumn;
import tripous.data.DataRegistry;
import tripous.data.DataTable;
import tripous.data.Db;
import tripous.data.DbConfig;
import tripous.data.DbConnectionInfo;
import tripous.data.DbIni;
import tripous.data.SqlStore;
import tripous.data.SqlStores;
import tripous.data.SystemSchema;
import tripous.data.TripousBusinessException;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises isolated SQLite vaults with disposable demo data. */
class PasswordManagerDemoTest {
    //  ● Process isolation
    /** Uses a private registry and application folder for each run. */
    @Test
    void vault(@TempDir Path folder) throws Exception {
        var process = new ProcessBuilder(Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                "--enable-native-access=ALL-UNNAMED", "-cp", System.getProperty("java.class.path"),
                Session.class.getName(), folder.toString()).inheritIO().start();
        try {
            assertTrue(process.waitFor(40, TimeUnit.SECONDS));
            assertEquals(0, process.exitValue());
        } finally {
            process.destroyForcibly();
        }
    }

    /** Runs the demo services independently of the desktop shell. */
    public static final class Session {
        private static final String master = "DemoOnly123";
        private static final String password = "v1:literal-test";
        private static final String notes = "v1:δοκιμή";

        //  ● Vault checks
        /** Exercises creation, policy, key lifetime and the persisted work factor. */
        private static void create() throws Exception {
            assertFalse(VaultService.hasMasterPassword());
            assertFalse(VaultService.validateMasterPassword("test").isEmpty());
            assertThrows(TripousBusinessException.class, () -> VaultService.createMasterPassword("test"));
            VaultService.createMasterPassword(master);
            assertTrue(VaultService.hasMasterPassword());
            assertThrows(RuntimeException.class, () -> VaultService.createMasterPassword(master));
            assertEquals(20, VaultService.generatePassword().length());
            assertNotEquals(VaultService.encrypt(password), VaultService.encrypt(password));
            assertThrows(TripousBusinessException.class, () -> VaultService.decrypt("unprotected"));
            Config.setApplicationValue("PasswordManager.KdfIterations", "120000");
            VaultService.lock();
            assertFalse(VaultService.isUnlocked());
            assertThrows(TripousBusinessException.class, () -> VaultService.encrypt(password));
            assertFalse(VaultService.unlock("WrongTest1"));
            assertTrue(VaultService.unlock(master));
        }
        /** Covers rejected writes, retry, both reload modes and protected list projections. */
        private static void edit(SqlStore store) throws Exception {
            try (var module = DataRegistry.createModule("Credential")) {
                module.insert();
                var row = module.currentRow();
                assertEquals(1, row.get("CategoryId"));
                row.set("Title", "Example");
                row.set("Password", password);
                row.set("Notes", notes);
                store.execSql("create trigger RejectWrite before insert on Credential begin select raise(abort,'test'); end");
                assertThrows(Exception.class, () -> module.commit(false));
                assertEquals(password, row.get("Password"));
                assertEquals(notes, row.get("Notes"));
                store.execSql("drop trigger RejectWrite");
                Object id = module.commit(false);
                assertEquals(password, module.currentRow().get("Password"));
                assertFalse(module.hasChanges());
                var stored = store.selectResults("select Password, Notes from Credential");
                assertNotEquals(password, stored.get(0));
                assertNotEquals(notes, stored.get(1));
                assertEquals(password, VaultService.decrypt((String) stored.get(0)));
                assertTrue(module.edit(id));
                assertEquals(notes, module.currentRow().get("Notes"));
                module.currentRow().set("Password", "v1:changed");
                store.execSql("create trigger RejectChange before update on Credential begin select raise(abort,'test'); end");
                assertThrows(Exception.class, () -> module.commit(true));
                assertEquals("v1:changed", module.currentRow().get("Password"));
                assertTrue(module.hasChanges());
                store.execSql("drop trigger RejectChange");
                module.cancel();
                assertEquals(password, module.currentRow().get("Password"));
                module.currentRow().set("Url", "https://example.org");
                module.commit(true);
                assertEquals(password, module.currentRow().get("Password"));
                assertFalse(module.hasChanges());
                var select = module.moduleDef().selectList().getFirst();
                assertEquals(1, module.listSelect(select));
                assertFalse(module.listTable().containsColumn("Password"));
                assertFalse(module.listTable().containsColumn("Notes"));
            }
        }
        /** Verifies that bulk inserts also pass through field encryption. */
        private static void batch(SqlStore store) throws Exception {
            try (var module = DataRegistry.createModule("Credential"); var source = new DataTable()) {
                source.addColumn(new DataColumn<>("Title", String.class));
                source.addColumn(new DataColumn<>("Password", String.class));
                source.loadRow("Batch one", password);
                source.loadRow("Batch two", notes);
                var result = module.batchInsert(source);
                assertNull(result.exception());
                assertEquals(2, result.committedCount());
                var rows = store.select("select Password from Credential where Title like 'Batch%' order by Title").rows();
                assertEquals(password, VaultService.decrypt((String) rows.getFirst().get(0)));
                assertEquals(notes, VaultService.decrypt((String) rows.getLast().get(0)));
            }
        }
        /** Ensures replacement fails atomically for invalid input and SQL failures. */
        private static void transfer(SqlStore store) throws Exception {
            var path = CredentialTransferService.export(store);
            String original = Files.readString(path);
            assertFalse(original.contains(password));
            assertFalse(original.contains(notes));
            assertFalse(original.contains("Example"));
            assertFalse(original.contains("Personal"));
            String payload = Json.deserialize(original, String.class);
            assertThrows(TripousBusinessException.class, () -> VaultService.decrypt(payload));
            String modified = original.substring(0, 30) + (original.charAt(30) == 'A' ? 'B' : 'A') + original.substring(31);
            store.execSql("update Credential set Title='Keep'");
            for (String invalid : new String[]{"null", "{}", modified,
                    Json.serialize(VaultService.encrypt("{\"Categories\":[],\"Credentials\":[]}"))}) {
                Files.writeString(path, invalid);
                assertThrows(RuntimeException.class, () -> CredentialTransferService.importCredentials(store));
                assertEquals("Keep", store.selectResult("select Title from Credential"));
            }
            Files.writeString(path, original);
            store.execSql("create trigger RejectImport before insert on Credential begin select raise(abort,'test'); end");
            assertThrows(Exception.class, () -> CredentialTransferService.importCredentials(store));
            assertEquals("Keep", store.selectResult("select Title from Credential"));
            store.execSql("drop trigger RejectImport");
            assertEquals(1, CredentialTransferService.importCredentials(store));
            assertEquals("Example", store.selectResult("select Title from Credential"));
            assertEquals(password, VaultService.decrypt((String) store.selectResult("select Password from Credential")));
        }
        /** Missing and malformed entries must never permit a new master password. */
        private static void damage(SqlStore store) throws Exception {
            VaultService.lock();
            var ini = new DbIni(Db.getDefaultConnectionInfo());
            String salt = ini.readString("PasswordManager.MasterSalt", "");
            store.execSql("delete from " + DbConfig.sysDbIniTableName() + " where "
                    + DbConfig.sysDbIniEntryField() + " = 'PasswordManager.MasterSalt'");
            assertThrows(TripousBusinessException.class, VaultService::hasMasterPassword);
            ini.writeString("PasswordManager.MasterSalt", salt);
            for (String entry : new String[]{"MasterHash", "MasterSalt", "KdfIterations"}) {
                String name = "PasswordManager." + entry;
                String saved = ini.readString(name, "");
                ini.writeString(name, "invalid");
                assertThrows(TripousBusinessException.class, VaultService::hasMasterPassword);
                assertThrows(RuntimeException.class, () -> VaultService.createMasterPassword(master));
                assertEquals("invalid", ini.readString(name, ""));
                ini.writeString(name, saved);
            }
            store.execSql("delete from " + DbConfig.sysDbIniTableName() + " where "
                    + DbConfig.sysDbIniEntryField() + " like 'PasswordManager.%'");
            assertThrows(TripousBusinessException.class, VaultService::hasMasterPassword);
            assertThrows(RuntimeException.class, () -> VaultService.createMasterPassword(master));
        }
        /** Initializes a fresh file for each vault. */
        private static SqlStore open(Path database) throws Exception {
            var info = new DbConnectionInfo();
            info.setName(DbConfig.defaultConnectionName());
            info.setConnectionString("Database=" + database);
            Db.connections().remove(info.name());
            Db.connections().add(info);
            SystemSchema.register(info.name()).execute();
            Registry.registerSchemas().execute();
            return SqlStores.createDefaultSqlStore();
        }

        //  ● Entry point
        /** Uses the same master password in independent vaults to test export ownership. */
        public static void main(String[] args) throws Exception {
            var folder = Path.of(args[0]);
            SysConfig.setAppFolderPath(folder);
            var first = open(folder.resolve("first.db"));
            Registry.registerDescriptors();
            create();
            String empty = Files.readString(CredentialTransferService.export(first));
            edit(first);
            transfer(first);
            String populated = Files.readString(CredentialTransferService.getExportFilePath());
            batch(first);
            damage(first);
            var second = open(folder.resolve("second.db"));
            create();
            edit(second);
            for (String foreign : new String[]{empty, populated}) {
                Files.writeString(CredentialTransferService.getExportFilePath(), foreign);
                assertThrows(TripousBusinessException.class, () -> CredentialTransferService.importCredentials(second));
                assertEquals("Example", second.selectResult("select Title from Credential"));
            }
            VaultService.lock();
            assertThrows(TripousBusinessException.class, () -> CredentialTransferService.export(second));
            assertThrows(TripousBusinessException.class, () -> CredentialTransferService.importCredentials(second));
            try (var module = DataRegistry.createModule("Credential")) {
                Object id = second.selectResult("select Id from Credential");
                assertThrows(TripousBusinessException.class, () -> module.delete(id));
                assertEquals(id, second.selectResult("select Id from Credential"));
            }
        }
    }
}
