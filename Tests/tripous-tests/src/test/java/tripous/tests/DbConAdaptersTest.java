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
import tripous.data.DbConProp;
import tripous.data.DbConPropType;
import tripous.data.DbConProps;
import tripous.data.DbServerType;
import tripous.data.SqlProviders;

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
            String standard = adapter.toConnectionString(adapter.parse(input));
            var restored = adapter.toJdbcConnectionSettings(standard);
            assertEquals(url, restored.url());
            assertEquals(properties, restored.properties());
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

    //  ● Tripous output
    /** Checks public provider delegation, creation defaults and the actual JDBC credentials. */
    @Test
    void createsTripousConnections() {
        var users = Map.of(Sqlite, "", PostgreSql, "postgres", MySql, "root", MsSql, "sa", Firebird, "SYSDBA", Oracle, "");
        for (var type : DbServerType.values()) {
            var provider = SqlProviders.getSqlProvider(type);
            assertEquals(users.get(type), provider.superUser());
            String text = provider.createConnectionString("db", "Catalog", "tester", "a;b=c");
            String expected = type == Sqlite ? "Database=Catalog;" : "Server=db;Database=Catalog;UserId=tester;";
            expected += "Password=\"a;b=c\";";
            if (type == Firebird) {
                expected += "Charset=UTF8;";
            } else if (type == MySql) {
                expected += "Charset=utf8mb4;";
            }
            assertEquals(expected, text, type.name());
            var settings = provider.connectionStringAdapter().toJdbcConnectionSettings(text);
            assertEquals("a;b=c", settings.properties().getProperty("password"));
            assertFalse(settings.url().contains("a;b=c"));
        }
    }
    /** Omits absent values while retaining empty credentials and quoted Unicode paths. */
    @Test
    void createsSqliteConnections() {
        var adapter = DbConAdapters.get(Sqlite);
        String path = " Δεδομένα;\"α\".db ";
        var text = adapter.createConnectionString(null, path, null, "");
        assertEquals("jdbc:sqlite:" + path, adapter.toJdbcConnectionSettings(text).url());
        assertEquals("", adapter.parse(text).getValue(DbConPropType.Password));
        assertEquals("Database=:memory:;", adapter.createConnectionString(null, ":memory:", null, null));
        assertThrows(IllegalArgumentException.class, () -> adapter.createConnectionString(null, " ", null, null));
    }
    /** Preserves significant characters, escaped keywords and explicit empty values without mutating the source. */
    @Test
    void writesEditedOptions() {
        var adapter = DbConAdapters.get(PostgreSql);
        var props = adapter.parse("Host=db;UID=test;Pwd=old;A==B=;extra=One");
        String password = "\u00a0'π\";=x\nServer=other\u0085";
        props.setValue(DbConPropType.Password, password);
        props.add(new DbConProp(DbConPropType.Other, "EXTRA", "One"));
        props.add(new DbConProp(DbConPropType.Port, null, null));
        var text = adapter.toConnectionString(props);
        assertTrue(text.startsWith("Server=db;UserId=test;Password="));
        assertTrue(text.endsWith(";A==B=;extra=One;"));
        assertEquals("Host", props.get(DbConPropType.Server).keyword());
        assertEquals(7, props.size());
        var result = adapter.toJdbcConnectionSettings(text);
        assertEquals(password, result.properties().getProperty("password"));
        assertEquals("", result.properties().getProperty("A=B"));
        assertEquals(text, adapter.toConnectionString(adapter.parse(text)));
    }
    /** Rejects conflicting options and malformed input without disclosing values. */
    @Test
    void rejectsInvalidOutput() {
        var adapter = DbConAdapters.get(PostgreSql);
        for (var type : List.of(DbConPropType.Password, DbConPropType.Other)) {
            var props = new DbConProps();
            props.add(new DbConProp(type, "Extra", "secret1"));
            props.add(new DbConProp(type, "EXTRA", "secret2"));
            var error = assertThrows(IllegalArgumentException.class, () -> adapter.toConnectionString(props));
            assertFalse(error.getMessage().contains("secret"));
        }
        for (String key : new String[]{null, "", " leading", "trailing ", "A;B", "A\tB"}) {
            var props = new DbConProps();
            props.add(new DbConProp(DbConPropType.Other, key, "private"));
            assertThrows(IllegalArgumentException.class, () -> adapter.toConnectionString(props));
        }
        assertThrows(IllegalArgumentException.class, () -> adapter.createConnectionString("db", "test", "u", "a\0b"));
    }
    /** Expands simple addresses and preserves the semantics of Oracle aliases and descriptors. */
    @Test
    void writesCompositeAddresses() {
        var ms = DbConAdapters.get(MsSql);
        String text = ms.createConnectionString("tcp:db,1433", "test", null, null);
        assertEquals("jdbc:sqlserver://db:1433", ms.toJdbcConnectionSettings(text).url());
        var oracle = DbConAdapters.get(Oracle);
        assertEquals("Server=db;Port=1521;Database=test;", oracle.createConnectionString("db:1521", "test", null, null));
        for (String source : List.of("SALES_ALIAS", "(DESCRIPTION=(ADDRESS=(HOST=db)))")) {
            var output = oracle.createConnectionString(source, null, "u", null);
            assertTrue(output.startsWith("Data Source="));
            assertEquals("jdbc:oracle:thin:@" + source, oracle.toJdbcConnectionSettings(output).url());
            assertThrows(IllegalArgumentException.class, () -> oracle.toJdbcConnectionSettings(output + "Port=1521"));
        }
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
