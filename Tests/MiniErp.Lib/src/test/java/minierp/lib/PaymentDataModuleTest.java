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
import java.util.List;

import minierp.common.TradeStatus;
import minierp.common.TradeType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tripous.UserContext;
import tripous.data.*;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises receipt and supplier payment drafts and posting against the populated SQLite schema. */
class PaymentDataModuleTest extends RegistryVersion2Fixture {
    private String partner;
    private String euro;
    private String bank;

    //  ● Fixture
    /** Selects the sample company. */
    @BeforeEach
    void preparePayments() throws SQLException {
        var account = store().selectResults("select * from CompanyBankAccount where Code='MAIN-EUR'");
        context = new UserContext(context.currentUser(), account.get("CompanyId").toString());
        bank = account.get("Id").toString();
        euro = account.get("CurrencyId").toString();
        partner = store().stringResult("select PersonId from Trade");
    }
    /** Opens the requested type through the registered class. */
    private PaymentDataModule payment(String name) throws SQLException {
        return assertInstanceOf(PaymentDataModule.class, DataRegistry.modules().get(name).create(context));
    }
    /** Adds a sales or purchasing movement for the sample partner. */
    private void invoice(String id, int kind, int direction) throws SQLException {
        store().execSql("""
                insert into FinanceMovement (Id, TradeTypeId, DocumentTypeId, DocumentCode, PersonId,
                    CurrencyId, MovementDate, DocumentDate, Direction, Amount, SourceModule, SourceTable,
                    SourceId, CreatedAt, CreatedBy)
                select :Id, :Kind, DocumentTypeId, :Id, PersonId, CurrencyId, TradeDate,
                    TradeDate, :Direction, 100, 'Invoice', 'Trade', Id, CreatedAt, CreatedBy from Trade
                """, new SqlParams().add("Id", id).add("Kind", kind).add("Direction", direction));
    }
    /** Starts a payment with an amount that can differ from its lines until save. */
    private void draft(PaymentDataModule module) throws SQLException {
        module.insert();
        module.currentRow().set("PersonId", partner);
        module.currentRow().set("Amount", new BigDecimal("90"));
    }
    /** Adds an invoice allocation. */
    private DataRow settle(PaymentDataModule module, String movement, String amount) {
        var line = module.getTable("PaymentSettlement").addNewRow();
        line.set("FinanceMovementId", movement);
        line.set("Amount", new BigDecimal(amount));
        return line;
    }
    /** Compares a decimal without depending on the provider scale. */
    private void checkAmount(DataRow row, String name, String expected) {
        assertEquals(0, new BigDecimal(expected).compareTo(new BigDecimal(row.get(name).toString())), name);
    }

