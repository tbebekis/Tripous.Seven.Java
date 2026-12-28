/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package minierp.lib;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Consumer;

import minierp.common.TradeStatus;
import minierp.common.TradeType;
import tripous.ExecTime;
import tripous.Sys;
import tripous.data.*;

/** Maintains payment drafts, settles invoices and posts financial movements and journals. */
public final class PaymentDataModule extends DocumentDataModule {
    private final Consumer<DataTableEvent> settlementListener = this::settlementsChanged;
    private MemTable tblSettlements;

    //  ● Payment identity
    /** Identifies outgoing payments and their reversals. */
    private boolean isSupplierPayment() {
        return switch (moduleDef().name()) {
            case "SupplierPayment", "SupplierPaymentCancellation" -> true;
            default -> false;
        };
    }
    /** Identifies modules that reverse an existing payment. */
    private boolean isCancellation() {
        return switch (moduleDef().name()) {
            case "CustomerReceiptCancellation", "SupplierPaymentCancellation" -> true;
            default -> false;
        };
    }
    /** Returns the trade family of the invoices being settled. */
    private TradeType partnerTradeType() {
        return isSupplierPayment() ? TradeType.Purchases : TradeType.Sales;
    }
    /** Returns the expected direction of the invoice movement. */
    private int settlementDirection() {
        return isSupplierPayment() ? -1 : 1;
    }

    //  ● Calculations
    /** Rounds financial amounts to four decimal places with ties away from zero. */
    private static BigDecimal roundAmount(BigDecimal amount) {
        return amount.setScale(4, RoundingMode.HALF_UP);
    }
    /** Reads an amount from either a draft or a provider result. */
    private static BigDecimal amount(DataRow row) {
        return row.isNull("Amount") ? BigDecimal.ZERO : new BigDecimal(row.get("Amount").toString());
    }
    /** Recalculates after the set of active settlement rows changes. */
    private void settlementsChanged(DataTableEvent args) {
        switch (args.kind()) {
            case RowAdded, RowRemoved, RowsCleared -> calculateTotals(false);
            default -> { }
        }
    }
    /** Matches the header to its lines only when saving a payment with settlements. */
    private void calculateTotals(boolean matchAmount) {
        var row = currentRow();
        if (row == null || (state() != DataMode.Insert && state() != DataMode.Edit) || status() != TradeStatus.Draft) {
            return;
        }
        var lines = tblSettlements.rows();
        var settled = roundAmount(lines.stream().map(PaymentDataModule::amount).reduce(BigDecimal.ZERO, BigDecimal::add));
        if (matchAmount && !isCancellation() && !lines.isEmpty() && amount(row).compareTo(settled) != 0) {
            row.set("Amount", settled);
        }
        var unapplied = roundAmount(amount(row).subtract(settled));
        if (row.isNull("SettledAmount") || settled.compareTo((BigDecimal) row.get("SettledAmount")) != 0) {
            row.set("SettledAmount", settled);
        }
        if (row.isNull("UnappliedAmount") || unapplied.compareTo((BigDecimal) row.get("UnappliedAmount")) != 0) {
            row.set("UnappliedAmount", unapplied);
        }
    }

