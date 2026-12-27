/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.samples.web;

import java.nio.file.Path;
import java.sql.SQLException;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tripous.*;
import tripous.data.*;
import tripous.samples.SessionSchema;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises session SQL, authentication and token protection together in isolated SQLite files. */
class ApiSessionsTest {
    private final Instant start = Instant.parse("2026-12-27T09:10:11.123Z");
    private final AtomicReference<Instant> now = new AtomicReference<>(start);
    private final String password = UUID.randomUUID().toString();
    private final String users = DbConfig.sysAppUserTableName();
    private final DbConnectionInfo info = new DbConnectionInfo();
    private AppUserAccounts accounts;
    private AppUser user;
    private SqlStore store;
    private ApiSessions sessions;

    //  ● Fixture
    /** Uses the real system and session table definitions. */
    @BeforeEach
    void prepare(@TempDir Path folder) throws Exception {
        info.setDbServerType(DbServerType.Sqlite);
        info.setConnectionString("Data Source=" + folder.resolve("sessions.db3"));
        store = new SqlStore(info);
        var schema = new Schema();
        new SystemSchemaVersion1().register(schema);
        var version = schema.find(1);
        SessionSchema.registerSessionTables(version);
        for (var table : version.tables())
            store.createTable(table.sqlText());
        accounts = new AppUserAccounts(info);
        user = accounts.createFirstAdministrator("tester", "First User", password);
        sessions = open();
    }
    /** Each host loads its own copy of the persisted ring. */
    private ApiSessions open() {
        var protection = new DataProtectionProvider("MiniCrm.WebApi", new DatabaseKeyRepository(() -> info));
        return new ApiSessions(info, protection, "MiniCrm", now::get);
    }

    //  ● Login
    /** Preserves session culture, reloads account changes and supports idempotent logout. */
    @Test
    void login() throws Exception {
        assertNull(sessions.login(accounts, "tester", "incorrect", null));
        assertEquals(0, store.integerResult("select count(*) from AppUserSession", -1));
        var tokens = sessions.login(accounts, "tester", password, "el-GR");
        assertEquals(900, tokens.expiresIn());
        String json = Json.serialize(tokens);
        assertTrue(json.contains("\"AccessToken\"") && json.contains("\"RefreshToken\"") && json.contains("\"ExpiresIn\""));
        assertEquals(tokens, Json.deserialize(json, TokenResponse.class));
        assertFalse(tokens.toString().contains(tokens.accessToken()));
        assertFalse(tokens.toString().contains(tokens.refreshToken()));
        var other = open();
        var result = other.authenticate(tokens.accessToken());
        assertEquals(user.id(), result.userContext().currentUser().id());
        assertEquals(result.token().sessionId(), result.userContext().sessionId());
        assertEquals(SystemSchema.DEFAULT_COMPANY_ID, result.userContext().companyId());
        assertEquals("el-GR", result.userContext().currentUser().cultureCode());
        assertEquals("en-US", accounts.findActiveProfile(user.id()).cultureCode());
        store.execSql("update " + users + " set UserLevelId = 2, FullName = 'Updated', IsActive = -1");
        var profile = sessions.authenticate(tokens.accessToken()).userContext().currentUser();
        assertEquals(UserLevel.User, profile.userLevel());
        assertEquals("Updated", profile.fullName());
        sessions.revoke(result.token());
        other.revoke(result.token());
        assertNull(sessions.authenticate(tokens.accessToken()));
        assertNull(other.refresh(tokens.refreshToken()));
    }
    /** Session insertion errors must undo LastLoginAt and leave no partial session. */
    @Test
    void rollback() throws Exception {
        store.execSql("update " + users + " set LastLoginAt = null");
        store.execSql("create trigger failSession before insert on AppUserSession begin select raise(abort,'failed'); end");
        assertThrows(SQLException.class, () -> sessions.login(accounts, "tester", password, null));
        assertEquals(1, store.integerResult("select count(*) from " + users + " where LastLoginAt is null", -1));
        assertEquals(0, store.integerResult("select count(*) from AppUserSession", -1));
        assertEquals(0, store.integerResult("select count(*) from DataProtectionKey", -1));
    }

