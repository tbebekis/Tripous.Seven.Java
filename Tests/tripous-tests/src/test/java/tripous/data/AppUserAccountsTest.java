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
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import tripous.AppUser;
import tripous.Sys;
import tripous.UserContext;
import tripous.UserLevel;

import java.nio.file.Path;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/** Exercises application accounts with real provider transactions and isolated account tables. */
class AppUserAccountsTest {
    private static final String password = " Test κωδικός! ";
    private static final String replacement = "Replacement password";
    private final String table = "TPA" + UUID.randomUUID().toString().substring(0, 8).toUpperCase(Locale.ROOT);
    private final DbConnectionInfo info = new DbConnectionInfo();
    private SqlStore store;
    private AppUserAccounts accounts;
    private UserContext owner;

    /** Schedules one real transaction after the login read and before the conditional update. */
    private static class ConcurrentLogin extends AppUserAccounts {
        private final ISqlWriter write;
        private boolean attempted;
        private boolean busy;

        //  ● Construction
        /** Keeps the second connection independent of the login transaction. */
        ConcurrentLogin(DbConnectionInfo info, ISqlWriter write) {
            super(info);
            this.write = write;
        }

        //  ● Interleaving
        /** Detects SQLite writer serialization without changing the configured isolation level. */
        @Override
        SqlCommand createCommand(SqlTransactionContext context, String sql, SqlParams params) throws SQLException {
            if (sql.contains("set LastLoginAt")) {
                assertFalse(attempted);
                attempted = true;
                try {
                    write.run();
                } catch (SQLException ex) {
                    if (ex.getErrorCode() != 5) {
                        throw ex;
                    }
                    busy = true;
                }
            }
            return super.createCommand(context, sql, params);
        }
    }

    /** A competing write that may fail at the database boundary. */
    @FunctionalInterface
    private interface ISqlWriter {
        /** Runs the writer on its own connection. */
        void run() throws SQLException;
    }

    //  ● Fixture
    /** Selects a temporary file or a configured writable server. */
    private void connect(DbServerType type, Path directory) {
        info.setName(table);
        info.setDbServerType(type);
        if (type == DbServerType.Sqlite) {
            info.setConnectionString("Database=" + directory.resolve("users.db") + ";busy_timeout=100");
            info.setCommandTimeoutSeconds(1);
        } else {
            String key = "TRIPOUS_TEST_" + type.name().toUpperCase(Locale.ROOT) + "_MODULE_CONNECTION_STRING";
            String source = System.getenv(key);
            assumeTrue(source != null && !source.isBlank(), key + " is not configured.");
            info.setConnectionString(source);
        }
        store = new SqlStore(info);
    }
    /** Reads one stored value without using a password as a SQL parameter. */
    private Object value(String user, String field) throws SQLException {
        return store.selectResult("select " + field + " from " + table + " where UserName = :Name",
                null, new SqlParams().add("Name", user));
    }
    /** Creates a standard account and gets its profile without updating LastLoginAt. */
    private UserContext createStaff(String name) throws SQLException {
        accounts.createUser(owner, name, "Staff", password);
        String id = (String) value(name, "Id");
        var user = accounts.findActiveProfile(id);
        assertEquals(UserLevel.User, user.userLevel());
        assertNull(user.lastLoginAt());
        assertNull(value(name, "LastLoginAt"));
        assertNotNull(value(name, "PasswordChangedAt"));
        return new UserContext(user);
    }