    //  ● Validation
    /** Requires a partner, currency, positive amounts and exactly one payment account. */
    private void checkHeader() {
        var row = currentRow();
        if (!Objects.equals(row.get("PartnerTradeTypeId"), partnerTradeType().value())
                || row.isNull("PersonId") || row.isNull("CurrencyId") || amount(row).signum() <= 0
                || ((BigDecimal) row.get("ExchangeRate")).signum() <= 0
                || row.isNull("CashAccountId") == row.isNull("CompanyBankAccountId")) {
            throw new IllegalStateException("The payment requires a partner, currency, positive amount and exchange rate, "
                    + "and one cash or bank account.");
        }
    }
    /** Checks movement ownership and the amount still available for settlement. */
    private void checkSettlement(DataRow line, DataRow movement, SqlTransactionContext transaction) throws SQLException {
        if (movement == null || !"Trade".equals(movement.get("SourceTable"))
                || !Objects.equals(movement.get("PersonId"), currentRow().get("PersonId"))
                || !Objects.equals(movement.get("CurrencyId"), currentRow().get("CurrencyId"))
                || ((Number) movement.get("TradeTypeId")).intValue() != partnerTradeType().value()
                || ((Number) movement.get("Direction")).intValue() != settlementDirection()
                || !movement.isNull("CancellationMovementId")) {
            throw new IllegalStateException("Select an open invoice movement for the partner and currency on this payment.");
        }
        var value = amount(line);
        if (value.signum() <= 0 || value.compareTo(getOpenAmount(store(), movement, transaction, id())) > 0) {
            throw new IllegalStateException("The settlement amount must be positive and within the invoice open amount.");
        }
    }

    //  ● Financial movements
    /** Records a movement and updates the locked owner's balance in the same currency. */
    private String postMovement(SqlTransactionContext transaction, String code, String ownerField, Object ownerId,
                                TradeType kind, int direction) throws SQLException {
        DataTableDef.validateIdentifier(ownerField);
        var row = currentRow();
        String movementId = UUID.randomUUID().toString();
        var date = LocalDate.now();
        var value = roundAmount(amount(row));
        var currencyId = row.get("CurrencyId");
        store().execSql(transaction, """
                insert into FinanceMovement
                    (Id, TradeTypeId, DocumentTypeId, DocumentCode, %s, CurrencyId, ExchangeRate,
                     MovementDate, DocumentDate, Direction, Amount, SourceModule, SourceTable, SourceId,
                     Remarks, CreatedAt, CreatedBy)
                values
                    (:Id, :TradeTypeId, :DocumentTypeId, :Code, :OwnerId, :CurrencyId, :Rate,
                     :Date, :DocumentDate, :Direction, :Amount, :Module, 'Payment', :SourceId,
                     :Remarks, :Now, :User)
                """.formatted(ownerField), new SqlParams().add("Id", movementId).add("TradeTypeId", kind.value())
                .add("DocumentTypeId", row.get("DocumentTypeId")).add("Code", code).add("OwnerId", ownerId)
                .add("CurrencyId", currencyId).add("Rate", row.get("ExchangeRate")).add("Date", date)
                .add("DocumentDate", row.get("PaymentDate")).add("Direction", direction).add("Amount", value)
                .add("Module", moduleDef().name()).add("SourceId", id()).add("Remarks", "Generated from " + code)
                .add("Now", LocalDateTime.now(ZoneOffset.UTC)).add("User", currentUserId()));

        var key = new SqlParams().add("Kind", kind.value()).add("CurrencyId", currencyId).add("OwnerId", ownerId);
        var balanceId = store().selectResult(transaction, """
                select Id from FinanceBalance where TradeTypeId=:Kind and CurrencyId=:CurrencyId and %s=:OwnerId
                """.formatted(ownerField), null, key);
        var signed = value.multiply(BigDecimal.valueOf(direction));
        var balance = balanceId == null ? null : lockRow(transaction, "FinanceBalance", balanceId);
        if (balance == null) {
            store().execSql(transaction, """
                    insert into FinanceBalance (Id, TradeTypeId, CurrencyId, %s, Balance, LastMovementDate, LastMovementId)
                    values (:Id, :Kind, :CurrencyId, :OwnerId, :Balance, :Date, :MovementId)
                    """.formatted(ownerField), key.add("Id", UUID.randomUUID().toString()).add("Balance", signed)
                    .add("Date", date).add("MovementId", movementId));
        } else {
            var previous = new BigDecimal(balance.get("Balance").toString());
            store().execSql(transaction, """
                    update FinanceBalance set Balance=:Balance, LastMovementDate=:Date, LastMovementId=:MovementId
                    where Id=:Id
                    """, new SqlParams().add("Id", balanceId).add("Balance", roundAmount(previous.add(signed)))
                    .add("Date", date).add("MovementId", movementId));
        }
        return movementId;
    }

