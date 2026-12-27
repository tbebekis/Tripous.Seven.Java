/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.samples.web;

import java.nio.ByteBuffer;
import java.nio.file.Path;
import java.sql.DriverManager;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tripous.data.DbConnectionInfo;
import tripous.data.DbServerType;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises persistent protection against a private SQLite database. */
class DatabaseKeyRepositoryTest {
    @TempDir Path folder;
    private final DbConnectionInfo info = new DbConnectionInfo();
    private final Instant start = Instant.now();
    private final String password = UUID.randomUUID().toString();
    private String url;

    //  ● Fixture
    /** Creates the sample table without touching registered application databases. */
    @BeforeEach
    void prepare() throws Exception {
        Path file = folder.resolve("test.db3");
        info.setDbServerType(DbServerType.Sqlite);
        info.setConnectionString("Data Source=" + file);
        url = "jdbc:sqlite:" + file;
        try (var db = DriverManager.getConnection(url); var statement = db.createStatement()) {
            statement.execute("create table DataProtectionKey (Id text primary key, FriendlyName text not null, Xml text not null)");
        }
    }
    /** Creates a temporary RSA certificate and keeps the password out of process arguments. */
    private Path certificate(String name) throws Exception {
        Path path = folder.resolve(name + ".p12");
        var builder = new ProcessBuilder(Path.of(System.getProperty("java.home"), "bin", "keytool").toString(),
                "-genkeypair", "-alias", name, "-keyalg", "RSA", "-keysize", "2048", "-dname", "CN=Test",
                "-keystore", path.toString(), "-storetype", "PKCS12", "-storepass:env", "TEST_PASSWORD");
        builder.environment().put("TEST_PASSWORD", password);
        assertEquals(0, builder.start().waitFor());
        return path;
    }
    /** Opens the same database as a fresh host at the requested time. */
    private DataProtector open(int day, KeyCertificate certificate) {
        var repository = new DatabaseKeyRepository(() -> info, certificate, () -> start.plus(Duration.ofDays(day)));
        return new DataProtectionProvider("MiniCrm.WebApi", repository).createProtector("MiniCrm.Access.v1");
    }
    /** Returns the number of committed keys. */
    private int count() throws Exception {
        try (var db = DriverManager.getConnection(url); var statement = db.createStatement();
             var rows = statement.executeQuery("select count(*) from DataProtectionKey")) {
            assertTrue(rows.next());
            return rows.getInt(1);
        }
    }

    /** Reads the public key ID in the Tink output prefix. */
    private int keyId(String token) {
        return ByteBuffer.wrap(Base64.getUrlDecoder().decode(token)).getInt(1);
    }

    //  ● Persistence
    /** Restarts preserve existing tokens and rotate the primary key at ninety days. */
    @Test
    void rotation() throws Exception {
        var time = new AtomicReference<>(start);
        var repository = new DatabaseKeyRepository(() -> info, null, time::get);
        var first = new DataProtectionProvider("MiniCrm.WebApi", repository).createProtector("MiniCrm.Access.v1");
        assertEquals(0, count());
        String token = first.protect("original");
        assertEquals(1, keyId(token));
        Instant preparation = start.plus(Duration.ofDays(88));
        time.set(preparation.minusSeconds(1));
        assertEquals(1, keyId(first.protect("before")));
        assertEquals(1, count());
        time.set(preparation);
        assertEquals(1, keyId(first.protect("prepared")));
        assertEquals(2, count());
        assertEquals(1, keyId(open(89, null).protect("restart")));
        time.set(start.plus(Duration.ofDays(90)).minusSeconds(1));
        assertEquals(1, keyId(first.protect("last second")));
        time.set(start.plus(Duration.ofDays(90)));
        String second = first.protect("second");
        assertEquals(2, keyId(second));
        assertEquals("original", first.unprotect(token));
        assertEquals("second", open(90, null).unprotect(second));
        assertEquals(2, count());
        var restarted = open(91, null);
        assertEquals("original", restarted.unprotect(token));
        assertEquals("second", restarted.unprotect(second));
        assertEquals(2, count());
    }
    /** A second host refreshes daily and can read the successor before its own clock reaches activation. */
    @Test
    void propagation() throws Exception {
        var time = new AtomicReference<>(start);
        var repository = new DatabaseKeyRepository(() -> info, null, time::get);
        var reader = new DataProtectionProvider("MiniCrm.WebApi", repository).createProtector("MiniCrm.Access.v1");
        String original = reader.protect("first");
        var cached = repository.activeRing();
        time.set(start.plus(Duration.ofHours(24)).minusSeconds(1));
        assertSame(cached, repository.activeRing());
        time.set(start.plus(Duration.ofDays(1)));
        assertNotSame(cached, repository.activeRing());
        assertEquals(1, keyId(open(88, null).protect("prepare")));
        time.set(start.plus(Duration.ofDays(89)).plusSeconds(1));
        assertEquals(1, keyId(reader.protect("old")));
        String token = open(90, null).protect("new");
        assertEquals(2, keyId(token));
        assertEquals("new", reader.unprotect(token));
        time.set(start.plus(Duration.ofDays(90)));
        assertEquals(2, keyId(reader.protect("active")));
        assertEquals("first", reader.unprotect(original));
        assertEquals(2, keyId(open(176, null).protect("next preparation")));
        assertEquals(3, count());
        assertEquals(3, keyId(open(178, null).protect("next activation")));
    }
    /** Concurrent hosts must agree on one committed primary. */
    @Test
    void race() throws Exception {
        raceAt(0, 1);
        raceAt(88, 2);
        assertEquals(2, keyId(open(90, null).protect("activated")));
    }
    /** Starts two writers against the same generation. */
    private void raceAt(int day, int expectedCount) throws Exception {
        var barrier = new CyclicBarrier(2);
        try (var pool = Executors.newFixedThreadPool(2)) {
            var task = (java.util.concurrent.Callable<String>) () -> {
                var protector = open(day, null);
                barrier.await();
                return protector.protect("shared");
            };
            var a = pool.submit(task);
            var b = pool.submit(task);
            var reader = open(day + 1, null);
            assertEquals("shared", reader.unprotect(a.get()));
            assertEquals("shared", reader.unprotect(b.get()));
            assertEquals(expectedCount, count());
        }
    }
    /** A missing or unrelated certificate must never replace unreadable keys. */
    @Test
    void protectedKeys() throws Exception {
        var path = certificate("right");
        var cert = new KeyCertificate(path, password.toCharArray());
        var other = new KeyCertificate(certificate("wrong"), password.toCharArray());
        var repository = new DatabaseKeyRepository(() -> info, path, password.toCharArray());
        var protector = new DataProtectionProvider("MiniCrm.WebApi", repository).createProtector("MiniCrm.Access.v1");
        String token = protector.protect("original");
        assertEquals("original", open(1, cert).unprotect(token));
        assertThrows(IllegalStateException.class, () -> open(100, null).protect("bad"));
        assertThrows(IllegalStateException.class, () -> open(100, other).protect("bad"));
        assertEquals(1, count());
        assertEquals(2, keyId(open(100, cert).protect("late rotation")));
        assertEquals("original", open(100, cert).unprotect(token));
        assertEquals(2, count());
        try (var db = DriverManager.getConnection(url); var statement = db.createStatement()) {
            statement.executeUpdate("update DataProtectionKey set FriendlyName = '2020-01-01T00:00:00Z' where Id = 'tink-v1-1'");
        }
        assertThrows(IllegalStateException.class, () -> open(101, cert).protect("bad"));
        assertEquals(2, count());
    }
}