    //  ● Registration and defaults
    /** Checks all four list definitions, partner selectors, draft types and settlement permissions. */
    @Test
    void descriptors() throws SQLException {
        var names = List.of("CustomerReceipt", "CustomerReceiptCancellation", "SupplierPayment", "SupplierPaymentCancellation");
        var codes = List.of("CUS-REC", "CUS-REC-CANCEL", "SUP-PAY", "SUP-PAY-CANCEL");
        for (int i = 0; i < names.size(); i++) {
            var def = DataRegistry.modules().get(names.get(i));
            var select = def.selectList().getFirst();
            assertEquals(i < 2 ? "Customer" : "Supplier", def.table().getField("PersonId").locator());
            assertEquals("PaymentSettlementFinanceMovement", def.table().details().get("PaymentSettlement")
                    .getField("FinanceMovementId").locator());
            try (var module = payment(names.get(i))) {
                assertEquals(0, module.listSelect(select));
                assertEquals(48, select.columnTypes().size());
                assertEquals(12, module.getListFilterDefinitions(select).size());
                module.insert();
                var row = module.currentRow();
                assertEquals(TradeType.Financial.value(), row.get("TradeTypeId"));
                assertEquals(i < 2 ? TradeType.Sales.value() : TradeType.Purchases.value(), row.get("PartnerTradeTypeId"));
                assertEquals(store().selectResult("select Id from DocumentType where Code=:Code", null,
                        new SqlParams().add("Code", codes.get(i))), row.get("DocumentTypeId"));
                assertEquals(bank, row.get("CompanyBankAccountId"));
                assertEquals(euro, row.get("CurrencyId"));
                assertEquals(LocalDate.now(), row.get("PaymentDate"));
                assertEquals(store().stringResult("select Id from PaymentMethod where Code='42'"), row.get("PaymentMethodId"));
                var tblLines = module.getTable("PaymentSettlement");
                assertFalse(module.canAddDetailLine(tblLines));
                row.set("PersonId", partner);
                assertEquals(i % 2 == 0, module.canAddDetailLine(tblLines));
                row.set("CurrencyId", null);
                assertFalse(module.canAddDetailLine(tblLines));
            }
        }
    }
    /** Exercises configured preferences, currency restriction and fallback to cash. */
    @Test
    void defaults() throws SQLException {
        var method = store().stringResult("select Id from PaymentMethod where Code='10'");
        var usd = store().stringResult("select Id from Currency where Code='USD'");
        store().execSql("""
                insert into CompanyBankAccount (Id, CompanyId, Code, Name, BankName, Iban, CurrencyId, IsDefault, IsActive)
                select 'bank2', CompanyId, 'USD2', 'Second', 'Test Bank', 'TEST2', :Currency, 0, 1 from CompanyBankAccount where Code='MAIN-EUR'
                """, new SqlParams().add("Currency", usd));
        Config.setValue(AppSettings.DefaultFinancePaymentMethod, method, ConfigScope.System, context, store());
        Config.setValue(AppSettings.DefaultFinanceBankAccount, "bank2", ConfigScope.System, context, store());
        try (var module = payment("CustomerReceipt")) {
            draft(module);
            assertEquals(method, module.currentRow().get("PaymentMethodId"));
            assertEquals("bank2", module.currentRow().get("CompanyBankAccountId"));
            assertEquals(usd, module.currentRow().get("CurrencyId"));
            assertEquals(bank, module.findDefaultBankAccount(euro).get("Id"));
        }
        store().execSql("update CompanyBankAccount set IsActive=0");
        try (var module = payment("CustomerReceipt")) {
            draft(module);
            assertEquals(euro, module.currentRow().get("CurrencyId"));
            assertThrows(IllegalStateException.class, () -> module.commit(false));
            module.currentRow().set("CashAccountId", store().stringResult("select Id from CashAccount"));
            module.commit(true);
            checkAmount(module.currentRow(), "UnappliedAmount", "90");
            assertTrue(module.post().startsWith("CREC-"));
        }
    }

