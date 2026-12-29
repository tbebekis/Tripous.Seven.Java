/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package minierp.webapi;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import minierp.lib.SampleData;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.mock.web.MockHttpServletRequest;
import tripous.StartupInfo;
import tripous.StartupStep;
import tripous.SysConfig;
import tripous.UserContext;
import tripous.data.DataRegistry;
import tripous.data.Db;
import tripous.data.DbConfig;
import tripous.data.DbSchemas;
import tripous.data.DbServerType;
import tripous.data.Schemas;
import tripous.data.SqlStore;
import tripous.logging.LogEntry;
import tripous.logging.LogListener;
import tripous.logging.Logger;
import tripous.samples.web.WebApiSetup;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises interactive and unattended installation without opening real deployment settings. */
class AppDbTest {
    @TempDir Path folder;

    private final String previous = DbConfig.defaultConnectionName();
    private final String name = "ERP" + UUID.randomUUID().toString().replace("-", "");
    private final Path previousFolder = SysConfig.appFolderPath();
    private final List<Runnable> restores = new ArrayList<>();

    //  ● Fixture
    /** Isolates process-wide descriptors between host instances. */
    private <T> void isolate(List<T> list) {
        var old = new ArrayList<>(list);
        list.clear();
        restores.add(() -> {
            list.clear();
            list.addAll(old);
        });
    }
    /** Uses a private application directory and connection registration. */
    @BeforeEach
    void prepare() {
        SysConfig.setAppFolderPath(folder);
        DbConfig.setDefaultConnectionName(name);
        isolate(DataRegistry.modules());
        isolate(DataRegistry.selectViews());
        isolate(DataRegistry.locators());
        isolate(DataRegistry.lookups());
        isolate(DataRegistry.configProperties());
        isolate(DataRegistry.codeProviders());
    }
    /** Drops the process-wide registrations while keeping the files from the previous host. */
    private void stopHost() {
        Db.connections().remove(name);
        DbSchemas.remove(name);
        Schemas.list().removeIf(schema -> name.equals(schema.connectionName()));
        DataRegistry.modules().clear();
        DataRegistry.selectViews().clear();
        DataRegistry.locators().clear();
        DataRegistry.lookups().clear();
        DataRegistry.configProperties().clear();
        DataRegistry.codeProviders().clear();
    }
    /** Releases schema state and restores the original registrations. */
    @AfterEach
    void restore() {
        stopHost();
        DbConfig.setDefaultConnectionName(previous);
        SysConfig.setAppFolderPath(previousFolder);
        restores.forEach(Runnable::run);
    }

    //  ● Setup permissions
    /** Builds a request with an explicit transport and peer address. */
    private static MockHttpServletRequest request(String peer, boolean secure) {
        var request = new MockHttpServletRequest();
        request.setRemoteAddr(peer);
        request.setLocalAddr("127.0.0.1");
        request.setServerName("localhost");
        request.setSecure(secure);
        return request;
    }
    /** Both profiles require local sockets, a local host and no forwarding headers. */
    @ParameterizedTest
    @ValueSource(strings = {"development", "production"})
    void localSetupOnly(String profile) {
        var env = new MockEnvironment();
        env.setActiveProfiles(profile);
        var db = new AppDb(env);
        var local = request("::1", true);
        local.setLocalAddr("::1");
        for (String host : List.of("LOCALHOST", "127.0.0.1", "[::1]", "::1")) {
            local.setServerName(host);
            assertTrue(db.canRunSetup(local), host);
        }
        local.setServerName("external.example");
        assertFalse(db.canRunSetup(local));
        local.setServerName("localhost");
        local.setLocalAddr("192.0.2.1");
        assertFalse(db.canRunSetup(local));
        assertTrue(db.canRunSetup(request("::ffff:127.0.0.1", true)));
        assertFalse(db.canRunSetup(request("127.0.0.1", false)));
        assertFalse(db.canRunSetup(request("localhost", true)));
        assertFalse(db.canRunSetup(request("192.0.2.1", true)));
        for (String header : List.of("Forwarded", "X-Forwarded-For", "X-Forwarded-Proto", "X-Forwarded-Host")) {
            var forwarded = request("127.0.0.1", true);
            forwarded.addHeader(header, "127.0.0.1");
            var state = db.getSetupInfo(new StartupInfo(StartupStep.RequiresConnectionSetup), forwarded);
            assertFalse(state.canSetUpDatabase());
            assertNull(state.defaultDatabasePath());
            assertFalse(db.getSetupInfo(new StartupInfo(StartupStep.RequiresFirstRun), forwarded).canCreateFirstAccount());
        }
    }

