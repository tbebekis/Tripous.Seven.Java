/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import tripous.ExecTime;

import java.nio.file.Path;
import java.sql.SQLException;
import java.time.YearMonth;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/** Verifies transactional business codes on the local module and each supported database. */
class CodeProviderCommitTest {
    private final String suffix = UUID.randomUUID().toString().replace("-", "").substring(0, 12).toUpperCase(Locale.ROOT);
    private final String series = "TPS" + suffix;
    private final String items = "TPI" + suffix;
    private final String previousTable = DbConfig.sysNumberSeriesTableName();
    private final DbConnectionInfo info = new DbConnectionInfo();
    private final ModuleDef definition = new ModuleDef();
    private CodeProviderDef provider;
    private SqlStore store;

    //  ● Fixtures
    /** Defines a private registry entry, connection and versioned item. */
    @BeforeEach
    void prepare(@TempDir Path directory) {
        info.setName("Codes" + suffix);
        info.setConnectionString("Database=" + directory.resolve("codes.db"));
        provider = DataRegistry.addCodeProvider("P" + suffix);
        definition.setName("Orders");
        definition.setConnectionName(info.name());
        definition.setCodeProvider(provider.name());
        definition.setRowVersionFieldName("Stamp");
        definition.table().setName(items);
        definition.table().addStringId();
        definition.table().addString("Caption", 40);
        definition.table().addString("Stamp", 36);
        DbConfig.setSysNumberSeriesTableName(series);
    }
    /** Restores the system table setting and releases local registrations. */
    @AfterEach
    void restore() {
        DbConfig.setSysNumberSeriesTableName(previousTable);
        DataRegistry.codeProviders().remove(provider);
        Db.connections().remove(info.name());
        DbSchemas.remove(info.name());
    }
    /** Creates the isolated series with a unique lookup key. */
    private void createSeries() throws SQLException {
        Db.connections().add(info);
        store = new SqlStore(info);
        store.createTable("create table " + series + " (Code @NVARCHAR(40) primary key, Pattern @NVARCHAR(64) not null,"
                + " ResetPeriodId integer not null, NextNumber integer not null, LastResetValue @NVARCHAR(16),"
                + " IsActive integer not null)");
        try {
            store.execSql("insert into " + series + " values (:Code, 'C-{XXXX}', 0, 1, null, 1)",
                    new SqlParams().add("Code", provider.name()));
        } catch (SQLException ex) {
            try {
                store.execSql("drop table " + series);
            } catch (SQLException cleanup) {
                ex.addSuppressed(cleanup);
            }
            throw ex;
        }
    }
    /** Creates the main table with a required caption to force a failure after reservation. */
    private void createItems(String field) throws SQLException {
        definition.table().addString(field, 40);
        definition.setCodeFieldName(field);
        store.createTable("create table " + items + " (Id @NVARCHAR(40) primary key, Caption @NVARCHAR(40) not null,"
                + " Stamp @NVARCHAR(36) not null, " + field + " @NVARCHAR(40) unique)");
    }
    /** Reads the counter outside the posting transaction. */
    private int nextNumber() throws SQLException {
        return store.integerResult("select NextNumber from " + series + " where Code=:Code", -1,
                new SqlParams().add("Code", provider.name()));
    }