    //  ● Profiles
    /** Checks validation that must occur before contacting the server. */
    @Test
    void rejectsInvalidInputs() throws SQLException {
        var service = new AppUserAccounts(info);
        assertNull(service.authenticate(" ", password));
        assertNull(service.authenticate("user", ""));
        assertNull(service.findActiveProfile(null));
        assertThrows(IllegalArgumentException.class, () -> service.createFirstAdministrator("a".repeat(65), "A", password));
        assertThrows(IllegalArgumentException.class, () -> service.createUser(null, "a", "A".repeat(97), password));
        assertThrows(IllegalArgumentException.class, () -> service.createUser(null, "a", "A", " "));
        assertThrows(SecurityException.class, () -> service.changePassword(null, password, replacement));
        assertThrows(SecurityException.class, () -> service.resetPassword(null, "missing", replacement));
    }
    /** Checks bootstrap identity, significant password whitespace and session language overrides. */
    private void checkProfiles() throws SQLException {
        assertFalse(accounts.hasUsers());
        var god = accounts.createFirstAdministrator(" owner ", " Owner ", password);
        assertEquals("4878EC77-9C62-4958-990D-DE29FB1E5B63", god.id());
        assertTrue(god.isGod());
        assertEquals("Owner", god.fullName());
        assertEquals("owner", god.userName());
        assertTrue(god.properties().isEmpty());
        assertTrue(accounts.hasUsers());
        assertThrows(IllegalStateException.class, () -> accounts.createFirstAdministrator("second", "A", password));
        assertNull(accounts.authenticate("owner", password.strip()));
        assertNull(accounts.authenticate("missing", password));
        assertNotEquals(password, value("owner", "Password"));
        Object stamp = value("owner", "PasswordChangedAt");
        assertNotNull(stamp);
        assertEquals(stamp, value("owner", "LastLoginAt"));
        var first = accounts.authenticate(" owner ", password, "el-GR");
        var second = accounts.authenticate("owner", password, "de-DE");
        assertEquals("el-GR", first.cultureCode());
        assertEquals("de-DE", second.cultureCode());
        assertNotNull(first.lastLoginAt());
        assertEquals("en-US", value("owner", "CultureCode"));
        assertEquals(stamp, value("owner", "PasswordChangedAt"));
        checkProfileCommit(new UserContext(first));
        assertEquals("el-GR", accounts.findActiveProfile(god.id(), first.cultureCode()).cultureCode());
        assertEquals("de-DE", accounts.findActiveProfile(god.id(), second.cultureCode()).cultureCode());
        assertNull(accounts.findActiveProfile(god.id(), "").cultureCode());
        assertEquals("fr-FR", accounts.authenticate("owner", password, "  ").cultureCode());
        assertEquals("fr-FR", accounts.authenticate("owner", password).cultureCode());
        owner = new UserContext(first);
    }
    /** Saves a stale profile after login and reset while preserving both account timestamps. */
    private void checkProfileCommit(UserContext actor) throws SQLException {
        store.execSql("update " + table + " set LastLoginAt=null, PasswordChangedAt=null where UserName='owner'");
        assertNull(DataRegistry.lookups().find("UserLevel"));
        assertNull(DataRegistry.lookups().find("AppUserCulture"));
        Db.connections().add(info);
        try {
            var definition = SystemDefs.registerAppUsersModule(info.name());
            try (var module = definition.create(actor)) {
                String id = actor.currentUser().id();
                assertTrue(module.edit(id));
                assertNotNull(accounts.authenticate("owner", password, "el-GR"));
                accounts.resetPassword(actor, id, password);
                Object login = value("owner", "LastLoginAt");
                Object changed = value("owner", "PasswordChangedAt");
                assertNotNull(login);
                assertNotNull(changed);
                module.currentRow().set("CultureCode", "fr-FR");
                module.currentRow().set("Phone", "123");
                module.commit(true);
                assertEquals(login, value("owner", "LastLoginAt"));
                assertEquals(changed, value("owner", "PasswordChangedAt"));
            } finally {
                DataRegistry.modules().remove(definition);
                DataRegistry.lookups().remove(DataRegistry.lookups().get("UserLevel"));
                DataRegistry.lookups().remove(DataRegistry.lookups().get("AppUserCulture"));
            }
        } finally {
            Db.connections().remove(info.name());
            DbSchemas.remove(info.name());
        }
    }
    /** Verifies active flags, stale caller privileges, God protection and inactive reset targets. */
    private void checkPermissions() throws SQLException {
        var staff = createStaff("staff");
        String id = staff.currentUser().id();
        assertEquals("el-GR", staff.currentUser().cultureCode());
        assertThrows(SecurityException.class, () -> accounts.createUser(staff, "new", "New", password));
        assertThrows(SecurityException.class, () -> accounts.resetPassword(staff, id, replacement));
        assertThrows(IllegalStateException.class, () -> accounts.resetPassword(owner, "missing", replacement));
        for (int flag : new int[]{2, -1, 0, 1}) {
            store.execSql("update " + table + " set IsActive=" + flag + " where UserName='staff'");
            assertEquals(flag != 0, accounts.authenticate("staff", password) != null);
            assertEquals(flag != 0, accounts.findActiveProfile(id) != null);
        }
        store.execSql("update " + table + " set UserLevelId=6 where UserName='staff'");
        assertThrows(IllegalArgumentException.class, () -> accounts.findActiveProfile(id));
        assertThrows(IllegalArgumentException.class, () -> accounts.authenticate("staff", password));
        assertThrows(IllegalArgumentException.class, () -> accounts.resetPassword(owner, id, replacement));
        assertThrows(IllegalArgumentException.class, () -> accounts.changePassword(staff, password, replacement));
        store.execSql("update " + table + " set UserLevelId=4 where UserName='staff'");
        var admin = new UserContext(accounts.findActiveProfile(id));
        assertTrue(admin.currentUser().isAdmin());
        assertThrows(SecurityException.class, () -> accounts.resetPassword(admin, owner.currentUser().id(), replacement));
        accounts.createUser(admin, "extra", "Extra", password);
        store.execSql("update " + table + " set UserLevelId=2 where UserName='staff'");
        assertThrows(SecurityException.class, () -> accounts.createUser(admin, "another", "Another", password));
        assertThrows(SecurityException.class, () -> accounts.resetPassword(admin, id, replacement));
        store.execSql("update " + table + " set IsActive=0 where UserName='staff'");
        assertThrows(SecurityException.class, () -> accounts.changePassword(staff, password, replacement));
        accounts.resetPassword(owner, id, replacement);
        assertNull(accounts.authenticate("staff", replacement));
    }

