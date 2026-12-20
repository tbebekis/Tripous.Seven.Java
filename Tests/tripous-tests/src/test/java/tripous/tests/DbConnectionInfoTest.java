/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.tests;

import org.junit.jupiter.api.Test;
import tripous.data.DbConAdapters;
import tripous.data.DbConnectionInfo;
import tripous.data.DbServerType;
import tripous.data.JdbcConnectionSettings;

import java.util.ArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.junit.jupiter.api.Assertions.*;

/** Tests adapter selection and per-connection cache lifetime without opening a database. */
class DbConnectionInfoTest {
    //  ● Configuration
    /** New descriptions start unnamed with SQLite selected and no original text. */
    @Test
    void defaultsToSqlite() {
        var info = new DbConnectionInfo();
        assertEquals("", info.name());
        assertEquals("", info.connectionString());
        assertEquals(DbServerType.Sqlite, info.dbServerType());
        assertSame(DbConAdapters.get(DbServerType.Sqlite), info.getConnectionStringAdapter());
    }
    /** Conversion preserves original text, unresolved paths and private driver properties. */
    @Test
    void retainsOriginalSettings() {
        var info = new DbConnectionInfo();
        String text = "  FileName = '[Data]/δοκιμή;a.db' ; Pwd = 'abc' ; ";
        info.setConnectionString(text);
        var first = info.jdbcConnectionSettings();
        assertEquals("jdbc:sqlite:[Data]/δοκιμή;a.db", first.url());
        first.properties().clear();
        info.setConnectionString(new String(text));
        info.setDbServerType(DbServerType.Sqlite);
        info.setName("Main");
        assertEquals("Main", info.name());
        assertSame(first, info.jdbcConnectionSettings());
        assertEquals("abc", info.jdbcConnectionSettings().properties().getProperty("password"));
        assertEquals(text, info.connectionString());
    }
    /** Changes to either conversion input invalidate the previous result. */
    @Test
    void comparesTextExactlyAndSwitchesAdapters() {
        var info = new DbConnectionInfo();
        info.setConnectionString("Database=test;Password=abc");
        var first = info.jdbcConnectionSettings();
        info.setConnectionString("Database=test;Password=Abc");
        var second = info.jdbcConnectionSettings();
        assertNotSame(first, second);
        assertEquals("Abc", second.properties().getProperty("password"));
        info.setDbServerType(DbServerType.PostgreSql);
        assertSame(DbConAdapters.get(DbServerType.PostgreSql), info.getConnectionStringAdapter());
        var third = info.jdbcConnectionSettings();
        assertNotSame(second, third);
        assertEquals("jdbc:postgresql:test", third.url());
        info.setConnectionString("Database=test;Password=Abc ");
        assertNotSame(third, info.jdbcConnectionSettings());
    }
    /** Failed conversion cannot return stale settings or block subsequent corrections. */
    @Test
    void defersErrorsUntilReadAndAllowsCorrection() {
        var info = new DbConnectionInfo();
        info.setConnectionString("Database=old");
        info.jdbcConnectionSettings();
        info.setConnectionString("Database=a;Database=b");
        assertEquals("Database=a;Database=b", info.connectionString());
        assertThrows(IllegalArgumentException.class, info::jdbcConnectionSettings);
        assertThrows(IllegalArgumentException.class, info::jdbcConnectionSettings);
        info.setConnectionString("Database=:memory:");
        assertEquals("jdbc:sqlite::memory:", info.jdbcConnectionSettings().url());
    }

    //  ● Concurrent access
    /** Readers share one conversion even when they request the first value together. */
    @Test
    void publishesOneResultPerInstance() throws Exception {
        var info = new DbConnectionInfo();
        var start = new CountDownLatch(1);
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            var reads = new ArrayList<Future<JdbcConnectionSettings>>();
            for (int i = 0; i < 64; i++) {
                reads.add(executor.submit(() -> {
                    start.await();
                    return info.jdbcConnectionSettings();
                }));
            }
            start.countDown();
            var first = reads.getFirst().get();
            for (var read : reads) {
                assertSame(first, read.get());
            }
            assertNotSame(first, new DbConnectionInfo().jdbcConnectionSettings());
        }
    }
    /** A conversion always uses one complete text and the last assignment wins after all writes. */
    @Test
    void keepsCacheConsistentWithConcurrentWrites() throws Exception {
        var info = new DbConnectionInfo();
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            var tasks = new ArrayList<Future<?>>();
            for (int i = 0; i < 500; i++) {
                String db = "db" + i;
                tasks.add(executor.submit(() -> {
                    info.setConnectionString("Database=" + db + ";Tag=" + db);
                    var settings = info.jdbcConnectionSettings();
                    assertEquals("jdbc:sqlite:" + settings.properties().getProperty("Tag"), settings.url());
                }));
            }
            for (var task : tasks) {
                task.get();
            }
        }
        var expected = info.getConnectionStringAdapter().toJdbcConnectionSettings(info.connectionString());
        assertEquals(expected.url(), info.jdbcConnectionSettings().url());
        assertEquals(expected.properties(), info.jdbcConnectionSettings().properties());
    }
}