    //  ● Local series and extension points
    /** Exercises the default field and the actual system schema, including the default active flag. */
    @Test
    void usesSystemSeriesAndDefaultField() throws SQLException {
        DbConfig.setSysNumberSeriesTableName(previousTable);
        Db.connections().add(info);
        store = new SqlStore(info);
        SystemSchema.register(info.name()).execute();
        store.execSql("insert into " + previousTable + " (Id, Code, Name, Pattern) values ('1',:Code,'Orders','C-{XXXX}')",
                new SqlParams().add("Code", provider.name()));
        createItems("Code");
        definition.setCodeFieldName(null);
        try (var module = definition.create()) {
            module.insert();
            module.currentRow().set("Caption", "Default");
            assertNull(module.currentRow().get("Code"));
            module.commit(true);
            assertEquals("C-0001", module.currentRow().get("Code"));
            assertEquals(2, store.integerResult("select NextNumber from " + previousTable, -1));
        }
    }
    /** A skipped series cannot silently leave a required code empty. */
    @Test
    void requiresCodeWhenGenerationIsSkipped() throws SQLException {
        createSeries();
        createItems("Code");
        definition.table().getField("Code").addFlags(FieldFlags.Required);
        try (var module = new DataModule() {
            //  ● Code providers
            /** Suppresses automatic numbering for this module. */
            @Override
            protected CodeProviderDef getCodeProviderDef() {
                return null;
            }
        }) {
            module.initialize(definition);
            module.insert();
            module.currentRow().set("Caption", "Draft");
            assertThrows(TripousBusinessException.class, () -> module.commit(false));
            assertEquals(0, store.integerResult("select count(*) from " + items, -1));
            module.currentRow().set("Code", "Manual");
            module.commit(false);
            module.currentRow().set("Code", "");
            assertThrows(TripousBusinessException.class, () -> module.commit(false));
        }
    }
    /** An override can choose another registered series and customize its formatted value. */
    @Test
    void selectsAnotherSeriesOrSkipsGeneration() throws SQLException {
        createSeries();
        createItems("Code");
        var other = DataRegistry.addCodeProvider("Alt" + suffix);
        try (var module = new DataModule() {
            //  ● Code providers
            /** Leaves drafts unnumbered. */
            @Override
            protected CodeProviderDef getCodeProviderDef() {
                return "Draft".equals(currentRow().get("Caption")) ? null : other;
            }
            /** Decorates the locked value without changing the reservation protocol. */
            @Override
            protected String getNextCodeLocked(SqlTransactionContext transaction, CodeProviderDef selected)
                    throws SQLException {
                assertSame(other, selected);
                return "ALT-" + super.getNextCodeLocked(transaction, selected);
            }
        }) {
            store.execSql("insert into " + series + " values (:Code, '{XXX}', 0, 7, 'keep', 1)",
                    new SqlParams().add("Code", other.name()));
            module.initialize(definition);
            module.insert();
            module.currentRow().set("Caption", "Draft");
            module.commit(true);
            assertNull(module.currentRow().get("Code"));
            module.insert();
            module.currentRow().set("Caption", "Final");
            module.commit(true);
            assertEquals("ALT-007", module.currentRow().get("Code"));
            assertEquals(1, nextNumber());
            var alternate = store.selectResults("select * from " + series + " where Code=:Code",
                    new SqlParams().add("Code", other.name()));
            assertEquals(8, ((Number) alternate.get("NextNumber")).intValue());
            assertEquals("keep", alternate.get("LastResetValue"));
        } finally {
            DataRegistry.codeProviders().remove(other);
        }
    }
    /** Missing series, invalid period and overflow all fail without posting a row. */
    @Test
    void rejectsUnusableSeries() throws SQLException {
        createSeries();
        createItems("Code");
        try (var module = definition.create()) {
            module.insert();
            module.currentRow().set("Caption", "Invalid");
            store.execSql("update " + series + " set Pattern='{XXXXXXXXXX}', NextNumber=2147483647");
            assertThrows(ArithmeticException.class, () -> module.commit(false));
            assertEquals(Integer.MAX_VALUE, nextNumber());
            store.execSql("update " + series + " set ResetPeriodId=99");
            assertThrows(IllegalArgumentException.class, () -> module.commit(false));
            store.execSql("delete from " + series);
            var missing = assertThrows(IllegalStateException.class, () -> module.commit(false));
            assertTrue(missing.getMessage().contains("not found"));
            assertNull(module.currentRow().get("Code"));
            assertEquals(0, store.integerResult("select count(*) from " + items, -1));
        }
    }

