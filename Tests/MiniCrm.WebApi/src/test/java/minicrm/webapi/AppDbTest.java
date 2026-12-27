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
        request.setSecure(secure);
        return request;
    }
    /** Remote callers cannot use forwarding headers to advertise setup privileges. */
    @Test
    void localSetupOnly() {
        var env = new MockEnvironment();
        var production = new AppDb(env);
        assertFalse(production.canRunSetup(request("127.0.0.1", true)));
        env.setActiveProfiles("development");
        var db = new AppDb(env);
        assertTrue(db.canRunSetup(request("::1", true)));
        assertTrue(db.canRunSetup(request("::ffff:127.0.0.1", true)));
        assertFalse(db.canRunSetup(request("127.0.0.1", false)));
        assertFalse(db.canRunSetup(request("localhost", true)));
        var remote = request("192.0.2.1", true);
        remote.addHeader("X-Forwarded-For", "127.0.0.1");
        assertFalse(db.canRunSetup(remote));
        var state = db.getSetupInfo(new StartupInfo(StartupStep.RequiresConnectionSetup), remote);
        assertFalse(state.canSetUpDatabase());
        assertNull(state.defaultDatabasePath());
    }

    //  ● Database preparation
    /** Production never opens the interactive setup path when configuration is absent. */
    @Test
    void missingProductionConfiguration() {
        var db = new AppDb(new MockEnvironment());
        var error = assertThrows(IllegalStateException.class, db::initialize);
        assertTrue(error.getMessage().contains("minicrm.connection-string"));
        assertNull(db.getReadyConnection());
    }
    /** Confirms each setup step, including persistence of the chosen connection. */
    @Test
    void firstRun() throws Exception {
        var env = new MockEnvironment().withProperty("minicrm.load-sample-data", "true");
        env.setActiveProfiles("development");
        var db = new AppDb(env);
        var local = request("127.0.0.1", true);
        db.initialize();
        var state = db.getSetupInfo(AppHost.getStartupInfo(db.getAccounts(), null), local);
        assertTrue(state.canSetUpDatabase());
        assertEquals(folder.resolve("mini-crm.db3").toString(), state.defaultDatabasePath());
        assertFalse(Files.exists(Path.of(state.defaultDatabasePath())));
        Path chosen = folder.resolve("chosen.db3");
        db.createDatabase(DbServerType.Sqlite, "Data Source=" + chosen);
        assertTrue(Files.exists(chosen));
        assertTrue(Files.exists(folder.resolve("mini-crm.db3.connections.json")));
        assertTrue(DataRegistry.modules().containsName("Customer"));
        state = db.getSetupInfo(AppHost.getStartupInfo(db.getAccounts(), null), local);
        assertTrue(state.canCreateFirstAccount());
        assertFalse(state.canSetUpDatabase());
        assertNull(state.defaultDatabasePath());
        var user = db.createFirstAccount("tester", "Test Account", UUID.randomUUID().toString());
        assertTrue(user.isGod());
        assertNull(db.createFirstAccount("second", "Another Account", UUID.randomUUID().toString()));
        state = AppHost.getStartupInfo(db.getAccounts(), null);
        assertEquals(StartupStep.RequiresLogin, state.step());
        assertTrue(state.supportedCultures().length > 0);
        assertEquals(StartupStep.Ready, AppHost.getStartupInfo(db.getAccounts(), new UserContext(user)).step());
    }
    /** A partial bootstrap cannot leave production running without a usable account. */
    @Test
    void productionBootstrap() throws Exception {
        String password = UUID.randomUUID().toString();
        var env = new MockEnvironment()
                .withProperty("minicrm.connection-string", "Data Source=" + folder.resolve("production.db3"))
                .withProperty("minicrm.bootstrap.password", password);
        var db = new AppDb(env);
        var error = assertThrows(IllegalStateException.class, db::initialize);
        assertTrue(error.getMessage().contains("minicrm.bootstrap"));
        assertFalse(error.getMessage().contains(password));
        assertNull(db.getAccounts());
        assertNull(Db.connections().find(name));
        env.setProperty("minicrm.bootstrap.user-name", "tester");
        env.setProperty("minicrm.bootstrap.full-name", "Test Account");
        db.initialize();
        assertTrue(db.getAccounts().authenticate("tester", password).isGod());
        assertFalse(Files.exists(folder.resolve("mini-crm.db3.connections.json")));
    }
    /** A configured missing database needs confirmation but no path suggestion. */
    @Test
    void configuredDevelopment() throws Exception {
        var path = folder.resolve("missing.db3");
        var env = new MockEnvironment().withProperty("minicrm.connection-string", "Data Source=" + path);
        env.setActiveProfiles("development");
        var db = new AppDb(env);
        db.initialize();
        assertNotNull(db.getConfiguredConnection());
        assertNull(db.getReadyConnection());
        assertFalse(Files.exists(path));
        var state = db.getSetupInfo(AppHost.getStartupInfo(null, null), request("::1", true));
        assertTrue(state.canSetUpDatabase());
        assertNull(state.defaultDatabasePath());
    }
}