    //  ● Validation
    /** Rejects bad tokens, cross-purpose use and inactive or invalid accounts. */
    @Test
    void rejection() throws Exception {
        var tokens = sessions.createSession(user);
        for (String value : new String[] {null, " ", "bad", "x".repeat(4097), tokens.accessToken() + "!"}) {
            assertNull(sessions.authenticate(value));
            assertNull(sessions.refresh(value));
        }
        assertNull(sessions.authenticate(tokens.refreshToken()));
        assertNull(sessions.refresh(tokens.accessToken()));
        for (String change : new String[] {"IsActive = 0", "IsActive = 1, UserLevelId = 3"}) {
            store.execSql("update " + users + " set " + change);
            assertNull(sessions.authenticate(tokens.accessToken()));
            assertNull(sessions.refresh(tokens.refreshToken()));
        }
        store.execSql("update " + users + " set UserLevelId = 2");
        assertNotNull(sessions.authenticate(tokens.accessToken()));
        store.execSql("update AppUserSession set ExpiresAt = CreatedAt");
        assertNull(sessions.authenticate(tokens.accessToken()));
        assertNull(sessions.refresh(tokens.refreshToken()));
    }
    /** Rejects protected but malformed payloads and distinguishes absent and empty cultures. */
    @Test
    void payloads() throws Exception {
        var protection = new DataProtectionProvider("MiniCrm.WebApi", new DatabaseKeyRepository(() -> info));
        var access = protection.createProtector("MiniCrm.Access.v1");
        for (String invalid : new String[] {"{", "null", "{}", "{\"ExpiresAt\":\"invalid\"}"})
            assertNull(sessions.authenticate(access.protect(invalid)));
        var tokens = sessions.createSession(user);
        var original = sessions.authenticate(tokens.accessToken()).token();
        for (String culture : new String[] {null, ""}) {
            var token = new ApiSessions.SessionToken(original.sessionId(), user.id(), original.expiresAt(), 1, culture);
            var result = sessions.authenticate(access.protect(Json.serialize(token)));
            assertEquals(culture == null ? user.cultureCode() : null, result.userContext().currentUser().cultureCode());
        }
    }
    /** The last refresh cannot extend the original absolute lifetime. */
    @Test
    void expiry() throws Exception {
        var tokens = sessions.createSession(user);
        now.set(start.plus(Duration.ofMinutes(15)));
        assertNull(sessions.authenticate(tokens.accessToken()));
        Instant end = start.plus(Duration.ofHours(8));
        now.set(end.minusSeconds(17));
        var last = sessions.refresh(tokens.refreshToken());
        assertEquals(17, last.expiresIn());
        assertEquals(end, sessions.authenticate(last.accessToken()).token().expiresAt());
        now.set(end);
        assertNull(sessions.authenticate(last.accessToken()));
        assertNull(sessions.refresh(last.refreshToken()));
    }
    /** Access tokens survive normal rotation. Reuse of a spent refresh revokes only its session. */
    @Test
    void replay() throws Exception {
        var tokens = sessions.createSession(user);
        var independent = sessions.createSession(user);
        var next = sessions.refresh(tokens.refreshToken());
        assertNotNull(sessions.authenticate(tokens.accessToken()));
        assertEquals(2, sessions.authenticate(next.accessToken()).token().version());
        assertNull(sessions.refresh(tokens.refreshToken()));
        assertNull(sessions.authenticate(next.accessToken()));
        assertNull(sessions.refresh(next.refreshToken()));
        assertNotNull(sessions.authenticate(independent.accessToken()));
    }
    /** Two hosts racing for one version produce one winner followed by replay revocation. */
    @Test
    void simultaneousRefresh() throws Exception {
        var tokens = sessions.createSession(user);
        var barrier = new CyclicBarrier(2);
        try (var pool = Executors.newFixedThreadPool(2)) {
            Callable<TokenResponse> attempt = () -> {
                var host = open();
                barrier.await();
                return host.refresh(tokens.refreshToken());
            };
            var a = pool.submit(attempt);
            var b = pool.submit(attempt);
            var first = a.get();
            var second = b.get();
            assertNotEquals(first == null, second == null);
            var winner = first == null ? second : first;
            assertNull(sessions.authenticate(winner.accessToken()));
            assertNull(sessions.refresh(winner.refreshToken()));
        }
    }
}