    //  ● Login transaction
    /** Exercises a session insert and a failing second insert inside the account transaction. */
    private void checkLoginTransaction() throws SQLException {
        String id = createStaff("loginUser").currentUser().id();
        String sessions = table + "S";
        store.execSql("create table " + sessions + " (AccountId varchar(64) primary key)");
        try {
            var profiles = new ArrayList<AppUser>();
            String insert = "insert into " + sessions + " (AccountId) values (:Id)";
            IAuthenticationAction save = (context, profile) -> {
                assertTrue(context.isActive());
                assertEquals(id, profile.id());
                assertEquals("de-DE", profile.cultureCode());
                assertNotNull(profile.lastLoginAt());
                var params = new SqlParams().add("Id", profile.id());
                assertNotNull(store.selectResult(context, "select LastLoginAt from " + table + " where Id=:Id",
                        null, params));
                assertEquals(1, store.execSql(context, insert, params));
                profiles.add(profile);
            };
            assertNull(accounts.authenticate("loginUser", "wrong", "de-DE", save));
            assertNull(accounts.authenticate("missing", password, "de-DE", save));
            assertTrue(profiles.isEmpty());
            assertThrows(SQLException.class, () -> accounts.authenticate("loginUser", password, "de-DE",
                    (context, profile) -> {
                        save.execute(context, profile);
                        store.execSql(context, insert, new SqlParams().add("Id", profile.id()));
                    }));
            assertEquals(1, profiles.size());
            assertNull(value("loginUser", "LastLoginAt"));
            assertNull(store.selectResult("select AccountId from " + sessions));
            profiles.clear();
            var user = accounts.authenticate("loginUser", password, "de-DE", save);
            assertEquals(1, profiles.size());
            assertSame(user, profiles.getFirst());
            assertEquals(id, store.selectResult("select AccountId from " + sessions));
            assertNotNull(value("loginUser", "LastLoginAt"));
            assertEquals("el-GR", value("loginUser", "CultureCode"));
        } finally {
            store.execSql("drop table " + sessions + (info.dbServerType() == DbServerType.Oracle ? " purge" : ""));
        }
    }