    //  ● Transaction boundaries
    /** Observers see generated values before posting and restored values after rollback. */
    @Test
    void resolvesCodeBeforeNotifyingTransactionHooks() throws SQLException {
        createSeries();
        createItems("Code");
        var error = new SQLException("Post failed");
        try (var module = new DataModule() {
            private boolean restored;

            //  ● Transaction events
            /** Fails the first post, then fails after the retry has already committed. */
            @Override
            protected void tableSetTransactionStageCommit(TransactionEventArgs args) throws SQLException {
                if (args.stage() == TransactionStage.Post && args.execTime() == ExecTime.Before) {
                    assertEquals("C-0001", currentRow().get("Code"));
                    if (!restored) {
                        throw error;
                    }
                }
                if (args.stage() == TransactionStage.Rollback && args.execTime() == ExecTime.After) {
                    assertNull(currentRow().get("Code"));
                    restored = true;
                }
                if (args.stage() == TransactionStage.Commit && args.execTime() == ExecTime.After) {
                    throw error;
                }
            }
        }) {
            module.initialize(definition);
            module.insert();
            module.currentRow().set("Caption", "Order");
            assertSame(error, assertThrows(SQLException.class, () -> module.commit(false)));
            assertTrue(module.restored);
            assertEquals(1, nextNumber());
            assertSame(error, assertThrows(SQLException.class, () -> module.commit(false)));
            assertEquals(TableSetResultStatus.AfterCommitFailed, module.lastTableSetResult().status());
            assertEquals("C-0001", module.currentRow().get("Code"));
            assertEquals(2, nextNumber());
            module.currentRow().set("Caption", "Updated");
            assertSame(error, assertThrows(SQLException.class, () -> module.commit(false)));
            assertEquals(TableSetResultStatus.AfterCommitFailed, module.lastTableSetResult().status());
            assertEquals(2, nextNumber());
        }
    }
    /** Simulates a missing completion notification without leaving a live database transaction. */
    @Test
    void blocksUnconfirmedReservationUntilRowIsReplaced() throws SQLException {
        createSeries();
        createItems("Code");
        try (var module = definition.create()) {
            module.insert();
            module.currentRow().set("Caption", "Original");
            try (var transaction = store.beginTransactionContext()) {
                module.assignCodeValue(transaction);
                transaction.rollback();
            }
            assertEquals("C-0001", module.currentRow().get("Code"));
            var error = assertThrows(IllegalStateException.class, () -> module.commit(false));
            assertTrue(error.getMessage().contains("unknown"));
            assertEquals(1, nextNumber());
            assertEquals(0, store.integerResult("select count(*) from " + items, -1));
            module.cancel();
            module.insert();
            module.currentRow().set("Caption", "Replacement");
            module.commit(true);
            assertEquals("C-0001", module.currentRow().get("Code"));
            assertEquals(2, nextNumber());
        }
    }

