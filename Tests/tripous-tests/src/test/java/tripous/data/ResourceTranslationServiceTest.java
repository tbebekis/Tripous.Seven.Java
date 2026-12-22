/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import tripous.Sys;
import tripous.Texts;

import java.nio.file.Path;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises resource projection, explicit saves, cache invalidation and competing inserts. */
class ResourceTranslationServiceTest extends ResourceTestFixture {
    //  ● Editor
    /** Shows stored cells for active languages, keeping English and keys protected. */
    private void checkProjection() throws SQLException {
        add("E", "Save", "Save");
        add("G", "save", "Αποθήκευση");
        add("G", "Open", "Άνοιγμα");
        add("X", "Hidden", "Hidden");
        try (var tbl = ResourceTranslationService.load(store)) {
            assertEquals("ResourceTranslations", tbl.name());
            assertEquals(List.of("ResKey", "Lang_1", "Lang_2", "Lang_3", "Lang_4"),
                    tbl.columns().stream().map(DataColumn::name).toList());
            assertEquals(List.of("Resource Key", "German", "Cyprus", "Greek", "English"),
                    tbl.columns().stream().map(DataColumn::caption).toList());
            assertEquals(List.of("D", "C", "G", "E"), tbl.columns().stream().skip(1)
                    .map(col -> col.extendedProperties().get("LanguageId")).toList());
            assertEquals(true, tbl.findColumn("Lang_4").extendedProperties().get("IsEnglish"));
            assertEquals(false, tbl.findColumn("Lang_3").extendedProperties().get("IsEnglish"));
            assertFalse(tbl.hasChanges());
            assertEquals(2, tbl.rowCount());
            var open = tbl.rows().getFirst();
            assertEquals("Open", open.get("ResKey"));
            assertNull(open.get("Lang_4"));
            var save = tbl.rows().getLast();
            assertEquals("Save", save.get("Lang_4"));
            assertEquals("Αποθήκευση", save.get("Lang_3"));
            assertNull(save.get("Lang_1"));
            assertThrows(ReadOnlyException.class, () -> save.set("ResKey", "Other"));
            assertThrows(ReadOnlyException.class, () -> save.set("Lang_4", "Other"));
            save.set("Lang_3", "Edited");
            assertTrue(tbl.hasChanges());
        }
        store.execSql("delete from " + res);
    }
    /** Verifies the current localizer reloads only after committed writes. */
    private void checkEditing() throws SQLException {
        var localizer = new SysStrResLocalizer(store, () -> "el");
        localizer.setAutoInsertMissingKeys(false);
        var previous = Texts.current();
        String key = "Customer's name";
        try {
            Texts.setCurrent(localizer);
            assertTrue(localizer.getResources("el").isEmpty());
            ResourceTranslationService.save(store, "E", key, "Name");
            assertEquals("Name", localizer.getText(key));
            ResourceTranslationService.save(store, "G", key, "Όνομα");
            assertEquals("Όνομα", localizer.getText(key));
            String sql = "select Id from " + res + " where LanguageId = 'G'";
            String id = store.stringResult(sql);
            assertNotNull(id);
            ResourceTranslationService.save(store, "G", key, "Νέο όνομα");
            assertEquals(id, store.stringResult(sql));
            assertEquals("Νέο όνομα", localizer.getText(key));
            for (String blank : new String[]{"  ", "", null}) {
                ResourceTranslationService.save(store, "G", key, blank);
                assertEquals("Name", localizer.getText(key));
                assertEquals(1, store.int64Result("select count(*) from " + res, -1));
                ResourceTranslationService.save(store, "G", key, "Όνομα");
                assertEquals("Όνομα", localizer.getText(key));
            }
            add("X", key, "Hidden");
            ResourceTranslationService.save(store, "E", "Keep", "Preserved");
            ResourceTranslationService.deleteResourceKey(store, key);
            assertFalse(localizer.getResources("el").containsKey(key));
            assertEquals("Preserved", localizer.getText("Keep"));
            assertEquals(1, store.int64Result("select count(*) from " + res, -1));
        } finally {
            Texts.setCurrent(previous);
        }
    }

