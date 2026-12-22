/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.tests;

import org.junit.jupiter.api.Test;
import tripous.PropertyChangedArgs;
import tripous.data.DataFieldType;
import tripous.data.Db;
import tripous.data.DbConfig;
import tripous.data.DbConnectionInfo;
import tripous.data.DbConnections;
import tripous.data.IsolationLevel;

import java.util.ArrayList;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.*;

/** Tests shared configuration and registration without accessing files or databases. */
class DbTest {
    //  ● Configuration
    /** Preserves the C# startup conventions and editor defaults. */
    @Test
    void matchesStartupDefaults() {
        assertEquals("DEFAULT", DbConfig.defaultConnectionName());
        assertEquals("DbConnections.json", DbConfig.connectionsFileName());
        assertEquals("DbGlobalSettings.json", Db.dbGlobalSettingsFileName());
        assertEquals(IsolationLevel.Unspecified, DbConfig.defaultTransactionIsolationLevel());
        assertEquals(DataFieldType.String, DbConfig.defaultPrimaryKeyType());
        assertTrue(DbConfig.guidOids());
        assertEquals(63, DbConfig.generatedIdentifierMaxLength());
        assertEquals(63, DbConfig.postgreSqlIdentifierMaxBytes());
        assertEquals(64, DbConfig.mySqlIdentifierMaxCharacters());
        assertEquals(128, DbConfig.oracleIdentifierMaxBytes());
        assertEquals(63, DbConfig.firebirdIdentifierMaxCharacters());
        assertEquals(128, DbConfig.msSqlIdentifierMaxCharacters());
        var settings = Db.settings();
        assertSame(settings, Db.settings());
        assertEquals(400, settings.defaultRowLimit());
        assertEquals(30, settings.defaultCommandTimeoutSeconds());
        assertEquals(3, settings.locatorMinimumSearchTextLength());
        assertEquals(75, settings.locatorMaximumDropDownRows());
        assertFalse(settings.idFieldsVisible());
        assertFalse(settings.logSqlStatements());
    }
    /** The GUID convention always follows the current default key type. */
    @Test
    void derivesGuidOidsFromPrimaryKeyType() {
        var previous = DbConfig.defaultPrimaryKeyType();
        try {
            for (var type : List.of(DataFieldType.Integer, DataFieldType.Int64, DataFieldType.String)) {
                DbConfig.setDefaultPrimaryKeyType(type);
                assertEquals(type, DbConfig.defaultPrimaryKeyType());
                assertEquals(type == DataFieldType.String, DbConfig.guidOids());
            }
            assertThrows(NullPointerException.class, () -> DbConfig.setDefaultPrimaryKeyType(null));
            assertEquals(DataFieldType.String, DbConfig.defaultPrimaryKeyType());
        } finally {
            DbConfig.setDefaultPrimaryKeyType(previous);
        }
    }
    /** As in C#, the identifier generator checks the minimum length at use time. */
    @Test
    void retainsConfiguredIdentifierLimit() {
        int previous = DbConfig.generatedIdentifierMaxLength();
        try {
            for (int length : List.of(30, 14, 13)) {
                DbConfig.setGeneratedIdentifierMaxLength(length);
                assertEquals(length, DbConfig.generatedIdentifierMaxLength());
            }
        } finally {
            DbConfig.setGeneratedIdentifierMaxLength(previous);
        }
    }
    /** Keeps each provider target independent of the shared identifier generator. */
    @Test
    void keepsProviderIdentifierLimitsIndependent() {
        int generated = DbConfig.generatedIdentifierMaxLength();
        int postgreSql = DbConfig.postgreSqlIdentifierMaxBytes();
        int mySql = DbConfig.mySqlIdentifierMaxCharacters();
        int oracle = DbConfig.oracleIdentifierMaxBytes();
        int firebird = DbConfig.firebirdIdentifierMaxCharacters();
        int msSql = DbConfig.msSqlIdentifierMaxCharacters();
        try {
            DbConfig.setPostgreSqlIdentifierMaxBytes(30);
            DbConfig.setMySqlIdentifierMaxCharacters(31);
            DbConfig.setOracleIdentifierMaxBytes(32);
            DbConfig.setFirebirdIdentifierMaxCharacters(33);
            DbConfig.setMsSqlIdentifierMaxCharacters(34);
            assertEquals(30, DbConfig.postgreSqlIdentifierMaxBytes());
            assertEquals(31, DbConfig.mySqlIdentifierMaxCharacters());
            assertEquals(32, DbConfig.oracleIdentifierMaxBytes());
            assertEquals(33, DbConfig.firebirdIdentifierMaxCharacters());
            assertEquals(34, DbConfig.msSqlIdentifierMaxCharacters());
            assertEquals(generated, DbConfig.generatedIdentifierMaxLength());
        } finally {
            DbConfig.setPostgreSqlIdentifierMaxBytes(postgreSql);
            DbConfig.setMySqlIdentifierMaxCharacters(mySql);
            DbConfig.setOracleIdentifierMaxBytes(oracle);
            DbConfig.setFirebirdIdentifierMaxCharacters(firebird);
            DbConfig.setMsSqlIdentifierMaxCharacters(msSql);
        }
    }
    /** Editors restore defaults for invalid input and accept both inclusive endpoints. */
    @Test
    void appliesLocatorRanges() {
        var settings = Db.settings();
        int length = settings.locatorMinimumSearchTextLength();
        int rows = settings.locatorMaximumDropDownRows();
        try {
            for (int value : List.of(6, 3, 5, 2, 4, 7)) {
                settings.setLocatorMinimumSearchTextLength(value);
                assertEquals(value < 3 || value > 6 ? 3 : value, settings.locatorMinimumSearchTextLength());
            }
            for (int value : List.of(30, 150, 29, 100, 151)) {
                settings.setLocatorMaximumDropDownRows(value);
                assertEquals(value < 30 || value > 150 ? 75 : value, settings.locatorMaximumDropDownRows());
            }
        } finally {
            settings.setLocatorMinimumSearchTextLength(length);
            settings.setLocatorMaximumDropDownRows(rows);
        }
    }
    /** Subscribers observe the effective value and can unsubscribe. */
    @Test
    void notifiesOnlyEffectiveChanges() {
        var settings = Db.settings();
        int limit = settings.defaultRowLimit();
        var events = new ArrayList<PropertyChangedArgs>();
        var values = new ArrayList<Integer>();
        Consumer<PropertyChangedArgs> listener = args -> {
            events.add(args);
            values.add(settings.defaultRowLimit());
        };
        settings.addPropertyChangedListener(listener);
        try {
            settings.setDefaultRowLimit(0);
            settings.setDefaultRowLimit(200);
            settings.setDefaultRowLimit(200);
            settings.setDefaultRowLimit(-1);
            settings.setIdFieldsVisible(true);
            settings.setLogSqlStatements(true);
            settings.setLogSqlStatements(true);
            settings.removePropertyChangedListener(listener);
            settings.setDefaultRowLimit(5);
            assertEquals(List.of(200, 400, 400, 400), values);
            assertEquals(List.of("defaultRowLimit", "defaultRowLimit", "idFieldsVisible", "logSqlStatements"),
                    events.stream().map(PropertyChangedArgs::propertyName).toList());
            events.forEach(event -> assertSame(settings, event.source()));
        } finally {
            settings.removePropertyChangedListener(listener);
            settings.setDefaultRowLimit(limit);
            settings.setIdFieldsVisible(false);
            settings.setLogSqlStatements(false);
        }
    }
    /** Only new descriptions take the new command timeout. Isolation remains unresolved. */
    @Test
    void separatesCommandAndTransactionDefaultsFromJdbcSettings() {
        var settings = Db.settings();
        int timeout = settings.defaultCommandTimeoutSeconds();
        var isolation = DbConfig.defaultTransactionIsolationLevel();
        try {
            settings.setDefaultCommandTimeoutSeconds(20);
            var first = new DbConnectionInfo();
            var cached = first.jdbcConnectionSettings();
            settings.setDefaultCommandTimeoutSeconds(60);
            DbConfig.setDefaultTransactionIsolationLevel(IsolationLevel.ReadCommitted);
            var second = new DbConnectionInfo();
            assertEquals(20, first.commandTimeoutSeconds());
            assertEquals(60, second.commandTimeoutSeconds());
            assertEquals(IsolationLevel.Unspecified, second.transactionIsolationLevel());
            assertEquals(IsolationLevel.ReadCommitted, DbConfig.defaultTransactionIsolationLevel());
            settings.setDefaultCommandTimeoutSeconds(0);
            assertEquals(30, settings.defaultCommandTimeoutSeconds());
            first.setCommandTimeoutSeconds(0);
            first.setTransactionIsolationLevel(IsolationLevel.Serializable);
            assertEquals(0, first.commandTimeoutSeconds());
            assertEquals(IsolationLevel.Serializable, first.transactionIsolationLevel());
            assertSame(cached, first.jdbcConnectionSettings());
        } finally {
            settings.setDefaultCommandTimeoutSeconds(timeout);
            DbConfig.setDefaultTransactionIsolationLevel(isolation);
        }
    }

