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
import tripous.data.DbConPropType;
import tripous.data.DbServerType;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static tripous.data.DbServerType.*;

/** Exercises the built-in adapters without connecting to a database. */
class DbConAdaptersTest {
    //  ● Shared checks
    /** Checks all input spellings against the same URL and complete driver properties. */
    private void checkSettings(DbServerType type, String url, Map<String, String> properties, String... inputs) {
        var adapter = DbConAdapters.get(type);
        for (String input : inputs) {
            var settings = adapter.toJdbcConnectionSettings(input);
            assertEquals(url, settings.url());
            assertEquals(properties, settings.properties());
        }
    }
    /** Verifies that neither input order allows a conflicting component to override another. */
    private void checkConflict(DbServerType type, String left, String right) {
        var adapter = DbConAdapters.get(type);
        for (String input : List.of(left + ";" + right, right + ";" + left)) {
            assertThrows(IllegalArgumentException.class, () -> adapter.toJdbcConnectionSettings(input));
        }
    }

    //  ● Registry
    /** Every enum value resolves to exactly one shared adapter. */
    @Test
    void exposesAllAdaptersOnce() {
        var all = DbConAdapters.getAll();
        assertEquals(DbServerType.values().length, all.size());
        for (var type : DbServerType.values()) {
            var adapter = DbConAdapters.get(type);
            assertEquals(type, adapter.serverType());
            assertSame(adapter, DbConAdapters.get(type));
            assertTrue(all.contains(adapter));
        }
        assertThrows(UnsupportedOperationException.class, all::clear);
    }