    //  ● Database preparation
    /** Confirms each setup step, including persistence of the chosen connection. */
    @ParameterizedTest
    @ValueSource(strings = {"development", "production"})
    void firstRun(String profile) throws Exception {
        var env = new MockEnvironment().withProperty("minierp.load-sample-data", "true");
        env.setActiveProfiles(profile);
        var db = new AppDb(env);
        var setup = new WebApiSetup(db::getAccounts);
        var local = request("127.0.0.1", true);
        db.initialize();
        assertTrue(setup.isBlocked("/api/operations"));
        assertTrue(setup.isBlocked("/api/startupExtra"));
        assertFalse(setup.isBlocked("/api/startup"));
        assertFalse(setup.isBlocked("/api/startup/database"));
        assertFalse(setup.isBlocked("/health/ready"));
        assertTrue(setup.show("MiniErp", "Mini ERP", "/").contains("Database setup required"));
        var state = db.getSetupInfo(AppHost.getStartupInfo(db.getAccounts(), null), local);
        assertTrue(state.canSetUpDatabase());
        assertEquals(folder.resolve("mini-erp-sample.db3").toString(), state.defaultDatabasePath());
        assertFalse(Files.exists(Path.of(state.defaultDatabasePath())));
        Path chosen = folder.resolve("chosen.db3");
        db.createDatabase(DbServerType.Sqlite, "Data Source=" + chosen);
        assertTrue(Files.exists(chosen));
        var store = new SqlStore(db.getReadyConnection());
        assertEquals(0, store.integerResult("select count(*) from DataProtectionKey", -1));
        assertTrue(Files.exists(folder.resolve("mini-erp-sample.db3.connections.json")));
        assertTrue(DataRegistry.modules().containsName("SalesOrder"));
        state = db.getSetupInfo(AppHost.getStartupInfo(db.getAccounts(), null), local);
        assertTrue(state.canCreateFirstAccount());
        assertTrue(setup.isBlocked("/api/operations"));
        assertTrue(setup.show("MiniErp", "Mini ERP", "/").contains("Administrator setup required"));
        assertFalse(state.canSetUpDatabase());
        assertNull(state.defaultDatabasePath());
        var user = db.createFirstAccount("tester", "Test Account", UUID.randomUUID().toString());
        assertTrue(user.isGod());
        assertFalse(setup.isBlocked("/api/operations"));
        assertTrue(setup.show("MiniErp", "Mini ERP", "/").contains("<h2>Ready</h2>"));
        assertNull(db.createFirstAccount("second", "Another Account", UUID.randomUUID().toString()));
        state = AppHost.getStartupInfo(db.getAccounts(), null);
        assertEquals(StartupStep.RequiresLogin, state.step());
        assertTrue(state.supportedCultures().length > 0);
        assertEquals(user.id(), store.stringResult("select CreatedBy from Trade"));
        assertFalse(SampleData.isPending(db.getReadyConnection()));
        assertEquals(StartupStep.Ready, AppHost.getStartupInfo(db.getAccounts(), new UserContext(user)).step());
    }
    /** Valid unattended credentials allow automatic database creation in either profile. */
    @ParameterizedTest
    @ValueSource(strings = {"development", "production"})
    void bootstrap(String profile) throws Exception {
        String password = UUID.randomUUID().toString();
        var env = new MockEnvironment()
                .withProperty("minierp.connection-string", "Data Source=" + folder.resolve("auto.db3"))
                .withProperty("minierp.bootstrap.user-name", "tester")
                .withProperty("minierp.bootstrap.full-name", "Test Account")
                .withProperty("minierp.bootstrap.password", password);
        env.setActiveProfiles(profile);
        var db = new AppDb(env);
        db.initialize();
        var store = new SqlStore(db.getReadyConnection());
        assertEquals(0, store.integerResult("select count(*) from DataProtectionKey", -1));
        assertTrue(db.getAccounts().authenticate("tester", password).isGod());
        assertTrue(SampleData.isPending(db.getReadyConnection()));
        assertEquals(0, store.integerResult("select count(*) from Trade", -1));
        assertFalse(Files.exists(folder.resolve("mini-erp-sample.db3.connections.json")));
    }
    /** Incomplete credentials leave a configured missing database awaiting confirmation. */
    @Test
    void incompleteBootstrap() throws Exception {
        var path = folder.resolve("missing.db3");
        var env = new MockEnvironment().withProperty("minierp.connection-string", "Data Source=" + path)
                .withProperty("minierp.bootstrap.password", UUID.randomUUID().toString());
        env.setActiveProfiles("production");
        var db = new AppDb(env);
        db.initialize();
        assertNotNull(db.getConfiguredConnection());
        assertNull(db.getReadyConnection());
        assertFalse(Files.exists(path));
        var state = db.getSetupInfo(AppHost.getStartupInfo(null, null), request("::1", true));
        assertTrue(state.canSetUpDatabase());
        assertNull(state.defaultDatabasePath());
        env.setProperty("minierp.bootstrap.user-name", "x".repeat(65));
        env.setProperty("minierp.bootstrap.full-name", "Test Account");
        db.initialize();
        assertFalse(Files.exists(path));
        db.createDatabase(null, null);
        assertFalse(db.getAccounts().hasUsers());
    }