    //  ● Accounting
    /** Creates the locked payment journal with a debit and credit in the payment currency. */
    private String postJournal(SqlTransactionContext transaction, String code, String cashBankAccountCode, int direction)
            throws SQLException {
        String entryId = UUID.randomUUID().toString();
        var row = currentRow();
        var value = amount(row);
        store().execSql(transaction, """
                insert into JournalEntry
                    (Id, Code, EntryDate, StatusId, TotalDebit, TotalCredit, SourceModule, SourceTable, SourceId,
                     DocumentTypeId, DocumentCode, DocumentDate, TradeTypeId, Remarks, IsLocked, CreatedAt, CreatedBy,
                     PostedAt, PostedBy)
                values
                    (:Id, :EntryCode, :EntryDate, :StatusId, :Amount, :Amount, :Module, 'Payment', :SourceId,
                     :DocumentTypeId, :Code, :DocumentDate, :TradeTypeId, :Remarks, 1, :Now, :User, :Now, :User)
                """, new SqlParams().add("Id", entryId).add("EntryCode", "JE-" + code).add("EntryDate", LocalDate.now())
                .add("StatusId", TradeStatus.Posted.value()).add("Amount", value).add("Module", moduleDef().name())
                .add("SourceId", id()).add("DocumentTypeId", row.get("DocumentTypeId")).add("Code", code)
                .add("DocumentDate", row.get("PaymentDate")).add("TradeTypeId", TradeType.Financial.value())
                .add("Remarks", "Generated from " + code).add("Now", LocalDateTime.now(ZoneOffset.UTC))
                .add("User", currentUserId()));
        String partnerAccount = isSupplierPayment() ? "20-1000" : "10-3000";
        if (direction == 1) {
            insertJournalLine(transaction, entryId, code, 10, cashBankAccountCode, value, BigDecimal.ZERO,
                    isCancellation() ? "Cash or bank reversal" : "Payment received");
            insertJournalLine(transaction, entryId, code, 20, partnerAccount, BigDecimal.ZERO, value,
                    isCancellation() ? "Supplier payment cancellation" : "Customer receivable settlement");
        } else {
            insertJournalLine(transaction, entryId, code, 10, partnerAccount, value, BigDecimal.ZERO,
                    isCancellation() ? "Customer receipt cancellation" : "Supplier payable settlement");
            insertJournalLine(transaction, entryId, code, 20, cashBankAccountCode, BigDecimal.ZERO, value,
                    isCancellation() ? "Cash or bank reversal" : "Payment sent");
        }
        return entryId;
    }
    /** Requires an active posting account before inserting a payment journal line. */
    private void insertJournalLine(SqlTransactionContext transaction, String entryId, String code, int displayOrder,
                                   String accountCode, BigDecimal debit, BigDecimal credit, String remarks)
            throws SQLException {
        var accountId = store().selectResult(transaction,
                "select Id from Account where Code=:Code and IsPosting<>0 and IsActive<>0",
                null, new SqlParams().add("Code", accountCode));
        if (accountId == null) {
            throw new IllegalStateException("Active posting account '" + accountCode + "' is required.");
        }
        store().execSql(transaction, """
                insert into JournalEntryLine
                    (Id, JournalEntryId, DisplayOrder, AccountId, DebitAmount, CreditAmount, CurrencyId, ExchangeRate,
                     ReferenceNo, Remarks, SourceModule, SourceTable, SourceId)
                values
                    (:Id, :EntryId, :DisplayOrder, :AccountId, :Debit, :Credit, :CurrencyId, :Rate,
                     :Code, :Remarks, :Module, 'Payment', :SourceId)
                """, new SqlParams().add("Id", UUID.randomUUID().toString()).add("EntryId", entryId)
                .add("DisplayOrder", displayOrder).add("AccountId", accountId).add("Debit", debit).add("Credit", credit)
                .add("CurrencyId", currentRow().get("CurrencyId")).add("Rate", currentRow().get("ExchangeRate"))
                .add("Code", code).add("Remarks", remarks).add("Module", moduleDef().name()).add("SourceId", id()));
    }