    //  ● Connection registration
    /** Lookup retains original names and the live list keeps its identity. */
    @Test
    void preservesRegistrationOrderAndNames() {
        var connections = new DbConnections();
        var main = new DbConnectionInfo();
        var archive = new DbConnectionInfo();
        main.setName("Main");
        archive.setName("Archive");
        connections.add(main);
        connections.add(archive);
        assertSame(main, connections.find("MAIN"));
        assertTrue(connections.contains("archive"));
        assertEquals("Main", connections.get("main").name());
        var list = connections.list();
        assertEquals(List.of(main, archive), list);
        assertTrue(connections.remove("mAIN"));
        assertFalse(connections.remove("Main"));
        assertNull(connections.find("main"));
        assertThrows(NoSuchElementException.class, () -> connections.get("main"));
        assertSame(list, connections.list());
        assertEquals(List.of(archive), list);
        list.clear();
        list.add(main);
        assertSame(main, connections.get("main"));
    }
    /** Invalid names and duplicate registrations leave the original entry intact. */
    @Test
    void rejectsBlankAndDuplicateNames() {
        var connections = new DbConnections();
        var first = new DbConnectionInfo();
        first.setName("  ");
        assertThrows(IllegalArgumentException.class, () -> connections.add(first));
        assertThrows(IllegalArgumentException.class, () -> connections.get(""));
        first.setName("Main");
        connections.add(first);
        var duplicate = new DbConnectionInfo();
        duplicate.setName("MAIN");
        assertThrows(IllegalArgumentException.class, () -> connections.add(duplicate));
        assertEquals(List.of(first), connections.list());
    }
    /** The default name is resolved at lookup time. */
    @Test
    void resolvesSharedConnectionsByConfiguredName() {
        String previous = DbConfig.defaultConnectionName();
        var info = new DbConnectionInfo();
        info.setName("Warehouse");
        Db.connections().add(info);
        try {
            DbConfig.setDefaultConnectionName("warehouse");
            assertSame(info, Db.getDefaultConnectionInfo());
            assertSame(info, Db.getConnectionInfo("WAREHOUSE"));
            DbConfig.setDefaultConnectionName("Missing");
            assertThrows(NoSuchElementException.class, Db::getDefaultConnectionInfo);
        } finally {
            Db.connections().remove(info.name());
            DbConfig.setDefaultConnectionName(previous);
        }
    }
}