    //  ● Session maintenance
    /** Confirms that stored keys restore the ERP session and that user revocation honors the caller's transaction. */
    @Test
    void restartAndRevoke() throws Exception {
        var env = new MockEnvironment();
        var db = new AppDb(env);
        db.initialize();
        var protection = AppHost.dataProtection(db, env);
        assertThrows(IllegalStateException.class, () -> AppHost.apiSessions(db, protection));
        assertThrows(IllegalStateException.class, () -> protection.createProtector("MiniErp.Access.v1").protect("test"));
        db.createDatabase(DbServerType.Sqlite, "Data Source=" + folder.resolve("sessions.db3"));
        var store = new SqlStore(db.getReadyConnection());
        assertEquals(0, store.integerResult("select count(*) from DataProtectionKey", -1));
        var owner = db.createFirstAccount("owner", "First Owner", UUID.randomUUID().toString());
        var sessions = AppHost.apiSessions(db, protection);
        var first = sessions.createSession(owner);
        var other = sessions.createSession(owner);
        assertEquals(1, store.integerResult("select count(*) from DataProtectionKey", -1));
        stopHost();
        var next = new AppDb(env);
        next.initialize();
        var restarted = AppHost.apiSessions(next, AppHost.dataProtection(next, env));
        var rotated = restarted.refresh(first.refreshToken());
        assertNotNull(rotated);
        var current = restarted.authenticate(rotated.accessToken()).userContext();
        assertEquals(owner.id(), current.currentUser().id());
        var manager = new WebApiUserSessions(next.getReadyConnection());
        var sql = new SqlStore(next.getReadyConnection());
        try (var transaction = sql.beginTransactionContext()) {
            manager.revokeForUser(transaction, owner.id());
            transaction.rollback();
        }
        assertNotNull(restarted.authenticate(other.accessToken()));
        try (var transaction = sql.beginTransactionContext()) {
            manager.revokeForUser(transaction, owner.id(), current.sessionId());
            transaction.commit();
        }
        assertNull(restarted.authenticate(other.accessToken()));
        assertNull(restarted.refresh(other.refreshToken()));
        assertNotNull(restarted.authenticate(rotated.accessToken()));
        try (var transaction = sql.beginTransactionContext()) {
            manager.revokeForUser(transaction, owner.id());
            transaction.commit();
        }
        assertNull(restarted.authenticate(rotated.accessToken()));
    }
    /** A transient failure logs a warning and leaves the same provider usable after recovery. */
    @Test
    void retryFailedPreload() throws Exception {
        var env = new MockEnvironment();
        var db = new AppDb(env);
        db.initialize();
        db.createDatabase(DbServerType.Sqlite, "Data Source=" + folder.resolve("retry.db3"));
        var store = new SqlStore(db.getReadyConnection());
        store.execSql("""
                create trigger blockPreload before insert on DataProtectionKey
                begin select raise(abort, 'temporary failure'); end
                """);
        var warnings = new ArrayList<String>();
        var listener = new LogListener(false) {
            /** Captures only key preload warnings. */
            @Override
            public void processLog(LogEntry entry) {
                if ("KeyRingPreload".equals(entry.eventId()))
                    warnings.add(entry.text());
            }
        };
        listener.register();
        try {
            var provider = AppHost.dataProtection(db, env);
            Logger.flush();
            assertEquals(List.of("Could not preload data protection keys. The first use will retry."), warnings);
            assertEquals(0, store.integerResult("select count(*) from DataProtectionKey", -1));
            store.execSql("drop trigger blockPreload");
            var protector = provider.createProtector("MiniErp.Access.v1");
            assertEquals("recovered", protector.unprotect(protector.protect("recovered")));
            assertEquals(1, store.integerResult("select count(*) from DataProtectionKey", -1));
        } finally {
            listener.unregister();
        }
    }
    /** A failed second batch preserves the first commit and leaves active sessions untouched. */
    @Test
    void sessionCleanup() throws Exception {
        var db = new AppDb(new MockEnvironment());
        db.initialize();
        var worker = new SessionCleanupWorker(db);
        worker.cleanUp();
        assertNull(db.getReadyConnection());
        db.createDatabase(DbServerType.Sqlite, "Data Source=" + folder.resolve("cleanup.db3"));
        db.createFirstAccount("tester", "Test Account", UUID.randomUUID().toString());
        var store = new SqlStore(db.getReadyConnection());
        store.execSql("""
                with recursive sequence(n) as (select 1 union all select n + 1 from sequence where n < 206)
                insert into AppUserSession (Id, AppUserId, CreatedAt, ExpiresAt, RevokedAt, RefreshTokenVersion)
                select printf('session-%%03d', n), U.Id, '2020-01-01 00:00:00',
                       case when n <= 120 then '2021-01-01 00:00:00' else '2099-01-01 00:00:00' end,
                       case when n between 121 and 205 then '2022-01-01 00:00:00' end, 1
                from sequence cross join %s U
                """.formatted(DbConfig.sysAppUserTableName()));
        store.execSql("""
                create trigger failSecondBatch before delete on AppUserSession
                when old.Id = 'session-101' begin select raise(abort, 'stop cleanup'); end
                """);
        worker.cleanUp();
        String count = "select count(*) from AppUserSession";
        assertEquals(106, store.integerResult(count, -1));
        store.execSql("drop trigger failSecondBatch");
        worker.cleanUp();
        assertEquals(1, store.integerResult(count, -1));
        assertEquals("session-206", store.stringResult("select Id from AppUserSession", null));
        store.execSql("update AppUserSession set RevokedAt = CreatedAt");
        worker.stop();
        worker.cleanUp();
        assertEquals(1, store.integerResult(count, -1));
    }