    //  ● Reversals
    /** Locks the original payment and checks that the cancellation reverses it in full. */
    private DataRow lockSourcePayment(SqlTransactionContext transaction, DataRow documentType) throws SQLException {
        var row = currentRow();
        var source = row.isNull("CancelledPaymentId") ? null : lockRow(transaction, "Payment", row.get("CancelledPaymentId"));
        if (source == null || documentType == null
                || !Objects.equals(source.get("DocumentTypeId"), documentType.get("CancellationTargetId"))
                || ((Number) source.get("StatusId")).intValue() != TradeStatus.Posted.value()
                || Sys.toBoolean(source.get("IsCancelled")) || !source.isNull("CancellationPaymentId")
                || !source.isNull("CancelledPaymentId")) {
            throw new IllegalStateException("Only a posted, uncancelled payment can be reversed.");
        }
        var fields = List.of("PersonId", "PaymentMethodId", "CashAccountId", "CompanyBankAccountId", "CurrencyId");
        if (tblSettlements.rowCount() != 0 || fields.stream().anyMatch(field -> !Objects.equals(source.get(field), row.get(field)))
                || amount(source).compareTo(amount(row)) != 0
                || new BigDecimal(source.get("ExchangeRate").toString()).compareTo((BigDecimal) row.get("ExchangeRate")) != 0) {
            throw new IllegalStateException("The cancellation must preserve the original payment accounts, customer, currency and amount.");
        }
        return source;
    }
    /** Links the original movement and its reversal in both directions. */
    private void linkReversingMovement(SqlTransactionContext transaction, Object sourceId, String reversalId, TradeType kind)
            throws SQLException {
        var movementId = store().selectResult(transaction, """
                select Id from FinanceMovement
                where SourceTable='Payment' and SourceId=:SourceId and TradeTypeId=:Kind and CancellationMovementId is null
                """, null, new SqlParams().add("SourceId", sourceId).add("Kind", kind.value()));
        if (movementId == null) {
            throw new IllegalStateException("An original payment finance movement is missing or already reversed.");
        }
        store().execSql(transaction, "update FinanceMovement set CancelledMovementId=:SourceId where Id=:Id",
                new SqlParams().add("SourceId", movementId).add("Id", reversalId));
        store().execSql(transaction, "update FinanceMovement set CancellationMovementId=:ReversalId where Id=:Id",
                new SqlParams().add("ReversalId", reversalId).add("Id", movementId));
    }
    /** Links both reversals and cancels the original journal and payment with one audit timestamp. */
    private void reverseSourcePayment(SqlTransactionContext transaction, Object sourceId, String partnerMovementId,
                                      String accountMovementId, String journalId) throws SQLException {
        linkReversingMovement(transaction, sourceId, partnerMovementId, partnerTradeType());
        linkReversingMovement(transaction, sourceId, accountMovementId, TradeType.Financial);
        var sourceJournalId = store().selectResult(transaction,
                "select Id from JournalEntry where SourceTable='Payment' and SourceId=:SourceId", null,
                new SqlParams().add("SourceId", sourceId));
        if (sourceJournalId == null) {
            throw new IllegalStateException("The original payment journal entry is missing.");
        }
        store().execSql(transaction, "update JournalEntry set CancelledDocumentId=:SourceId where Id=:Id",
                new SqlParams().add("SourceId", sourceJournalId).add("Id", journalId));
        var now = LocalDateTime.now(ZoneOffset.UTC);
        store().execSql(transaction, """
                update JournalEntry
                set StatusId=:Status, CancellationDocumentId=:Cancellation, IsCancelled=1, CancelledAt=:Now, CancelledBy=:User
                where Id=:Id
                """, new SqlParams().add("Status", TradeStatus.Cancelled.value()).add("Cancellation", journalId)
                .add("Now", now).add("User", currentUserId()).add("Id", sourceJournalId));
        store().execSql(transaction, """
                update Payment
                set StatusId=:Status, CancellationPaymentId=:Cancellation, IsCancelled=1, CancelledAt=:Now, CancelledBy=:User
                where Id=:Id
                """, new SqlParams().add("Status", TradeStatus.Cancelled.value()).add("Cancellation", id())
                .add("Now", now).add("User", currentUserId()).add("Id", sourceId));
    }

