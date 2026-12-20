/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.tests;

import org.junit.jupiter.api.Test;
import tripous.data.DbConPropType;
import tripous.data.DbServerType;
import tripous.data.JdbcConnectionSettings;
import tripous.data.SqliteConAdapter;

import java.util.List;
import java.util.Map;
import java.util.Properties;

import static org.junit.jupiter.api.Assertions.*;

/** Verifies SQLite JDBC output without opening a connection. */
class SqliteConAdapterTest {
    private final SqliteConAdapter adapter = new SqliteConAdapter();

    //  ● SQLite mapping
    /** Standard, native and mixed input identify the same file and options. */
    @Test
    void acceptsAllDatabaseSpellings() {
        assertEquals(DbServerType.Sqlite, adapter.serverType());
        assertTrue(adapter.isValid(DbConPropType.Database));
        assertTrue(adapter.isValid(DbConPropType.Password));
        assertFalse(adapter.isValid(DbConPropType.Server));
        for (String key : List.of("Database", "Data Source", "datasource", "FileName")) {
            var settings = adapter.toJdbcConnectionSettings(key + "=demo.db;Foreign Keys=True");
            assertEquals("jdbc:sqlite:demo.db", settings.url());
            assertEquals(Map.of("Foreign Keys", "True"), settings.properties());
        }
    }
    /** Quoting protects Greek paths, placeholders, delimiters and significant password spaces. */
    @Test
    void keepsPasswordOutOfUrlAndPreservesDriverOptions() {
        var settings = adapter.toJdbcConnectionSettings(
                "Database=\"[Data]/δοκιμή;=1.db\";Pwd=' α'';=β ';TrustServerCertificate=True;Extra=;EXTRA=''");
        assertEquals("jdbc:sqlite:[Data]/δοκιμή;=1.db", settings.url());
        assertEquals(Map.of("password", " α';=β ", "TrustServerCertificate", "True", "Extra", ""),
                settings.properties());
    }
    /** An in-memory connection uses the SQLite memory identifier verbatim. */
    @Test
    void constructsFromEditedProperties() {
        var props = adapter.parse("Database=old.db;Password=old");
        props.setValue(DbConPropType.Database, ":memory:");
        props.setValue(DbConPropType.Password, "new");
        var settings = adapter.construct(props);
        props.setValue(DbConPropType.Password, "later");
        assertEquals("jdbc:sqlite::memory:", settings.url());
        assertEquals(Map.of("password", "new"), settings.properties());
    }
    /** Missing and empty paths do not cause the adapter to choose a file. */
    @Test
    void avoidsInjectingDefaults() {
        for (String input : List.of("", "Database=")) {
            var settings = adapter.toJdbcConnectionSettings(input);
            assertEquals("jdbc:sqlite:", settings.url());
            assertTrue(settings.properties().isEmpty());
        }
    }
    /** Conversion applies conflict checks before constructing any driver settings. */
    @Test
    void checksAliasesBeforeConstruction() {
        var settings = adapter.toJdbcConnectionSettings("Data Source=a;Filename=a;Pwd=x;Password=x");
        assertEquals("jdbc:sqlite:a", settings.url());
        assertEquals(Map.of("password", "x"), settings.properties());
        assertThrows(IllegalArgumentException.class,
                () -> adapter.toJdbcConnectionSettings("Database=a;DataSource=b"));
        var error = assertThrows(IllegalArgumentException.class,
                () -> adapter.toJdbcConnectionSettings("Password=secret;Pwd=other"));
        assertFalse(error.toString().contains("secret"));
    }

    //  ● JDBC settings
    /** Changes to input, inherited defaults and returned properties cannot affect cached output. */
    @Test
    void snapshotsInputAndProvidesIndependentCopies() {
        var defaults = new Properties();
        defaults.setProperty("mode", "ro");
        var source = new Properties(defaults);
        source.setProperty("password", "original");
        var settings = new JdbcConnectionSettings("jdbc:sqlite:test.db", source);
        source.clear();
        defaults.setProperty("mode", "rw");
        var copy = settings.properties();
        copy.remove("mode");
        copy.setProperty("password", "changed");
        assertEquals(Map.of("mode", "ro", "password", "original"), settings.properties());
    }
}
