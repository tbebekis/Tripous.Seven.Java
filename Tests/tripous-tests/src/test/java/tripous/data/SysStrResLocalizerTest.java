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
import tripous.TripousRuntimeException;

import java.nio.file.Path;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Locale;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises language selection and cache recovery against private system tables. */
class SysStrResLocalizerTest extends ResourceTestFixture {
    //  ● Cache and recovery
    /** Lets another connection commit before the insert, or before the existence read on deferred SQLite. */
    private void checkRace() throws SQLException {
        var first = new SysStrResLocalizer(store);
        var second = new SysStrResLocalizer(new SqlStore(info));
        assertTrue(first.getResources("en").isEmpty());
        assertTrue(second.getResources("en").isEmpty());
        var previous = Sys.logExceptionProc();
        boolean logging = Db.settings().logSqlStatements();
        var errors = new ArrayList<Throwable>();
        var winner = new ArrayList<String>();
        var started = new java.util.concurrent.atomic.AtomicBoolean();
        try {
            Sys.setLogExceptionProc(errors::add);
            Db.settings().setLogSqlStatements(true);
            boolean sqlite = info.dbServerType() == DbServerType.Sqlite;
            String trigger = sqlite ? "select resvalue from" : "insert into";
            var reads = new ArrayList<String>();
            String text = SqlStore.captureSqlStatements(() -> first.getText("E", "Hello", "First"), sql -> {
                String statement = sql.stripLeading().toLowerCase(Locale.ROOT);
                if (statement.startsWith("select resvalue from")) {
                    reads.add(statement);
                }
                if (statement.startsWith(trigger) && started.compareAndSet(false, true)) {
                    winner.add(second.getText("E", "Hello", "Second"));
                }
            });
            assertEquals(1, winner.size());
            assertEquals("Second", winner.getFirst());
            assertEquals("Second", text);
            assertEquals(sqlite ? 2 : 3, reads.size());
            assertTrue(errors.isEmpty(), errors::toString);
            assertEquals(1, store.int64Result("select count(*) from " + res, -1));
            assertEquals(text, first.getResources("en").get("hello"));
            assertEquals(text, second.getResources("en").get("HELLO"));
            assertEquals(text, new SysStrResLocalizer(store).getText("E", "Hello", null));

            store.execSql("create unique index " + prefix + "U on " + res + " (ResKey)");
            try {
                add("G", "GreekOnly", "Greek");
                var failure = assertThrows(TripousRuntimeException.class, () -> first.getText("E", "GreekOnly", "English"));
                var cause = assertInstanceOf(TripousSqlException.class, failure.getCause());
                assertTrue(info.getSqlProvider().isUniqueConstraintViolation(cause));
                assertEquals(1, errors.size());
                assertSame(cause, errors.getFirst());
                assertFalse(first.getResources("en").containsKey("GreekOnly"));
            } finally {
                String suffix = switch (info.dbServerType()) {
                    case MsSql, MySql -> " on " + res;
                    default -> "";
                };
                store.execSql("drop index " + prefix + "U" + suffix);
            }
        } finally {
            Db.settings().setLogSqlStatements(logging);
            Sys.setLogExceptionProc(previous);
        }
    }
    /** Resolves exact, base, default and English cultures and keeps snapshots independent. */
    private void checkLookup() throws Exception {
        add("E", "Save", "Save");
        add("G", "Save", "Αποθήκευση");
        add("C", "Save", "Cyprus");
        add("D", "Save", "Default");
        add("X", "Save", "Inactive");
        add("D", "Hello", "Default hello");
        add("G", "Hello", "   ");
        add("E", "Blank", "   ");
        var culture = new ThreadLocal<String>();
        var localizer = new SysStrResLocalizer(store, culture::get);
        assertTrue(localizer.autoInsertMissingKeys());
        assertEquals("Cyprus", localizer.getResources("EL-cy").get("save"));
        assertEquals("Αποθήκευση", localizer.getResources("el-GR").get("SAVE"));
        assertEquals("Default", localizer.getResources("xx-XX").get("Save"));
        assertEquals("Default", localizer.getResources(null).get("Save"));
        assertEquals("Second", localizer.getResources("el").get("Hello"));
        assertEquals("Second", localizer.getText("g", "hello", null));
        assertEquals("Inactive", localizer.getText("X", "Save", null));
        assertEquals("Fallback", localizer.getText("E", "Blank", "Fallback"));
        var copy = localizer.getResources("en");
        assertFalse(copy.containsKey("Blank"));
        copy.clear();
        assertEquals("Save", localizer.getText("e", "save", null));
        try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
            var greek = pool.submit(() -> {
                culture.set("el");
                return localizer.getText("Save");
            });
            var english = pool.submit(() -> {
                culture.set("en-US");
                return localizer.getText("Save");
            });
            assertEquals("Αποθήκευση", greek.get(10, TimeUnit.SECONDS));
            assertEquals("Save", english.get(10, TimeUnit.SECONDS));
        }
        localizer.setAutoInsertMissingKeys(false);
        assertEquals("Fallback", localizer.getText("Unknown", "Fallback"));
        assertEquals("Unknown", localizer.getText("Unknown"));
        assertFalse(localizer.getResources("en").containsKey("Unknown"));
        localizer.setAutoInsertMissingKeys(true);
        var previous = Texts.current();
        try {
            Texts.setCurrent(localizer);
            assertEquals("Customer VAT Number", Texts.L("CustomerVATNumber"));
        } finally {
            Texts.setCurrent(previous);
        }
        assertEquals("Customer VAT Number", new SysStrResLocalizer(store).getResources("en").get("CustomerVATNumber"));
        store.execSql("update " + lang + " set IsActive = 0 where Id = 'D'");
        assertEquals("Default", localizer.getText("Save"));
        localizer.markDirty();
        assertEquals("Save", localizer.getText("Save"));
        store.execSql("update " + lang + " set IsActive = 0 where Id = 'E'");
        localizer.markDirty();
        assertEquals("Missing", localizer.getText("Missing"));
        assertEquals(0, store.int64Result("select count(*) from " + res + " where ResKey = 'Missing'", -1));
    }

    //  ● Tests
    /** Verifies lazy loading, blank keys, name validation and retry after a failed load. */
    @Test
    void retriesLoad(@TempDir Path directory) throws SQLException {
        connect(DbServerType.Sqlite, directory);
        var localizer = new SysStrResLocalizer(store);
        DbConfig.setSysLangTableName("Bad Name");
        assertThrows(IllegalArgumentException.class, () -> new SysStrResLocalizer(store));
        assertNull(localizer.getText(" "));
        assertEquals("Fallback", localizer.getText("E", null, "Fallback"));
        var error = assertThrows(TripousRuntimeException.class, () -> localizer.getResources("el"));
        assertInstanceOf(TripousSqlException.class, error.getCause());
        DbConfig.setSysLangTableName(lang);
        store.createTable(SystemSchemaVersion1.createLanguageTable().getDefText());
        store.createTable(SystemSchemaVersion1.createResourcesTable(lang).getDefText());
        assertTrue(localizer.getResources("el").isEmpty());
    }
    /** Runs the same resource and cache scenarios with each JDBC provider. */
    @ParameterizedTest
    @EnumSource(DbServerType.class)
    void resolvesResources(DbServerType type, @TempDir Path directory) throws Exception {
        withResources(type, directory, () -> {
            checkRace();
            checkLookup();
        });
    }
}