    //  ● Settlements
    /** Totals follow edits, removed lines and JSON replay without overwriting the entered amount. */
    @Test
    void totals() throws SQLException {
        invoice("sale", 1, 1);
        try (var module = payment("CustomerReceipt"); var server = payment("CustomerReceipt")) {
            draft(module);
            var line = settle(module, "sale", "25.12345");
            checkAmount(module.currentRow(), "SettledAmount", "25.1235");
            checkAmount(module.currentRow(), "UnappliedAmount", "64.8765");
            line.set("Amount", BigDecimal.TEN);
            module.currentRow().set("Amount", new BigDecimal("50"));
            checkAmount(module.currentRow(), "UnappliedAmount", "40");
            module.currentRow().set("SettledAmount", BigDecimal.ZERO);
            server.jsonCalculate(new JsonDataModule(module), null, null, null);
            checkAmount(server.currentRow(), "SettledAmount", "10");
            checkAmount(server.currentRow(), "Amount", "50");
            line.remove();
            checkAmount(module.currentRow(), "UnappliedAmount", "50");
        }
    }
    /** Persists both invoice directions and restricts each list to its document type. */
    @Test
    void savesSettlements() throws SQLException {
        invoice("sale", 1, 1);
        invoice("purchase", 2, -1);
        for (var name : List.of("CustomerReceipt", "SupplierPayment")) {
            try (var module = payment(name)) {
                draft(module);
                String movement = name.equals("CustomerReceipt") ? "sale" : "purchase";
                settle(module, movement, "25");
                module.commit(true);
                checkAmount(module.currentRow(), "Amount", "25");
                checkAmount(module.currentRow(), "SettledAmount", "25");
                checkAmount(module.currentRow(), "UnappliedAmount", "0");
                var line = module.getTable("PaymentSettlement").rows().getFirst();
                assertEquals(1, line.get("DisplayOrder"));
                assertEquals(movement, line.get("FinanceMovement__DocumentCode"));
                var select = module.moduleDef().selectList().getFirst();
                assertEquals(1, module.listSelect(select));
                for (String column : select.columnTypes().keySet()) {
                    assertNotNull(module.listTable().findColumn(column), column);
                }
            }
        }
    }
    /** Rejects mismatched and reversed invoice movements even when the locator is bypassed. */
    @Test
    void rejectsInvalidSettlements() throws SQLException {
        invoice("sale", 1, 1);
        invoice("purchase", 2, -1);
        invoice("wrong", 1, -1);
        invoice("another", 1, 1);
        invoice("reversed", 1, 1);
        store().execSql("update FinanceMovement set CancellationMovementId='sale' where Id='reversed'");
        try (var module = payment("CustomerReceipt")) {
            draft(module);
            var row = module.currentRow();
            var line = settle(module, "sale", "25");
            for (String id : List.of("wrong", "purchase", "reversed", "missing")) {
                line.set("FinanceMovementId", id);
                assertTrue(assertThrows(IllegalStateException.class, () -> module.commit(false))
                        .getMessage().contains("open invoice movement"));
            }
            line.set("FinanceMovementId", "sale");
            row.set("CurrencyId", store().stringResult("select Id from Currency where Code='USD'"));
            assertThrows(IllegalStateException.class, () -> module.commit(false));
            row.set("CurrencyId", euro);
            row.set("PersonId", "another");
            assertThrows(IllegalStateException.class, () -> module.commit(false));
            row.set("PersonId", partner);
            row.set("CashAccountId", store().stringResult("select Id from CashAccount"));
            assertThrows(IllegalStateException.class, () -> module.commit(false));
            row.set("CashAccountId", null);
            row.set("ExchangeRate", BigDecimal.ZERO);
            assertThrows(IllegalStateException.class, () -> module.commit(false));
            row.set("ExchangeRate", BigDecimal.ONE);
            settle(module, "another", "0");
            assertTrue(assertThrows(IllegalStateException.class, () -> module.commit(false))
                    .getMessage().contains("open amount"));
        }
        assertEquals(0, store().integerResult("select count(*) from Payment", -1));
    }
    /** Cancellation modules reject settlement rows entered outside the UI. */
    @Test
    void rejectsCancellationLines() throws SQLException {
        try (var module = payment("CustomerReceiptCancellation")) {
            draft(module);
            settle(module, "sale", "10");
            assertTrue(assertThrows(IllegalStateException.class, () -> module.commit(false))
                    .getMessage().contains("cannot have settlement lines"));
        }
    }
    /** Numbers multiple lines and recalculates the draft after removing a stored settlement. */
    @Test
    void editsSettlements() throws SQLException {
        invoice("first", 1, 1);
        invoice("second", 1, 1);
        try (var module = payment("CustomerReceipt")) {
            draft(module);
            settle(module, "first", "15");
            settle(module, "second", "25");
            module.commit(true);
            checkAmount(module.currentRow(), "Amount", "40");
            var tblLines = module.getTable("PaymentSettlement");
            tblLines.rows().stream().filter(row -> row.get("DisplayOrder").equals(1)).findFirst().orElseThrow().remove();
            checkAmount(module.currentRow(), "SettledAmount", "25");
            checkAmount(module.currentRow(), "UnappliedAmount", "15");
            module.commit(true);
            checkAmount(module.currentRow(), "Amount", "25");
            assertEquals(1, tblLines.rowCount());
            assertEquals(1, tblLines.rows().getFirst().get("DisplayOrder"));
        }
    }
    /** Enforces the remaining amount and excludes draft, cancelled and explicitly excluded payments. */
    @Test
    void openAmount() throws SQLException {
        invoice("sale", 1, 1);
        Object id;
        var movement = store().selectResults("select * from FinanceMovement where Id='sale'");
        try (var module = payment("CustomerReceipt")) {
            draft(module);
            settle(module, "sale", "60");
            id = module.commit(false);
        }
        assertEquals(new BigDecimal("100.0000"), PaymentDataModule.getOpenAmount(store(), movement));
        store().execSql("update Payment set StatusId=2");
        assertEquals(new BigDecimal("40.0000"), PaymentDataModule.getOpenAmount(store(), movement));
        assertEquals(new BigDecimal("100.0000"), PaymentDataModule.getOpenAmount(store(), movement, null, id));
        try (var module = payment("CustomerReceipt")) {
            draft(module);
            var line = settle(module, "sale", "41");
            var result = module.commitBatch(new BatchCommitArgs(null, (args, key) -> false));
            assertEquals(BatchCommitStatus.Failed, result.status());
            assertTrue(result.exception().getMessage().contains("open amount"));
            line.set("Amount", new BigDecimal("40"));
            module.commit(false);
        }
        store().execSql("update Payment set IsCancelled=-1 where StatusId=2");
        assertEquals(new BigDecimal("100.0000"), PaymentDataModule.getOpenAmount(store(), movement));
    }

