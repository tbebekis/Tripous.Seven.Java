/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.tests;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tripous.data.DbConfig;
import tripous.data.DbConnectionInfo;
import tripous.data.DbIni;
import tripous.data.SqlStore;

import java.nio.file.Path;
import java.sql.SQLException;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises infrastructure settings through real SQLite connections. */
class DbIniTest {
    private final String tableName = DbConfig.sysDbIniTableName();
    private final String entryField = DbConfig.sysDbIniEntryField();
    private final String valueField = DbConfig.sysDbIniValueField();
    private final String blobField = DbConfig.sysDbIniBlobField();

    //  ● Test isolation
    /** Uses a private file shared by all connections in a test. */
    private static DbConnectionInfo connection(Path folder) {
        var info = new DbConnectionInfo();
        info.setConnectionString("Database=" + folder.resolve("settings.db"));
        return info;
    }
    /** Restores the process-wide names even after a failed test. */
    @AfterEach
    void restoreNames() {
        DbConfig.setSysDbIniTableName(tableName);
        DbConfig.setSysDbIniEntryField(entryField);
        DbConfig.setSysDbIniValueField(valueField);
        DbConfig.setSysDbIniBlobField(blobField);
    }

    //  ● Settings
    /** Creates the standard table once and preserves existing text and binary data. */
    @Test
    void createsAndReopensSettings(@TempDir Path folder) throws SQLException {
        assertEquals("SYS_INI", tableName);
        assertEquals("EntryKey", entryField);
        assertEquals("EntryValue", valueField);
        assertEquals("EntryData", blobField);
        var info = connection(folder);
        var ini = new DbIni(info);
        var store = new SqlStore(info);
        assertTrue(store.tableExists("SYS_INI"));
        assertEquals(-1, ini.readInteger("missing", -1));
        assertNull(ini.readString("missing", null));
        ini.writeString("Author's key", "O'Brien");
        ini.writeInteger("Version", 2);
        store.execSql("UPDATE SYS_INI SET EntryData = X'0102' WHERE EntryKey = 'Version'");
        ini.writeInteger("Version", 3);
        var reopened = new DbIni(info);
        assertEquals("O'Brien", reopened.readString("Author's key", "missing"));
        assertEquals(3, reopened.readInteger("Version", -1));
        assertEquals("0102", store.selectResult("SELECT hex(EntryData) FROM SYS_INI WHERE EntryKey = 'Version'"));
        assertEquals(2, store.integerResult("SELECT COUNT(*) FROM SYS_INI", -1));
    }
    /** Null, malformed and overflowing values use the caller's fallback. */
    @Test
    void readsSignedIntegersAndDefaults(@TempDir Path folder) throws SQLException {
        var ini = new DbIni(connection(folder));
        ini.writeString("Key", null);
        assertEquals("missing", ini.readString("Key", "missing"));
        assertEquals(-1, ini.readInteger("Key", -1));
        for (String invalid : List.of("", " ", "2.5", "1,000", "2147483648", "-2147483649", "abc")) {
            ini.writeString("Key", invalid);
            assertEquals(-1, ini.readInteger("Key", -1));
        }
        ini.writeString("Key", " +42 ");
        assertEquals(42, ini.readInteger("Key", -1));
        for (int value : List.of(Integer.MIN_VALUE, 0, Integer.MAX_VALUE)) {
            ini.writeInteger("Key", value);
            assertEquals(Integer.toString(value), ini.readString("Key", null));
            assertEquals(value, ini.readInteger("Key", -1));
        }
    }
    /** A caller can roll back or commit both the insert and update paths as a unit. */
    @Test
    void honorsCallerTransaction(@TempDir Path folder) throws SQLException {
        var info = connection(folder);
        var ini = new DbIni(info);
        var store = new SqlStore(info);
        String entry = "Database.Version.DEFAULT.Application";
        ini.writeInteger(entry, 3);
        try (var context = store.beginTransactionContext()) {
            ini.writeInteger(context, entry, 4);
            ini.writeString(context, "New", "first");
            assertEquals(2, store.integerResult(context, "SELECT COUNT(*) FROM SYS_INI", -1));
            context.rollback();
        }
        assertEquals(3, ini.readInteger(entry, -1));
        assertNull(ini.readString("New", null));
        store.execSql(context -> {
            ini.writeInteger(context, entry, 4);
            ini.writeString(context, "New", "second");
        });
        assertEquals(4, ini.readInteger(entry, -1));
        assertEquals("second", ini.readString("New", null));
    }
    /** Each instance keeps the configured names it captured at construction. */
    @Test
    void capturesCustomNames(@TempDir Path folder) throws SQLException {
        var info = connection(folder);
        DbConfig.setSysDbIniTableName("AppSettings");
        DbConfig.setSysDbIniEntryField("SettingKey");
        DbConfig.setSysDbIniValueField("SettingText");
        DbConfig.setSysDbIniBlobField("SettingBytes");
        var custom = new DbIni(info);
        restoreNames();
        var standard = new DbIni(info);
        custom.writeString("Language", "Ελληνικά");
        standard.writeString("Language", "English");
        assertEquals("Ελληνικά", custom.readString("Language", null));
        assertEquals("English", standard.readString("Language", null));
        assertEquals("Ελληνικά", new SqlStore(info).selectResult(
                "SELECT SettingText FROM AppSettings WHERE SettingKey = 'Language' AND SettingBytes IS NULL"));
    }
    /** Rejects invalid configuration before issuing DDL and refuses blank entry names. */
    @Test
    void validatesNamesAndArguments(@TempDir Path folder) throws SQLException {
        var info = connection(folder);
        for (String name : List.of("", " ", "A.B", "bad name", "bad$key", "7Name", "T; DROP TABLE T")) {
            DbConfig.setSysDbIniTableName(name);
            assertThrows(IllegalArgumentException.class, () -> new DbIni(info));
        }
        restoreNames();
        DbConfig.setSysDbIniBlobField("A B");
        assertThrows(IllegalArgumentException.class, () -> new DbIni(info));
        restoreNames();
        assertFalse(new SqlStore(info).tableExists(tableName));
        var ini = new DbIni(info);
        assertThrows(IllegalArgumentException.class, () -> ini.readString(null, null));
        assertThrows(IllegalArgumentException.class, () -> ini.writeInteger(" ", 1));
        assertThrows(NullPointerException.class, () -> ini.writeString(null, "Key", "Value"));
    }
}
