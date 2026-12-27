/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package minicrm.webapi;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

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

/** Exercises local setup and production refusal without opening real deployment settings. */
class AppDbTest {
    @TempDir Path folder;

    private final String previous = DbConfig.defaultConnectionName();
    private final String name = "CRM" + UUID.randomUUID().toString().replace("-", "");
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
        isolate(DataRegistry.locators());
        isolate(DataRegistry.lookups());
        isolate(DataRegistry.configProperties());
        isolate(DataRegistry.codeProviders());
    }
    /** Releases schema state and restores the original registrations. */
    @AfterEach
    void restore() {
        Db.connections().remove(name);
        DbSchemas.remove(name);
        Schemas.list().removeIf(schema -> name.equals(schema.connectionName()));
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
        var env = new MockEnvironment().withProperty("minicrm.load-sample-data", "true");
        env.setActiveProfiles(profile);
        var db = new AppDb(env);
        var setup = new WebApiSetup(db::getAccounts);
        var local = request("127.0.0.1", true);
        db.initialize();
        var protector = AppHost.dataProtection(db, env).createProtector("MiniCrm.Access.v1");
        assertThrows(IllegalStateException.class, () -> protector.protect("before setup"));
        assertTrue(setup.isBlocked("/api/operations"));
        assertTrue(setup.isBlocked("/api/startupExtra"));
        assertFalse(setup.isBlocked("/api/startup"));
        assertFalse(setup.isBlocked("/api/startup/database"));
        assertFalse(setup.isBlocked("/health/ready"));
        assertTrue(setup.show("MiniCrm", "Mini CRM", "/").contains("Database setup required"));
        var state = db.getSetupInfo(AppHost.getStartupInfo(db.getAccounts(), null), local);
        assertTrue(state.canSetUpDatabase());
        assertEquals(folder.resolve("mini-crm.db3").toString(), state.defaultDatabasePath());
        assertFalse(Files.exists(Path.of(state.defaultDatabasePath())));
        Path chosen = folder.resolve("chosen.db3");
        db.createDatabase(DbServerType.Sqlite, "Data Source=" + chosen);
        assertTrue(Files.exists(chosen));
        var store = new SqlStore(db.getReadyConnection());
        assertEquals(0, store.integerResult("select count(*) from DataProtectionKey", -1));
        String token = protector.protect("after setup");
        assertEquals(1, store.integerResult("select count(*) from DataProtectionKey", -1));
        var restarted = AppHost.dataProtection(db, env).createProtector("MiniCrm.Access.v1");
        assertEquals("after setup", restarted.unprotect(token));
        assertTrue(Files.exists(folder.resolve("mini-crm.db3.connections.json")));
        assertTrue(DataRegistry.modules().containsName("Customer"));
        state = db.getSetupInfo(AppHost.getStartupInfo(db.getAccounts(), null), local);
        assertTrue(state.canCreateFirstAccount());
        assertTrue(setup.isBlocked("/api/operations"));
        assertTrue(setup.show("MiniCrm", "Mini CRM", "/").contains("Administrator setup required"));
        assertFalse(state.canSetUpDatabase());
        assertNull(state.defaultDatabasePath());
        var user = db.createFirstAccount("tester", "Test Account", UUID.randomUUID().toString());
        assertTrue(user.isGod());
        assertFalse(setup.isBlocked("/api/operations"));
        assertTrue(setup.show("MiniCrm", "Mini CRM", "/").contains("<h2>Ready</h2>"));
        assertNull(db.createFirstAccount("second", "Another Account", UUID.randomUUID().toString()));
        state = AppHost.getStartupInfo(db.getAccounts(), null);
        assertEquals(StartupStep.RequiresLogin, state.step());
        assertTrue(state.supportedCultures().length > 0);
        assertEquals(StartupStep.Ready, AppHost.getStartupInfo(db.getAccounts(), new UserContext(user)).step());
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
            var protector = provider.createProtector("MiniCrm.Access.v1");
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
    /** A Unicode-only bootstrap field must not trigger installation in either profile. */
    @ParameterizedTest
    @ValueSource(strings = {"development", "production"})
    void blankBootstrap(String profile) throws Exception {
        String spaces = "\u0085\u00A0\u2007\u202F";
        var path = folder.resolve("blank.db3");
        var env = new MockEnvironment().withProperty("minicrm.connection-string", "Data Source=" + path);
        env.setActiveProfiles(profile);
        for (String field : List.of("user-name", "full-name", "password")) {
            env.setProperty("minicrm.bootstrap.user-name", "tester");
            env.setProperty("minicrm.bootstrap.full-name", "Test Account");
            env.setProperty("minicrm.bootstrap.password", UUID.randomUUID().toString());
            env.setProperty("minicrm.bootstrap." + field, spaces);
            var db = new AppDb(env);
            db.initialize();
            assertNull(db.getReadyConnection());
            assertFalse(Files.exists(path));
        }
    }
    /** Account names use .NET trimming while passwords retain every character. */
    @Test
    void unicodeAccountFields() throws Exception {
        String spaces = "\u0085\u00A0\u2007\u202F";
        var db = new AppDb(new MockEnvironment().withProperty("minicrm.connection-string", spaces));
        db.initialize();
        assertNull(db.getConfiguredConnection());
        assertThrows(IllegalArgumentException.class, () -> db.createDatabase(DbServerType.Sqlite, spaces));
        db.createDatabase(DbServerType.Sqlite, "Data Source=" + folder.resolve("unicode.db3"));
        var accounts = db.getAccounts();
        String core = UUID.randomUUID().toString();
        String password = spaces + core + spaces;
        assertThrows(IllegalArgumentException.class, () -> accounts.createFirstAdministrator(spaces, "Test", password));
        assertThrows(IllegalArgumentException.class, () -> accounts.createFirstAdministrator("tester", "Test", spaces));
        String name = "t".repeat(64);
        String full = "F".repeat(96);
        var user = accounts.createFirstAdministrator(spaces + name + spaces, spaces + full + spaces, password);
        assertEquals(name, user.userName());
        assertEquals(full, user.fullName());
        assertNull(accounts.authenticate(name, core));
        var profile = accounts.authenticate(spaces + name + spaces, password, spaces);
        assertEquals("en-US", profile.cultureCode());
        var owner = new UserContext(user);
        assertThrows(IllegalArgumentException.class, () -> accounts.createUser(owner, "other", "Other", spaces));
        assertThrows(IllegalArgumentException.class, () -> accounts.changePassword(owner, password, spaces));
        assertThrows(IllegalArgumentException.class, () -> accounts.resetPassword(owner, user.id(), spaces));
    }
    /** Valid unattended credentials allow automatic database creation in either profile. */
    @ParameterizedTest
    @ValueSource(strings = {"development", "production"})
    void bootstrap(String profile) throws Exception {
        String password = UUID.randomUUID().toString();
        var env = new MockEnvironment()
                .withProperty("minicrm.connection-string", "Data Source=" + folder.resolve("auto.db3"))
                .withProperty("minicrm.bootstrap.user-name", "tester")
                .withProperty("minicrm.bootstrap.full-name", "Test Account")
                .withProperty("minicrm.bootstrap.password", password);
        env.setActiveProfiles(profile);
        var db = new AppDb(env);
        db.initialize();
        var store = new SqlStore(db.getReadyConnection());
        assertEquals(0, store.integerResult("select count(*) from DataProtectionKey", -1));
        var provider = AppHost.dataProtection(db, env);
        assertEquals(1, store.integerResult("select count(*) from DataProtectionKey", -1));
        var sessions = AppHost.apiSessions(db, provider);
        var tokens = sessions.login(db.getAccounts(), "tester", password, null);
        assertTrue(sessions.authenticate(tokens.accessToken()).userContext().currentUser().isGod());
        var restarted = AppHost.apiSessions(db, AppHost.dataProtection(db, env));
        var next = restarted.refresh(tokens.refreshToken());
        assertNotNull(sessions.authenticate(next.accessToken()));
        assertFalse(Files.exists(folder.resolve("mini-crm.db3.connections.json")));
    }
    /** Incomplete or invalid credentials leave missing databases untouched. */
    @Test
    void incompleteBootstrap() throws Exception {
        var path = folder.resolve("missing.db3");
        var env = new MockEnvironment().withProperty("minicrm.connection-string", "Data Source=" + path)
                .withProperty("minicrm.bootstrap.password", UUID.randomUUID().toString());
        env.setActiveProfiles("production");
        var db = new AppDb(env);
        db.initialize();
        assertNotNull(db.getConfiguredConnection());
        assertNull(db.getReadyConnection());
        assertFalse(Files.exists(path));
        var state = db.getSetupInfo(AppHost.getStartupInfo(null, null), request("::1", true));
        assertTrue(state.canSetUpDatabase());
        assertNull(state.defaultDatabasePath());
        env.setProperty("minicrm.bootstrap.user-name", "x".repeat(65));
        env.setProperty("minicrm.bootstrap.full-name", "Test Account");
        db.initialize();
        assertFalse(Files.exists(path));
        db.createDatabase(null, null);
        assertFalse(db.getAccounts().hasUsers());
    }
}