    //  ● Posting
    /** Reads the next receipt number separately from the posting transaction. */
    private int nextReceiptNumber() throws SQLException {
        return store().integerResult("select NextNumber from " + DbConfig.sysNumberSeriesTableName()
                + " where Code='CustomerReceipt'", -1);
    }
    /** Verifies that both the movement and the balance point to the same payment and owner. */
    private void checkMovement(String code, String ownerField, Object owner, TradeType type, int direction,
                               String expectedBalance) throws SQLException {
        var row = store().selectResults("""
                select M.Amount, M.Direction, M.ExchangeRate, M.CreatedBy, M.MovementDate,
                       B.Balance, B.LastMovementDate
                from FinanceMovement M
                join FinanceBalance B on B.LastMovementId=M.Id and B.CurrencyId=M.CurrencyId
                    and B.TradeTypeId=M.TradeTypeId and B.%1$s=M.%1$s
                join Payment P on P.Id=M.SourceId and P.Code=M.DocumentCode and P.PaymentDate=M.DocumentDate
                where M.SourceTable='Payment' and M.DocumentCode=:Code and M.%1$s=:Owner
                    and M.CurrencyId=:Currency and M.TradeTypeId=:Kind
                """.formatted(ownerField), new SqlParams().add("Code", code).add("Owner", owner)
                .add("Currency", euro).add("Kind", type.value()));
        assertNotNull(row);
        assertEquals(direction, ((Number) row.get("Direction")).intValue());
        assertEquals(context.currentUser().id(), row.get("CreatedBy"));
        assertEquals(row.get("MovementDate"), row.get("LastMovementDate"));
        checkAmount(row, "Amount", "25.125");
        checkAmount(row, "ExchangeRate", "1.2");
        checkAmount(row, "Balance", expectedBalance);
    }
    /** Opens the generated journal and checks both sides in display order. */
    private void checkJournal(String code, Object paymentId, String debit, String credit) throws SQLException {
        var entryId = store().selectResult("select Id from JournalEntry where SourceTable='Payment' and SourceId=:Id",
                null, new SqlParams().add("Id", paymentId));
        try (var journal = (JournalEntryDataModule) DataRegistry.modules().get("JournalEntry").create(context)) {
            assertTrue(journal.edit(entryId));
            assertTrue(journal.isPosted());
            var row = journal.currentRow();
            assertEquals("JE-" + code, row.get("Code"));
            assertEquals(context.currentUser().id(), row.get("PostedBy"));
            assertEquals(row.get("CreatedAt"), row.get("PostedAt"));
            checkAmount(row, "TotalDebit", "25.125");
            checkAmount(row, "TotalCredit", "25.125");
        }
        try (var tbl = store().select("""
                select L.*, A.Code as AccountCode from JournalEntryLine L join Account A on A.Id=L.AccountId
                where L.JournalEntryId=:Id order by L.DisplayOrder
                """, new SqlParams().add("Id", entryId))) {
            assertEquals(2, tbl.rowCount());
            var first = tbl.rows().getFirst();
            var second = tbl.rows().getLast();
            assertEquals(debit, first.get("AccountCode"));
            assertEquals(credit, second.get("AccountCode"));
            checkAmount(first, "DebitAmount", "25.125");
            checkAmount(first, "CreditAmount", "0");
            checkAmount(second, "DebitAmount", "0");
            checkAmount(second, "CreditAmount", "25.125");
            for (var line : tbl.rows()) {
                assertEquals(code, line.get("ReferenceNo"));
                assertEquals(paymentId, line.get("SourceId"));
                assertEquals(euro, line.get("CurrencyId"));
                checkAmount(line, "ExchangeRate", "1.2");
            }
        }
    }
    /** Receipts increase the bank balance, payments decrease cash and both update existing balances. */
    @Test
    void postsMovementsAndJournals() throws SQLException {
        invoice("sale", 1, 1);
        invoice("purchase", 2, -1);
        var cash = store().stringResult("select Id from CashAccount order by Code");
        for (boolean receipt : List.of(true, false)) {
            String name = receipt ? "CustomerReceipt" : "SupplierPayment";
            String movement = receipt ? "sale" : "purchase";
            try (var module = payment(name)) {
                for (String balance : List.of("25.125", "50.25")) {
                    draft(module);
                    if (!receipt) {
                        module.currentRow().set("CompanyBankAccountId", null);
                        module.currentRow().set("CashAccountId", cash);
                    }
                    module.currentRow().set("ExchangeRate", new BigDecimal("1.2"));
                    settle(module, movement, "25.125");
                    var id = module.commit(true);
                    var code = module.post();
                    assertTrue(code.startsWith(receipt ? "CREC-" : "SPAY-"));
                    assertEquals(DataMode.None, module.state());
                    assertTrue(module.edit(id));
                    assertTrue(module.isPosted());
                    assertThrows(IllegalStateException.class, module::post);
                    checkMovement(code, "PersonId", partner, receipt ? TradeType.Sales : TradeType.Purchases,
                            receipt ? -1 : 1, receipt ? "-" + balance : balance);
                    checkMovement(code, receipt ? "CompanyBankAccountId" : "CashAccountId", receipt ? bank : cash,
                            TradeType.Financial, receipt ? 1 : -1, receipt ? balance : "-" + balance);
                    checkJournal(code, id, receipt ? "10-2000" : "20-1000", receipt ? "10-3000" : "10-1000");
                }
            }
        }
        assertEquals(4, store().integerResult("select count(*) from FinanceBalance", -1));
        assertEquals(8, store().integerResult("select count(*) from FinanceMovement where SourceTable='Payment'", -1));
        assertEquals(4, store().integerResult("select count(*) from JournalEntry", -1));
    }
    /** Two drafts can share an invoice, but the second post must use the remaining amount. */
    @Test
    void rechecksOpenAmount() throws SQLException {
        invoice("sale", 1, 1);
        try (var first = payment("CustomerReceipt"); var second = payment("CustomerReceipt")) {
            for (var module : List.of(first, second)) {
                draft(module);
                settle(module, "sale", "60");
                module.commit(true);
            }
            first.post();
            int next = nextReceiptNumber();
            assertTrue(assertThrows(IllegalStateException.class, second::post).getMessage().contains("open amount"));
            assertEquals(next, nextReceiptNumber());
            assertEquals(1, store().integerResult("select count(*) from JournalEntry", -1));
            second.getTable("PaymentSettlement").rows().getFirst().set("Amount", new BigDecimal("40"));
            second.commit(true);
            second.post();
            var movement = store().selectResults("select * from FinanceMovement where Id='sale'");
            assertEquals(new BigDecimal("0.0000"), PaymentDataModule.getOpenAmount(store(), movement));
        }
    }
    /** Rechecks document effects, account activity and currency after the draft has been saved. */
    @Test
    void rechecksPostingSettings() throws SQLException {
        try (var module = payment("CustomerReceipt")) {
            draft(module);
            module.commit(true);
            store().execSql("update DocumentType set AccountingDirection=-1 where Code='CUS-REC'");
            assertTrue(assertThrows(IllegalStateException.class, module::post).getMessage().contains("incompatible"));
            store().execSql("update DocumentType set AccountingDirection=1 where Code='CUS-REC'");
            store().execSql("update CompanyBankAccount set IsActive=0");
            assertTrue(assertThrows(IllegalStateException.class, module::post).getMessage().contains("account"));
            store().execSql("update CompanyBankAccount set IsActive=1, CurrencyId=(select Id from Currency where Code='USD')");
            assertTrue(assertThrows(IllegalStateException.class, module::post).getMessage().contains("currency"));
            assertEquals(0, store().integerResult("select count(*) from FinanceMovement", -1));
        }
    }
    /** A failure on the second journal line rolls back the number, status, movements and balances. */
    @Test
    void rollsBackIncompleteJournal() throws SQLException {
        try (var module = payment("CustomerReceipt")) {
            draft(module);
            var id = module.commit(true);
            var draftCode = module.currentRow().get("Code");
            int next = nextReceiptNumber();
            store().execSql("update Account set IsPosting=0 where Code='10-3000'");
            assertTrue(assertThrows(IllegalStateException.class, module::post).getMessage().contains("10-3000"));
            assertEquals(next, nextReceiptNumber());
            for (String table : List.of("FinanceMovement", "FinanceBalance", "JournalEntry", "JournalEntryLine")) {
                assertEquals(0, store().integerResult("select count(*) from " + table, -1), table);
            }
            assertTrue(module.edit(id));
            assertEquals(draftCode, module.currentRow().get("Code"));
            assertNull(module.currentRow().get("PostedAt"));
            store().execSql("update Account set IsPosting=1 where Code='10-3000'");
            module.post();
            assertEquals(next + 1, nextReceiptNumber());
        }
    }

