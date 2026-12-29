/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package minierp.lib;

import java.math.BigDecimal;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.ZoneOffset;

import minierp.common.TradeType;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import tripous.Sys;
import tripous.data.*;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises journal registration, draft calculations and posting against SQLite. */
class JournalEntryDataModuleTest extends RegistryVersion2Fixture {
    private static String previousUserTable;

    //  ● Fixture
    /** Exercises all four audit joins with a custom system table. */
    @BeforeAll
    static void configureAuditTable() {
        previousUserTable = DbConfig.sysAppUserTableName();
        DbConfig.setSysAppUserTableName("AUDIT_USERS_TEST");
    }
    /** Restores the application setting for other fixtures. */
    @AfterAll
    static void restoreAuditTable() {
        DbConfig.setSysAppUserTableName(previousUserTable);
    }

    //  ● Drafts
    /** Creates the registered module with a signed-in user. */
    private JournalEntryDataModule journal() throws SQLException {
        return assertInstanceOf(JournalEntryDataModule.class, DataRegistry.modules().get("JournalEntry").create(context));
    }
    /** Adds a line without specifying a display order. */
    private DataRow line(JournalEntryDataModule module, String account, String debit, String credit) throws SQLException {
        var row = module.getTable("JournalEntryLine").addNewRow();
        row.set("AccountId", store().selectResult("select Id from Account where Code=:Code", null,
                new SqlParams().add("Code", account)));
        row.set("DebitAmount", new BigDecimal(debit));
        row.set("CreditAmount", new BigDecimal(credit));
        return row;
    }
    /** Prepares a balanced draft. */
    private void prepareEntry(JournalEntryDataModule module) throws SQLException {
        module.insert();
        line(module, "10-1000", "100", "0");
        line(module, "10-2000", "0", "100");
    }
    /** Checks a decimal independently of its stored scale. */
    private void checkAmount(DataRow row, String name, String expected) {
        assertEquals(0, new BigDecimal(expected).compareTo(new BigDecimal(row.get(name).toString())), name);
    }

    //  ● Editing
    /** Totals follow additions, edits, removal, and a restored JSON draft. */
    @Test
    void calculatesDraft() throws SQLException {
        try (var module = journal(); var server = journal()) {
            module.insert();
            var row = module.currentRow();
            assertEquals(TradeType.Accounting.value(), row.get("TradeTypeId"));
            assertEquals(LocalDate.now(ZoneOffset.UTC), row.get("EntryDate"));
            var first = line(module, "10-1000", "1.23445", "0");
            checkAmount(row, "TotalDebit", "1.2345");
            var second = line(module, "10-1000", "0.00004", "0");
            checkAmount(row, "TotalDebit", "1.2345");
            second.remove();
            first.set("DebitAmount", BigDecimal.TEN);
            line(module, "10-2000", "0", "10");
            checkAmount(row, "TotalDebit", "10");
            checkAmount(row, "TotalCredit", "10");
            row.set("TotalCredit", BigDecimal.ZERO);
            server.jsonCalculate(new JsonDataModule(module), null, null, null);
            checkAmount(server.currentRow(), "TotalCredit", "10");
            assertEquals(0, store().integerResult("select count(*) from JournalEntry", -1));
        }
    }
    /** Checks number assignment, revalidation, posting audit and list projection. */
    @Test
    void postsManualEntry() throws SQLException {
        var def = DataRegistry.modules().get("JournalEntry");
        assertEquals("JournalEntry", DataRegistry.lookups().get("ModuleName").create().findItem("JournalEntry").value());
        try (var module = journal()) {
            prepareEntry(module);
            var id = module.commit(true);
            assertTrue(module.currentRow().get("Code").toString().startsWith("DRAFT-JE-"));
            store().execSql("update Account set IsActive=0 where Code='10-1000'");
            assertTrue(assertThrows(IllegalStateException.class, module::post).getMessage().contains("posting account"));
            store().execSql("update Account set IsActive=1 where Code='10-1000'");
            var code = module.post();
            assertTrue(code.startsWith("JE-"));
            assertTrue(module.edit(id));
            assertTrue(module.isPosted());
            assertTrue(Sys.toBoolean(module.currentRow().get("IsLocked")));
            assertEquals(context.currentUser().id(), module.currentRow().get("PostedBy"));
            assertEquals(module.currentRow().get("PostedAt"), module.currentRow().get("ModifiedAt"));
            assertThrows(IllegalStateException.class, () -> module.commit(false));
            assertThrows(IllegalStateException.class, () -> module.delete(id));
            var select = def.selectList().getFirst();
            assertEquals(1, module.listSelect(select));
            assertEquals(24, module.getListFilterDefinitions(select).size());
            assertEquals(31, select.columnTypes().size());
            for (var field : select.columnTypes().keySet()) {
                assertNotNull(module.listTable().findColumn(field), field);
            }
            var row = module.listTable().rows().getFirst();
            assertEquals("Accounting", row.get("TradeType"));
            assertEquals("Posted", row.get("TradeStatus"));
            assertEquals("JRN", row.get("DocumentType__Code"));
            assertEquals("tester", row.get("PostedBy"));
        }
    }