    //  ● Construction
    /** Creates a payment module for the registry. */
    public PaymentDataModule() {
    }

    //  ● Lifecycle
    /** Observes the settlement rows of the working payment. */
    @Override
    public void initialize(ModuleDef definition) throws SQLException {
        super.initialize(definition);
        tblSettlements = getTable("PaymentSettlement");
        tblSettlements.addTableListener(settlementListener);
    }
    /** Removes the settlement subscription before closing the tables. */
    @Override
    public void close() {
        if (tblSettlements != null) {
            tblSettlements.removeTableListener(settlementListener);
            tblSettlements = null;
        }
        super.close();
    }
    /** Resolves the installed type for this payment module. */
    @Override
    protected String draftDocumentTypeId() throws SQLException {
        return resolveDocumentTypeId(switch (moduleDef().name()) {
            case "SupplierPayment" -> "SUP-PAY";
            case "SupplierPaymentCancellation" -> "SUP-PAY-CANCEL";
            case "CustomerReceiptCancellation" -> "CUS-REC-CANCEL";
            default -> "CUS-REC";
        });
    }
    /** Returns the payment status column. */
    @Override
    protected String statusFieldName() {
        return "StatusId";
    }

    //  ● Defaults
    /** Finds the preferred active account of the selected company in the optional invoice currency. */
    DataRow findDefaultBankAccount(String currencyId) throws SQLException {
        String configured = Config.getValue(AppSettings.DefaultFinanceBankAccount, userContext(), store());
        String companyId = userContext() == null ? null : userContext().companyId();
        var params = new SqlParams().add("CompanyId", companyId == null ? SystemSchema.DEFAULT_COMPANY_ID : companyId)
                .add("ConfiguredId", configured);
        String filter = "";
        if (currencyId != null) {
            filter = " and CurrencyId=:CurrencyId";
            params.add("CurrencyId", currencyId);
        }
        return store().selectResults("""
                select Id, CurrencyId from CompanyBankAccount
                where CompanyId=:CompanyId and IsActive<>0%s
                order by case when Id=:ConfiguredId then 0 when Code='MAIN-EUR' then 1
                              when IsDefault<>0 then 2 else 3 end, Code
                """.formatted(filter), params);
    }
    /** Initializes the payment date, trade family, method, bank and currency. */
    @Override
    protected void setDefaultValues() throws SQLException {
        super.setDefaultValues();
        var row = currentRow();
        row.set("PaymentDate", LocalDate.now());
        row.set("TradeTypeId", TradeType.Financial.value());
        row.set("PartnerTradeTypeId", partnerTradeType().value());
        var method = Config.getValue(AppSettings.DefaultFinancePaymentMethod, userContext(), store());
        row.set("PaymentMethodId", store().selectResult("""
                select Id from PaymentMethod where IsActive<>0
                order by case when Id=:ConfiguredId then 0 when Code='42' then 1 else 2 end, Code
                """, null, new SqlParams().add("ConfiguredId", method)));
        var bank = findDefaultBankAccount(null);
        row.set("CompanyBankAccountId", bank == null ? null : bank.get("Id"));
        row.set("CurrencyId", bank == null
                ? store().selectResult("select Id from Currency order by case when Code='EUR' then 0 else 1 end, Code")
                : bank.get("CurrencyId"));
    }