    //  ● Server adapters
    /** Exercises the C# standard, mixed and native examples with JDBC outputs. */
    @Test
    void acceptsEquivalentSpellings() {
        var user = Map.of("user", "u");
        String standard = "Server=db;Database=test;UserId=u";
        checkSettings(PostgreSql, "jdbc:postgresql://db/test", user, standard,
                "Data Source=db;Database=test;UID=u", "Host=db;Database=test;Username=u");
        checkSettings(MySql, "jdbc:mysql://db/test", user, standard,
                "Host=db;Database=test;User=u", "Server=db;Database=test;Uid=u");
        checkSettings(Firebird, "jdbc:firebirdsql://db/test", user, standard,
                "Data Source=db;Database=test;UID=u", "DataSource=db;Database=test;User=u");
        checkSettings(MsSql, "jdbc:sqlserver://db:1433", Map.of("user", "u", "databaseName", "test"),
                standard + ";Port=1433", "Port=1433;Data Source=db,1433;Database=test;UID=u",
                "Data Source=db,1433;Initial Catalog=test;User Id=u");
        checkSettings(Oracle, "jdbc:oracle:thin:@//db:1521/test", user, standard + ";Port=1521",
                "Data Source=//db:1521/test;Port=1521;UserId=u", "Data Source=//db:1521/test;User Id=u");
    }
    /** Credentials and additional options remain separate from the URL for every server. */
    @Test
    void preservesAdditionalOptionsAndCredentials() {
        for (var adapter : DbConAdapters.getAll()) {
            var settings = adapter.toJdbcConnectionSettings("Database=test;Pwd=' α;=β ';Extra=;EXTRA=''");
            assertFalse(settings.url().contains("α"));
            assertEquals(" α;=β ", settings.properties().getProperty("password"));
            assertEquals("", settings.properties().getProperty("Extra"));
            assertFalse(settings.properties().containsKey("EXTRA"));
        }
    }
    /** The database is a single path component and SSL properties keep the supplied values. */
    @Test
    void encodesDatabaseAndMapsSslOptions() {
        checkSettings(PostgreSql, "jdbc:postgresql://[::1]:5432/a%20b%2Fc%3F%CE%B1",
                Map.of("sslmode", "verify-full"), "Host=::1;Port=5432;Initial Catalog=a b/c?α;SSL Mode=verify-full");
        checkSettings(PostgreSql, "jdbc:postgresql:test", Map.of(), "Database=test");
        checkSettings(MySql, "jdbc:mysql://db:3306/a%2Bb", Map.of("characterEncoding", "UTF-8", "sslMode", "REQUIRED"),
                "Network Address=db;Port=3306;Database=a+b;Character Set=UTF-8;SslMode=REQUIRED",
                "Host=db;Port=3306;Initial Catalog=a+b;characterEncoding=UTF-8;SSL Mode=REQUIRED");
    }
    /** Absolute Firebird paths retain their leading slash. */
    @Test
    void preservesFirebirdPaths() {
        checkSettings(Firebird, "jdbc:firebirdsql://db:3050//data/demo.fdb", Map.of("encoding", "UTF8"),
                "DataSource=db;Port=3050;Database=/data/demo.fdb;Charset=UTF8",
                "Host=db;Port=3050;Initial Catalog=/data/demo.fdb;encoding=UTF8");
    }
    /** Native SQL Server addresses merge with explicit ports and JDBC database names. */
    @Test
    void handlesSqlServerAddresses() {
        checkSettings(MsSql, "jdbc:sqlserver://db:1433", Map.of("databaseName", "a;b",
                        "integratedSecurity", "true", "trustServerCertificate", "False"),
                "Data Source=tcp:db,1433;Port=1433;Initial Catalog='a;b';Trusted_Connection=true;Trust Server Certificate=False");
        checkSettings(MsSql, "jdbc:sqlserver://db\\instance", Map.of(), "Address=db\\instance");
        checkConflict(MsSql, "Data Source=db,1433", "Port=1434");
        checkConflict(MsSql, "Data Source=np:pipe", "Port=1433");
        checkConflict(MsSql, "Initial Catalog=one", "databaseName=two");
    }
    /** Oracle aliases, descriptors and IPv6 endpoints retain their meaning. */
    @Test
    void handlesOracleSources() {
        for (String source : List.of("SALES_ALIAS", "(DESCRIPTION=(ADDRESS=(HOST=db)))", "//[::1]:1521/sales")) {
            checkSettings(Oracle, "jdbc:oracle:thin:@" + source, Map.of("user", "teo"),
                    "Data Source=" + source + ";UserId=teo");
        }
        checkSettings(Oracle, "jdbc:oracle:thin:@//db:1521/test", Map.of(),
                "Port=1521;DataSource=db:1521/test;Host=db;Database=test");
        checkConflict(Oracle, "Data Source=//db:1521/test", "Port=1522");
        checkConflict(Oracle, "Data Source=SALES_ALIAS", "Port=1521");
        checkConflict(Oracle, "Data Source=SALES_ALIAS", "Database=SALES_ALIAS");
        checkConflict(Oracle, "Data Source=(DESCRIPTION=(ADDRESS=(HOST=db)))", "Server=db");
    }
    /** An explicit port cannot be discarded or interpreted as part of another URL field. */
    @Test
    void rejectsUnusablePorts() {
        for (var type : List.of(PostgreSql, MySql, Firebird, MsSql, Oracle)) {
            var adapter = DbConAdapters.get(type);
            for (String input : List.of("Server=db;Database=test;Port=", "Database=test;Port=1234",
                    "Server=db;Database=test;Port=1234/other")) {
                assertThrows(IllegalArgumentException.class, () -> adapter.toJdbcConnectionSettings(input));
            }
        }
    }
    /** A recognized option without an equivalent must never be silently discarded. */
    @Test
    void reportsUnsupportedDriverMappings() {
        var pg = DbConAdapters.get(PostgreSql);
        var oracle = DbConAdapters.get(Oracle);
        assertTrue(pg.parse("Trust Server Certificate=true").hasProp(DbConPropType.TrustServerCertificate));
        assertTrue(oracle.parse("Trusted_Connection=true").hasProp(DbConPropType.IntegratedSecurity));
        assertThrows(IllegalArgumentException.class, () -> pg.toJdbcConnectionSettings("TrustServerCertificate=true"));
        assertThrows(IllegalArgumentException.class, () -> oracle.toJdbcConnectionSettings("Integrated Security=true"));
    }
}