    /** Opens generated entries only after posting and resolves the configured audit table. */
    @Test
    void inspectsGeneratedEntry() throws SQLException {
        Object id;
        try (var module = journal()) {
            prepareEntry(module);
            id = module.commit(false);
        }
        store().execSql("""
                update JournalEntry set DocumentTypeId=(select Id from DocumentType where Code='SAL-ORD'),
                    ModifiedBy=CreatedBy, PostedBy=CreatedBy, CancelledBy=CreatedBy
                """);
        try (var module = journal()) {
            assertFalse(module.edit(id));
            store().execSql("update JournalEntry set StatusId=2, IsLocked=1");
            assertTrue(module.edit(id));
            assertTrue(module.isPosted());
            assertThrows(IllegalStateException.class, () -> module.commit(false));
            assertThrows(IllegalStateException.class, () -> module.delete(id));
            var select = DataRegistry.modules().get("JournalEntry").selectList().getFirst();
            assertEquals(1, module.listSelect(select));
            var row = module.listTable().rows().getFirst();
            for (var field : new String[]{"CreatedBy", "ModifiedBy", "PostedBy", "CancelledBy"}) {
                assertEquals("tester", row.get(field), field);
            }
        }
    }
    /** Replaces a saved line, renumbers the remaining rows and preserves explicit currency values. */
    @Test
    void replacesLine() throws SQLException {
        try (var module = journal()) {
            prepareEntry(module);
            module.commit(true);
            var tblLines = module.getTable("JournalEntryLine");
            tblLines.rows().stream().filter(row -> ((BigDecimal) row.get("DebitAmount")).signum() > 0)
                    .findFirst().orElseThrow().remove();
            checkAmount(module.currentRow(), "TotalDebit", "0");
            var replacement = line(module, "10-1000", "100", "0");
            replacement.set("CurrencyId", store().stringResult("select Id from Currency where Code='USD'"));
            replacement.set("ExchangeRate", new BigDecimal("1.25"));
            module.commit(true);
            assertEquals(2, tblLines.rowCount());
            assertEquals(1, store().integerResult("""
                    select count(*) from JournalEntryLine l join Currency c on c.Id=l.CurrencyId
                    where c.Code='USD' and l.ExchangeRate=1.25 and l.DisplayOrder=2
                    """, -1));
            assertEquals(1, store().integerResult("select count(*) from JournalEntryLine where DisplayOrder=1", -1));
        }
    }

    //  ● Validation
    /** Exercises the same validation failures in individual and grouped saves. */
    @Test
    void rejectsInvalidEntries() throws SQLException {
        for (String reason : new String[]{"two lines", "posting account", "positive and equal", "exactly one", "cancelled"}) {
            try (var module = journal()) {
                prepareEntry(module);
                var lines = module.getTable("JournalEntryLine").rows();
                switch (reason) {
                    case "two lines" -> {
                        lines.getLast().remove();
                        lines.getFirst().set("CreditAmount", BigDecimal.valueOf(100));
                    }
                    case "posting account" -> lines.getFirst().set("AccountId",
                            store().stringResult("select Id from Account where Code='10'"));
                    case "positive and equal" -> lines.getLast().set("CreditAmount", BigDecimal.TEN);
                    case "exactly one" -> lines.getFirst().set("CreditAmount", BigDecimal.ONE);
                    case "cancelled" -> module.currentRow().set("IsCancelled", 1);
                }
                var error = assertThrows(IllegalStateException.class, () -> module.commit(false));
                assertTrue(error.getMessage().contains(reason), error.getMessage());
                var result = module.commitBatch(new BatchCommitArgs(null, (args, id) -> false));
                assertEquals(BatchCommitStatus.Failed, result.status());
                assertEquals(error.getMessage(), result.exception().getMessage());
            }
        }
        assertEquals(0, store().integerResult("select count(*) from JournalEntry", -1));
    }
    /** Replaces stale totals and missing defaults on each accepted item. */
    @Test
    void savesBatch() throws SQLException {
        try (var module = journal()) {
            var result = module.commitBatch(new BatchCommitArgs(args -> {
                prepareEntry(module);
                module.currentRow().set("TotalDebit", BigDecimal.ZERO);
                module.currentRow().set("TotalCredit", BigDecimal.ZERO);
                module.getTable("JournalEntryLine").rows().getFirst().set("ExchangeRate", BigDecimal.ZERO);
                return true;
            }, (args, id) -> args.counter() == 0));
            assertEquals(new BatchCommitResult(BatchCommitStatus.Success, 2, 1, null), result);
            assertEquals(2, store().integerResult("select count(*) from JournalEntry where TotalDebit=100 and TotalCredit=100", -1));
            assertEquals(4, store().integerResult("""
                    select count(*) from JournalEntryLine l join Currency c on c.Id=l.CurrencyId
                    where c.Code='EUR' and l.ExchangeRate=1 and l.DisplayOrder in (1,2)
                    """, -1));
        }
    }
}