    //  ● Password updates
    /** Tests rollback of the callback's own work and the credentials in the same transaction. */
    private void checkPasswords() throws SQLException {
        var staff = createStaff("changeUser");
        String id = staff.currentUser().id();
        var originalSalt = value("changeUser", "Salt");
        store.execSql("update " + table + " set PasswordChangedAt=null where UserName='changeUser'");
        assertNotNull(accounts.authenticate("changeUser", password));
        assertThrows(SecurityException.class, () -> accounts.changePassword(staff, "wrong", replacement));
        assertNull(value("changeUser", "PasswordChangedAt"));
        IPasswordChangeAction rollback = (transaction, target) -> {
            assertEquals(id, target);
            assertTrue(transaction.isActive());
            assertEquals(1, store.execSql(transaction, "update " + table + " set Phone='test' where Id=:Id",
                    new SqlParams().add("Id", target)));
            throw new IllegalStateException("Reject password change");
        };
        assertThrows(IllegalStateException.class, () -> accounts.changePassword(staff, password, replacement, rollback));
        assertNull(value("changeUser", "PasswordChangedAt"));
        assertNull(value("changeUser", "Phone"));
        assertEquals(originalSalt, value("changeUser", "Salt"));
        accounts.changePassword(staff, password, replacement, (transaction, target) ->
                store.execSql(transaction, "update " + table + " set Phone='done' where Id=:Id",
                        new SqlParams().add("Id", target)));
        assertEquals("done", value("changeUser", "Phone"));
        assertNotNull(value("changeUser", "PasswordChangedAt"));
        assertNotEquals(originalSalt, value("changeUser", "Salt"));
        assertNull(accounts.authenticate("changeUser", password));
        store.execSql("update " + table + " set PasswordChangedAt=:Stamp where UserName='changeUser'",
                new SqlParams().add("Stamp", LocalDateTime.of(2000, 1, 1, 0, 0)));
        Object previous = value("changeUser", "PasswordChangedAt");
        assertThrows(IllegalStateException.class, () -> accounts.resetPassword(owner, id, password, rollback));
        assertEquals(previous, value("changeUser", "PasswordChangedAt"));
        assertEquals("done", value("changeUser", "Phone"));
        assertNotNull(accounts.authenticate("changeUser", replacement));
        accounts.resetPassword(owner, id, password);
        assertNotEquals(previous, value("changeUser", "PasswordChangedAt"));
        assertNotNull(accounts.authenticate("changeUser", password));
    }
    /** Enables full SQL diagnostics and checks that even a failed insert emits no credential bindings. */
    private void checkDiagnostics() throws SQLException {
        var previousLog = Sys.logInfoProc();
        var previousErrors = Sys.logExceptionProc();
        boolean statements = Db.settings().logSqlStatements();
        boolean parameters = Db.settings().logSqlParameterValues();
        var log = new ArrayList<String>();
        var errors = new ArrayList<Throwable>();
        try {
            Db.settings().setLogSqlStatements(true);
            Db.settings().setLogSqlParameterValues(true);
            Sys.setLogInfoProc(log::add);
            Sys.setLogExceptionProc(errors::add);
            assertNotNull(accounts.authenticate("owner", password));
            var error = assertThrows(SQLException.class, () -> accounts.createUser(owner, "staff", "Duplicate", password));
            assertFalse(error instanceof TripousSqlException);
            assertTrue(log.isEmpty());
            assertTrue(errors.isEmpty());
        } finally {
            Sys.setLogInfoProc(previousLog);
            Sys.setLogExceptionProc(previousErrors);
            Db.settings().setLogSqlStatements(statements);
            Db.settings().setLogSqlParameterValues(parameters);
        }
    }
    /** Commits each competing operation between password verification and the LastLoginAt write. */
    private void checkConcurrentLogin() throws SQLException {
        for (String operation : List.of("level", "change", "reset", "disable")) {
            var staff = createStaff(operation);
            String id = staff.currentUser().id();
            ISqlWriter write = switch (operation) {
                case "level" -> () -> assertEquals(1, store.execSql(
                        "update " + table + " set UserLevelId=:LevelId where Id=:Id",
                        new SqlParams().add("LevelId", UserLevel.Guest.value()).add("Id", id)));
                case "change" -> () -> accounts.changePassword(staff, password, replacement);
                case "reset" -> () -> accounts.resetPassword(owner, id, replacement);
                default -> () -> store.execSql("update " + table + " set IsActive=0 where Id=:Id",
                        new SqlParams().add("Id", id));
            };
            var login = new ConcurrentLogin(info, write);
            var calls = new ArrayList<String>();
            var result = login.authenticate(operation, password, null, (context, profile) -> {
                assertTrue(context.isActive());
                calls.add(profile.id());
            });
            assertTrue(login.attempted);
            assertEquals(login.busy ? List.of(id) : List.of(), calls, operation);
            if (login.busy) {
                assertEquals(DbServerType.Sqlite, info.dbServerType());
                assertNotNull(result);
                write.run();
            } else {
                assertNull(result);
                assertNull(value(operation, "LastLoginAt"));
            }
            if (operation.equals("level")) {
                var retry = accounts.authenticate(operation, password);
                assertNotNull(retry);
                assertEquals(UserLevel.Guest, retry.userLevel());
                continue;
            }
            assertNull(accounts.authenticate(operation, password));
            assertEquals(!operation.equals("disable"), accounts.authenticate(operation, replacement) != null);
        }
    }

    //  ● Providers
    /** Creates and drops only this test's private application user table. */
    @ParameterizedTest
    @EnumSource(DbServerType.class)
    void managesAccounts(DbServerType type, @TempDir Path directory) throws SQLException {
        connect(type, directory);
        String previous = DbConfig.sysAppUserTableName();
        DbConfig.setSysAppUserTableName(table);
        try {
            accounts = new AppUserAccounts(info);
            store.createTable(SystemSchemaVersion1.createAppUserTable().getDefText());
            try {
                checkProfiles();
                checkPermissions();
                checkLoginTransaction();
                checkPasswords();
                checkDiagnostics();
                checkConcurrentLogin();
            } finally {
                store.execSql("drop table " + table + (type == DbServerType.Oracle ? " purge" : ""));
            }
        } finally {
            DbConfig.setSysAppUserTableName(previous);
        }
    }
}