    //  ● Settlements
    /** Returns the current invoice balance for a new payment. */
    static BigDecimal getOpenAmount(SqlStore store, DataRow movement) throws SQLException {
        return getOpenAmount(store, movement, null, null);
    }
    /** Subtracts posted, uncancelled settlements, optionally excluding the current payment. */
    static BigDecimal getOpenAmount(SqlStore store, DataRow movement, SqlTransactionContext transaction, Object paymentId)
            throws SQLException {
        String sql = """
                select sum(S.Amount) from PaymentSettlement S join Payment P on P.Id=S.PaymentId
                where S.FinanceMovementId=:MovementId and P.StatusId=:Status
                  and (P.IsCancelled is null or P.IsCancelled=0)
                """;
        var params = new SqlParams().add("MovementId", movement.get("Id")).add("Status", TradeStatus.Posted.value());
        if (paymentId != null) {
            sql += " and P.Id<>:PaymentId";
            params.add("PaymentId", paymentId);
        }
        Object posted = transaction == null ? store.selectResult(sql, BigDecimal.ZERO, params)
                : store.selectResult(transaction, sql, BigDecimal.ZERO, params);
        return roundAmount(amount(movement).subtract(new BigDecimal(posted.toString())));
    }
    /** Requires a partner and currency before adding settlements to a regular payment. */
    @Override
    public boolean canAddDetailLine(MemTable tblDetail) {
        if (!super.canAddDetailLine(tblDetail)) {
            return false;
        }
        if (!"PaymentSettlement".equals(tblDetail.name())) {
            return true;
        }
        var parent = tblDetail.master().currentRow();
        return !isCancellation() && !parent.isNull("PersonId") && !parent.isNull("CurrencyId");
    }
    /** Recalculates the totals of a restored JSON draft. */
    @Override
    protected void recalculateDraft(DataRow changedRow, String fieldName) {
        calculateTotals(false);
    }
    /** Updates the settled and unapplied amounts after an amount edit. */
    @Override
    protected void columnChanged(MemTable tbl, DataTableEvent args) throws SQLException {
        super.columnChanged(tbl, args);
        if ((tbl == itemTable() || tbl == tblSettlements) && args.row() != null
                && args.row().state() != DataRowState.Detached && args.row().state() != DataRowState.Deleted
                && args.columnChanges().stream().anyMatch(change -> change.column().name().equals("Amount"))) {
            calculateTotals(false);
        }
    }
    /** Validates each accepted payment draft and assigns settlement display order. */
    @Override
    protected void committing(boolean reselect) throws SQLException {
        super.committing(reselect);
        calculateTotals(true);
        checkHeader();
        if (isCancellation() && tblSettlements.rowCount() != 0) {
            throw new IllegalStateException("Payment cancellations cannot have settlement lines.");
        }
        int order = 0;
        for (var line : tblSettlements.rows()) {
            var movement = store().selectResults("select * from FinanceMovement where Id=:Id",
                    new SqlParams().add("Id", line.get("FinanceMovementId")));
            checkSettlement(line, movement, null);
            line.set("DisplayOrder", ++order);
        }
    }