    //  ● Recovery
    /** Inserts a fallback on another connection and counts the editor's reads and updates. */
    private void checkCompetingInsert() throws SQLException {
        var other = new SysStrResLocalizer(new SqlStore(info));
        other.getResources("en");
        var started = new AtomicBoolean();
        var winner = new ArrayList<String>();
        var statements = new ArrayList<String>();
        boolean sqlite = info.dbServerType() == DbServerType.Sqlite;
        String trigger = sqlite ? "select id from" : "insert into";
        SqlStore.captureSqlStatements(() -> {
            ResourceTranslationService.save(store, "E", "Race", "Explicit");
            return null;
        }, sql -> {
            String statement = sql.stripLeading().toLowerCase(Locale.ROOT);
            statements.add(statement);
            if (statement.startsWith(trigger) && started.compareAndSet(false, true)) {
                winner.add(other.getText("E", "Race", "Fallback"));
            }
        });
        assertEquals(List.of("Fallback"), winner);
        assertEquals(sqlite ? 1 : 2, statements.stream().filter(s -> s.startsWith("select id from")).count());
        assertEquals(1, statements.stream().filter(s -> s.startsWith("update ")).count());
        assertEquals("Explicit", new SysStrResLocalizer(store).getResources("en").get("Race"));
        assertEquals(1, store.int64Result("select count(*) from " + res + " where ResKey = 'Race'", -1));
    }
    /** Only resolved duplicates suppress error logging. Failed saves leave the current cache intact. */
    private void checkRecovery() throws SQLException {
        var previous = Sys.logExceptionProc();
        var current = Texts.current();
        boolean logging = Db.settings().logSqlStatements();
        var errors = new ArrayList<Throwable>();
        try {
            Sys.setLogExceptionProc(errors::add);
            Db.settings().setLogSqlStatements(true);
            checkCompetingInsert();
            assertTrue(errors.isEmpty(), errors::toString);
            store.execSql("create unique index " + prefix + "U on " + res + " (ResKey)");
            var localizer = new SysStrResLocalizer(store);
            Texts.setCurrent(localizer);
            assertEquals("Explicit", localizer.getResources("en").get("Race"));
            add("E", "External", "External");
            var duplicate = assertThrows(TripousSqlException.class,
                    () -> ResourceTranslationService.save(store, "G", "Race", "Other"));
            assertTrue(info.getSqlProvider().isUniqueConstraintViolation(duplicate));
            assertEquals(1, errors.size());
            assertSame(duplicate, errors.getFirst());
            assertFalse(localizer.getResources("en").containsKey("External"));
            var failure = assertThrows(TripousSqlException.class,
                    () -> ResourceTranslationService.save(store, "Missing", "Fail", "Error"));
            assertFalse(info.getSqlProvider().isUniqueConstraintViolation(failure));
            assertEquals(2, errors.size());
            assertSame(failure, errors.getLast());
            assertFalse(localizer.getResources("en").containsKey("External"));
        } finally {
            Texts.setCurrent(current);
            Db.settings().setLogSqlStatements(logging);
            Sys.setLogExceptionProc(previous);
        }
    }

    //  ● Tests
    /** Rejects incomplete identifiers before executing any database operation. */
    @Test
    void rejectsBlankIdentifiers() {
        var store = new SqlStore(info);
        for (String blank : new String[]{null, "", "  "}) {
            assertThrows(IllegalArgumentException.class, () -> ResourceTranslationService.save(store, blank, "Key", "V"));
            assertThrows(IllegalArgumentException.class, () -> ResourceTranslationService.save(store, "E", blank, null));
            assertThrows(IllegalArgumentException.class, () -> ResourceTranslationService.deleteResourceKey(store, blank));
        }
    }
    /** Exercises the editor lifecycle with each JDBC provider. */
    @ParameterizedTest
    @EnumSource(DbServerType.class)
    void editsResources(DbServerType type, @TempDir Path directory) throws Exception {
        withResources(type, directory, () -> {
            checkProjection();
            checkEditing();
            checkRecovery();
        });
    }
}