    //  ● Provider integration
    /** Checks rollback, manual codes, reset markers, inactive series and competing sessions. */
    @ParameterizedTest
    @EnumSource(DbServerType.class)
    void reservesCodes(DbServerType type) throws Exception {
        if (type != DbServerType.Sqlite) {
            String key = "TRIPOUS_TEST_" + type.name().toUpperCase(Locale.ROOT) + "_MODULE_CONNECTION_STRING";
            String source = System.getenv(key);
            assumeTrue(source != null && !source.isBlank(), key + " is not configured.");
            info.setDbServerType(type);
            info.setConnectionString(source);
        }
        createSeries();
        try {
            createItems("OrderNumber");
            try {
                checkRollbackAndRetry();
                checkCompetingWriters();
                checkReset();
            } finally {
                store.execSql("drop table " + items);
            }
        } finally {
            store.execSql("drop table " + series);
        }
    }
    /** A failed insert restores whitespace and version, and a manual code consumes no number. */
    private void checkRollbackAndRetry() throws SQLException {
        try (var module = definition.create()) {
            module.insert();
            var row = module.currentRow();
            row.set("OrderNumber", "  ");
            assertThrows(SQLException.class, () -> module.commit(false));
            assertEquals(TableSetResultStatus.CommitFailed, module.lastTableSetResult().status());
            assertEquals("  ", row.get("OrderNumber"));
            assertNull(row.get("Stamp"));
            assertEquals(1, nextNumber());
            row.set("Caption", "Corrected");
            module.commit(true);
            assertEquals("C-0001", module.currentRow().get("OrderNumber"));
            assertNotNull(module.currentRow().get("Stamp"));
            assertEquals(2, nextNumber());
            module.currentRow().set("OrderNumber", null);
            module.commit(false);
            assertEquals(2, nextNumber());
            module.insert();
            module.currentRow().set("Caption", "Manual");
            module.currentRow().set("OrderNumber", "Manual");
            module.commit(true);
            assertEquals("Manual", module.currentRow().get("OrderNumber"));
            assertEquals(2, nextNumber());
            store.execSql("update " + series + " set IsActive=0");
            module.insert();
            module.currentRow().set("Caption", "Inactive");
            var error = assertThrows(IllegalStateException.class, () -> module.commit(false));
            assertTrue(error.getMessage().contains("inactive"));
            assertNull(module.currentRow().get("OrderNumber"));
            assertEquals(2, nextNumber());
            store.execSql("update " + series + " set IsActive=-1");
        }
    }
    /** Two separate modules start their transactions together and must persist consecutive values. */
    private void checkCompetingWriters() throws Exception {
        var ready = new CountDownLatch(2);
        try (var first = definition.create(); var second = definition.create();
                var executor = Executors.newFixedThreadPool(2)) {
            for (var module : new DataModule[]{first, second}) {
                module.insert();
                module.currentRow().set("Caption", "Concurrent");
                module.tableSet.addTransactionStageCommitListener(args -> {
                    if (args.stage() == TransactionStage.Start && args.execTime() == ExecTime.After) {
                        ready.countDown();
                        try {
                            if (!ready.await(10, TimeUnit.SECONDS)) {
                                throw new SQLException("The second transaction did not start.");
                            }
                        } catch (InterruptedException ex) {
                            Thread.currentThread().interrupt();
                            throw new SQLException(ex);
                        }
                    }
                });
            }
            var a = executor.submit(() -> trySave(first));
            var b = executor.submit(() -> trySave(second));
            boolean savedFirst = a.get(30, TimeUnit.SECONDS);
            boolean savedSecond = b.get(30, TimeUnit.SECONDS);
            assertTrue(savedFirst || savedSecond);
            if (!savedFirst || !savedSecond) {
                (savedFirst ? second : first).commit(false);
            }
            assertEquals(Set.of("C-0002", "C-0003"),
                    Set.of(first.currentRow().get("OrderNumber"), second.currentRow().get("OrderNumber")));
        }
        assertEquals(4, nextNumber());
        assertEquals(2, store.integerResult("select count(*) from " + items
                + " where OrderNumber in ('C-0002','C-0003')", -1));
    }
    /** Defers a SQLite busy retry until both original transactions have finished. */
    private boolean trySave(DataModule module) throws SQLException {
        try {
            module.commit(false);
        } catch (SQLException ex) {
            if (info.dbServerType() != DbServerType.Sqlite || ex.getErrorCode() != 5
                    || module.lastTableSetResult().status() != TableSetResultStatus.CommitFailed) {
                throw ex;
            }
            assertNull(module.currentRow().get("OrderNumber"));
            return false;
        }
        return true;
    }
    /** A reset rolls back with its marker, then starts at one and advances within the month. */
    private void checkReset() throws SQLException {
        String month = YearMonth.now().toString();
        store.execSql("update " + series + " set Pattern='M-{YYYY}-{MM}-{XXXX}', ResetPeriodId=4,"
                + " NextNumber=9, LastResetValue='2000-01'");
        try (var module = definition.create()) {
            module.insert();
            assertThrows(SQLException.class, () -> module.commit(false));
            assertEquals(9, nextNumber());
            assertEquals("2000-01", store.stringResult("select LastResetValue from " + series));
            module.currentRow().set("Caption", "Reset");
            module.commit(true);
            assertEquals("M-" + month + "-0001", module.currentRow().get("OrderNumber"));
            assertEquals(month, store.stringResult("select LastResetValue from " + series));
            module.insert();
            module.currentRow().set("Caption", "Same month");
            module.commit(false);
            assertEquals("M-" + month + "-0002", module.currentRow().get("OrderNumber"));
            assertEquals(3, nextNumber());
        }
    }
}