    //  ● Restart and recovery
    /** Explicit configuration takes priority without replacing the saved choice or the suggested database. */
    @Test
    void connectionPriority() throws Exception {
        var env = new MockEnvironment();
        var db = new AppDb(env);
        db.initialize();
        String selected = "Data Source=" + folder.resolve("selected.db3");
        db.createDatabase(DbServerType.Sqlite, selected);
        stopHost();
        var suggested = Files.createFile(folder.resolve("mini-erp-sample.db3"));
        var explicit = folder.resolve("explicit.db3");
        db = new AppDb(new MockEnvironment().withProperty("minierp.connection-string", "Data Source=" + explicit));
        db.initialize();
        assertNull(db.getReadyConnection());
        assertEquals("Data Source=" + explicit, db.getConfiguredConnection().connectionString());
        db = new AppDb(env);
        db.initialize();
        assertEquals(selected, db.getReadyConnection().connectionString());
        stopHost();
        Files.delete(folder.resolve("mini-erp-sample.db3.connections.json"));
        db = new AppDb(env);
        db.initialize();
        var info = db.getReadyConnection();
        assertTrue(Files.isSameFile(suggested, Path.of(info.getSqlProvider().getDatabaseName(info))));
    }
    /** A damaged database must fail preparation instead of falling back to an empty one. */
    @Test
    void preparationFailure() throws Exception {
        var path = Files.writeString(folder.resolve("broken.db3"), "Not a SQLite database");
        var env = new MockEnvironment().withProperty("minierp.connection-string", "Data Source=" + path);
        var db = new AppDb(env);
        assertThrows(SQLException.class, db::initialize);
        assertNull(db.getReadyConnection());
        assertNull(db.getAccounts());
        assertNull(Db.connections().find(name));
        assertFalse(Files.exists(folder.resolve("mini-erp-sample.db3")));
        assertFalse(Files.exists(folder.resolve("mini-erp-sample.db3.connections.json")));
    }
    /** A late sample failure rolls back the administrator and both versions before a clean retry. */
    @Test
    void retryBootstrap() throws Exception {
        var db = new AppDb(new MockEnvironment());
        db.initialize();
        db.createDatabase(DbServerType.Sqlite, "Data Source=" + folder.resolve("bootstrap.db3"));
        var info = db.getReadyConnection();
        var store = new SqlStore(info);
        store.execSql("""
                create trigger FailTax before insert on TradeTax
                when (select count(*) from TradeTax) = 1
                begin select raise(abort, 'Second tax rejected'); end
                """);
        stopHost();
        String password = UUID.randomUUID().toString();
        var env = new MockEnvironment().withProperty("minierp.load-sample-data", "true")
                .withProperty("minierp.bootstrap.user-name", "owner")
                .withProperty("minierp.bootstrap.full-name", "First Owner")
                .withProperty("minierp.bootstrap.password", password);
        var retry = new AppDb(env);
        var failure = assertThrows(SQLException.class, retry::initialize);
        assertTrue(failure.getMessage().contains("Second tax rejected"));
        assertNull(retry.getReadyConnection());
        assertNull(retry.getAccounts());
        assertNull(Db.connections().find(name));
        assertNull(DataRegistry.modules().find("SalesOrder"));
        for (String table : List.of(DbConfig.sysAppUserTableName(), "Product", "Trade", "TradeTax")) {
            assertEquals(0, store.integerResult("select count(*) from " + table, -1), table);
        }
        assertArrayEquals(new int[]{1, 2}, SampleData.getPendingVersions(info));
        store.execSql("drop trigger FailTax");
        retry.initialize();
        assertNotNull(DataRegistry.modules().find("SalesOrder"));
        var owner = retry.getAccounts().authenticate("owner", password);
        assertTrue(owner.isGod());
        assertEquals(owner.id(), store.stringResult("select CreatedBy from Trade"));
        assertFalse(SampleData.isPending(info));
        stopHost();
        env.setProperty("minierp.bootstrap.user-name", "replacement");
        var restarted = new AppDb(env);
        restarted.initialize();
        assertEquals(owner.id(), restarted.getAccounts().authenticate("owner", password).id());
        assertEquals(1, store.integerResult("select count(*) from " + DbConfig.sysAppUserTableName(), -1));
        assertEquals(1, store.integerResult("select count(*) from Trade", -1));
    }
}