    //  ● Cancellations
    /** Posts and reopens a payment with one partially settled invoice. */
    private void postOriginal(PaymentDataModule module, boolean receipt) throws SQLException {
        invoice("invoice", receipt ? 1 : 2, receipt ? 1 : -1);
        draft(module);
        if (!receipt) {
            module.currentRow().set("CompanyBankAccountId", null);
            module.currentRow().set("CashAccountId", store().stringResult("select Id from CashAccount order by Code"));
        }
        module.currentRow().set("ExchangeRate", new BigDecimal("1.2"));
        settle(module, "invoice", "25.125");
        Object id = module.commit(true);
        assertFalse(module.canCreateCancellation());
        assertThrows(IllegalStateException.class, module::createCancellation);
        module.post();
        assertTrue(module.edit(id));
        assertTrue(module.canCreateCancellation());
    }
    /** Checks reciprocal links, audit values and restoration of the invoice balance. */
    private void checkReversal(Object originalId, Object cancellationId) throws SQLException {
        var links = new SqlParams().add("Original", originalId).add("Cancellation", cancellationId);
        assertEquals(2, store().integerResult("""
                select count(*) from FinanceMovement M join FinanceMovement R
                    on M.CancellationMovementId=R.Id and R.CancelledMovementId=M.Id
                where M.SourceId=:Original and R.SourceId=:Cancellation and M.TradeTypeId=R.TradeTypeId
                    and M.Amount=R.Amount and M.Direction=-R.Direction
                """, -1, links));
        // The partner and cash movements share document codes but point to distinct rows.
        var movements = store().select("""
                select Id, DocumentCode, CancellationMovementId from FinanceMovement where SourceId=:Original
                """, new SqlParams().add("Original", originalId));
        assertEquals(2, movements.rowCount());
        for (var movement : movements.rows()) {
            checkListLink("FinanceMovement", movement.get("CancellationMovementId"), "CancelledMovement",
                    movement.get("Id"), movement.get("DocumentCode"));
        }
        var entry = store().selectResults("""
                select J.Id, J.Code, R.Id as ReversalId, R.Code as ReversalCode,
                       J.StatusId, J.CancelledAt, J.CancelledBy, P.CancelledAt as PaymentCancelledAt,
                       P.CancelledBy as PaymentCancelledBy
                from JournalEntry J join JournalEntry R
                    on J.CancellationDocumentId=R.Id and R.CancelledDocumentId=J.Id
                join Payment P on J.SourceId=P.Id and P.CancellationPaymentId=R.SourceId
                join Payment C on C.Id=R.SourceId and C.CancelledPaymentId=P.Id
                where P.Id=:Original and C.Id=:Cancellation and J.IsCancelled=1 and P.IsCancelled=1
                """, links);
        assertNotNull(entry);
        checkListLink("JournalEntry", entry.get("Id"), "CancellationDocument", entry.get("ReversalId"), entry.get("ReversalCode"));
        checkListLink("JournalEntry", entry.get("ReversalId"), "CancelledDocument", entry.get("Id"), entry.get("Code"));
        assertEquals(TradeStatus.Cancelled.value(), ((Number) entry.get("StatusId")).intValue());
        assertNotNull(entry.get("CancelledAt"));
        assertEquals(entry.get("CancelledAt"), entry.get("PaymentCancelledAt"));
        assertEquals(context.currentUser().id(), entry.get("CancelledBy"));
        assertEquals(entry.get("CancelledBy"), entry.get("PaymentCancelledBy"));
        var movement = store().selectResults("select * from FinanceMovement where Id='invoice'");
        assertEquals(new BigDecimal("100.0000"), PaymentDataModule.getOpenAmount(store(), movement));
        assertEquals(1, store().integerResult("select count(*) from PaymentSettlement", -1));
    }
    /** Verifies the two payment directions with an account deactivated after the original post. */
    private void reversePayment(boolean receipt) throws SQLException {
        String name = receipt ? "CustomerReceipt" : "SupplierPayment";
        try (var source = payment(name)) {
            postOriginal(source, receipt);
            Object sourceId = source.id();
            String accountField = receipt ? "CompanyBankAccountId" : "CashAccountId";
            var accountId = source.currentRow().get(accountField);
            store().execSql(receipt ? "update CompanyBankAccount set IsActive=0" : "update CashAccount set IsActive=0");
            try (var reversal = source.createCancellation()) {
                assertEquals(name + "Cancellation", reversal.moduleDef().name());
                assertEquals(DataMode.Insert, reversal.state());
                assertEquals(1, store().integerResult("select count(*) from Payment", -1));
                var row = reversal.currentRow();
                assertEquals(sourceId, row.get("CancelledPaymentId"));
                assertEquals(source.currentRow().get("Code"), row.get("CancelledPayment__Code"));
                assertEquals(row.get("CancelledPayment__Code"), row.get("ExternalRef"));
                assertEquals(accountId, row.get(accountField));
                checkAmount(row, "SettledAmount", "0");
                checkAmount(row, "UnappliedAmount", "25.125");
                assertEquals(0, reversal.getTable("PaymentSettlement").rowCount());
                assertFalse(reversal.canAddDetailLine(reversal.getTable("PaymentSettlement")));
                Object id = reversal.commit(true);
                String code = reversal.post();
                assertTrue(code.startsWith(receipt ? "CREC-CANCEL-" : "SPAY-CANCEL-"));
                checkMovement(code, "PersonId", partner, receipt ? TradeType.Sales : TradeType.Purchases,
                        receipt ? 1 : -1, "0");
                checkMovement(code, accountField, accountId, TradeType.Financial, receipt ? -1 : 1, "0");
                checkJournal(code, id, receipt ? "10-3000" : "10-1000", receipt ? "10-2000" : "20-1000");
                checkReversal(sourceId, id);
                checkListLink(name, sourceId, "CancellationPayment", id, code);
                checkListLink(name + "Cancellation", id, "CancelledPayment", sourceId, source.currentRow().get("Code"));
                assertTrue(reversal.edit(id));
                assertTrue(reversal.isPosted());
                assertFalse(reversal.canCreateCancellation());
                assertThrows(IllegalStateException.class, source::createCancellation);
                assertTrue(source.edit(sourceId));
                assertEquals(TradeStatus.Cancelled, source.status());
                assertFalse(source.canCreateCancellation());
                assertEquals(code, source.currentRow().get("CancellationPayment__Code"));
            }
        }
    }
    /** Reverses a customer receipt through the original bank account. */
    @Test
    void cancelsReceipt() throws SQLException {
        reversePayment(true);
    }
    /** Reverses a supplier payment through the original cash account. */
    @Test
    void cancelsSupplierPayment() throws SQLException {
        reversePayment(false);
    }
    /** Refuses a partial reversal and rechecks the original at both save and post. */
    @Test
    void checksOriginalPayment() throws SQLException {
        try (var source = payment("CustomerReceipt")) {
            postOriginal(source, true);
            try (var reversal = source.createCancellation()) {
                var row = reversal.currentRow();
                row.set("Amount", BigDecimal.TEN);
                assertThrows(IllegalStateException.class, () -> reversal.commit(true));
                row.set("Amount", new BigDecimal("25.1250"));
                row.set("ExchangeRate", BigDecimal.ONE);
                assertThrows(IllegalStateException.class, () -> reversal.commit(true));
                row.set("ExchangeRate", new BigDecimal("1.20"));
                row.set("PaymentMethodId", null);
                assertThrows(IllegalStateException.class, () -> reversal.commit(true));
                row.set("PaymentMethodId", source.currentRow().get("PaymentMethodId"));
                reversal.commit(true);
                store().execSql("update Payment set Amount=30, UnappliedAmount=4.875 where StatusId=2");
                assertTrue(assertThrows(IllegalStateException.class, reversal::post).getMessage().contains("preserve"));
                assertEquals(1, store().integerResult("select count(*) from JournalEntry", -1));
            }
        }
    }
    /** Only the first cancellation may reverse the original even if both drafts were already saved. */
    @Test
    void rejectsSecondReversal() throws SQLException {
        try (var source = payment("CustomerReceipt")) {
            postOriginal(source, true);
            try (var first = source.createCancellation(); var second = source.createCancellation()) {
                first.commit(true);
                second.commit(true);
                first.post();
                assertTrue(assertThrows(IllegalStateException.class, second::post).getMessage().contains("uncancelled"));
                assertThrows(IllegalStateException.class, () -> second.commit(true));
                assertEquals(2, store().integerResult("select count(*) from JournalEntry", -1));
                assertEquals(4, store().integerResult("select count(*) from FinanceMovement where SourceTable='Payment'", -1));
                assertEquals(2, store().integerResult("select count(*) from FinanceBalance where Balance=0", -1));
            }
        }
    }
    /** Rejects a cancellation targeting the wrong type or a missing original account movement. */
    @Test
    void checksTargetAndSourceMovement() throws SQLException {
        try (var source = payment("CustomerReceipt")) {
            postOriginal(source, true);
            try (var reversal = source.createCancellation()) {
                store().execSql("""
                        update DocumentType set CancellationTargetId=(select Id from DocumentType where Code='SUP-PAY')
                        where Code='CUS-REC-CANCEL'
                        """);
                assertThrows(IllegalStateException.class, () -> reversal.commit(true));
                store().execSql("""
                        update DocumentType set CancellationTargetId=(select Id from DocumentType where Code='CUS-REC')
                        where Code='CUS-REC-CANCEL'
                        """);
                reversal.commit(true);
                store().execSql("update FinanceMovement set SourceTable='Missing' where CompanyBankAccountId is not null");
                assertTrue(assertThrows(IllegalStateException.class, reversal::post).getMessage().contains("movement"));
                assertEquals(0, store().integerResult("select count(*) from FinanceMovement where CancellationMovementId is not null", -1));
                assertEquals(1, store().integerResult("select count(*) from JournalEntry", -1));
                assertEquals(2, store().integerResult("select count(*) from FinanceBalance where Balance<>0", -1));
            }
        }
    }
    /** A missing source journal rolls back both movement links and the reversing journal. */
    @Test
    void rollsBackMissingJournal() throws SQLException {
        try (var source = payment("CustomerReceipt")) {
            postOriginal(source, true);
            try (var reversal = source.createCancellation()) {
                var id = reversal.commit(true);
                store().execSql("update JournalEntry set SourceTable='Missing'");
                assertTrue(assertThrows(IllegalStateException.class, reversal::post).getMessage().contains("journal"));
                assertEquals(1, store().integerResult("select count(*) from JournalEntry", -1));
                assertEquals(2, store().integerResult("""
                        select count(*) from FinanceMovement
                        where SourceTable='Payment' and CancellationMovementId is null and CancelledMovementId is null
                        """, -1));
                assertEquals(2, store().integerResult("select count(*) from FinanceBalance where Balance<>0", -1));
                assertTrue(reversal.edit(id));
                assertEquals(TradeStatus.Draft, reversal.status());
                store().execSql("update JournalEntry set SourceTable='Payment'");
                reversal.post();
                checkReversal(source.id(), id);
            }
        }
    }

    //  ● List audit fields
    /** Displays user names in the list and keeps user IDs in the item. */
    @Test
    void auditUsers() throws SQLException {
        try (var module = payment("CustomerReceipt")) {
            draft(module);
            checkAuditUsers("CustomerReceipt", module.commit(true));
        }
    }
}