    //  ● Cancellation drafts
    /** Reports whether the loaded payment is posted, unchanged and not already reversed. */
    public boolean canCreateCancellation() {
        return !isCancellation() && status() == TradeStatus.Posted && !hasChanges()
                && !Sys.toBoolean(currentRow().get("IsCancelled")) && currentRow().isNull("CancelledPaymentId")
                && currentRow().isNull("CancellationPaymentId");
    }
    /** Reloads the original and returns an unsaved cancellation owned by the caller. */
    public PaymentDataModule createCancellation() throws SQLException {
        if (!canCreateCancellation()) {
            throw new IllegalStateException("Only a posted payment can be cancelled.");
        }
        try (var source = (PaymentDataModule) moduleDef().create(userContext())) {
            if (!source.edit(id()) || !source.canCreateCancellation()) {
                throw new IllegalStateException("The selected payment can no longer be cancelled.");
            }
            var definition = DataRegistry.modules().get(moduleDef().name() + "Cancellation");
            var cancellation = (PaymentDataModule) definition.create(userContext());
            try {
                cancellation.insert();
                var row = cancellation.currentRow();
                row.set("CancelledPaymentId", source.id());
                row.set("CancelledPayment__Code", source.currentRow().get("Code"));
                for (String field : List.of("PersonId", "Person__Code", "Person__Name", "PaymentMethodId",
                        "CashAccountId", "CompanyBankAccountId", "CurrencyId", "ExchangeRate", "Amount")) {
                    row.set(field, source.currentRow().get(field));
                }
                row.set("ExternalRef", source.currentRow().get("Code"));
                cancellation.calculateTotals(false);
                return cancellation;
            } catch (SQLException | RuntimeException error) {
                cancellation.close();
                throw error;
            }
        }
    }
    /** Checks the original under lock before saving a cancellation draft. */
    @Override
    protected void tableSetTransactionStageCommit(TransactionEventArgs args) throws SQLException {
        super.tableSetTransactionStageCommit(args);
        if (isCancellation() && args.stage() == TransactionStage.Post && args.execTime() == ExecTime.Before) {
            var type = store().selectResults(args.transaction(), "select CancellationTargetId from DocumentType where Id=:Id",
                    new SqlParams().add("Id", currentRow().get("DocumentTypeId")));
            lockSourcePayment(args.transaction(), type);
        }
    }

    //  ● Posting
    /** Rechecks the payment under lock and posts all effects in the document transaction. */
    @Override
    protected void onDocumentPosted(SqlTransactionContext transaction, String code, DataRow documentType)
            throws SQLException {
        checkHeader();
        int direction = isCancellation() ? -settlementDirection() : settlementDirection();
        if (!Sys.toBoolean(documentType.get("AffectsFinancial")) || !Sys.toBoolean(documentType.get("AffectsAccounting"))
                || Sys.toBoolean(documentType.get("IsCancellation")) != isCancellation()
                || ((Number) documentType.get("FinancialDirection")).intValue() != direction
                || ((Number) documentType.get("AccountingDirection")).intValue() != direction) {
            throw new IllegalStateException("The payment type has incompatible finance or accounting effects.");
        }
        var row = currentRow();
        var personId = row.get("PersonId");
        if (lockRow(transaction, "Person", personId) == null) {
            throw new IllegalStateException("The payment partner does not exist.");
        }
        var source = isCancellation() ? lockSourcePayment(transaction, documentType) : null;
        var lines = tblSettlements.rows().stream()
                .sorted(Comparator.comparing(line -> (String) line.get("FinanceMovementId"))).toList();
        for (var line : lines) {
            var movement = lockRow(transaction, "FinanceMovement", line.get("FinanceMovementId"));
            checkSettlement(line, movement, transaction);
        }
        boolean cash = !row.isNull("CashAccountId");
        String accountTable = cash ? "CashAccount" : "CompanyBankAccount";
        String accountField = accountTable + "Id";
        var accountId = row.get(accountField);
        var account = lockRow(transaction, accountTable, accountId);
        if (account == null || (!isCancellation() && !Sys.toBoolean(account.get("IsActive")))
                || !Objects.equals(account.get("CurrencyId"), row.get("CurrencyId"))) {
            throw new IllegalStateException("Select an active receiving account in the receipt currency.");
        }
        String partnerMovement = postMovement(transaction, code, "PersonId", personId, partnerTradeType(), -direction);
        String accountMovement = postMovement(transaction, code, accountField, accountId, TradeType.Financial, direction);
        String journal = postJournal(transaction, code, cash ? "10-1000" : "10-2000", direction);
        if (source != null) {
            reverseSourcePayment(transaction, source.get("Id"), partnerMovement, accountMovement, journal);
        }
    }
}
