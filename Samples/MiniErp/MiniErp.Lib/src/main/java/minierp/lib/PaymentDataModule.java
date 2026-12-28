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
import java.util.Objects;
import java.util.function.Consumer;

import minierp.common.TradeStatus;
import minierp.common.TradeType;
import tripous.data.*;

/** Maintains receipt and payment drafts and their invoice settlements. */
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
        if (isCancellation()) {
            if (tblSettlements.rowCount() != 0) {
                throw new IllegalStateException("Payment cancellations cannot have settlement lines.");
            }
            throw new UnsupportedOperationException("Payment cancellation requires source payment validation.");
        }
        int order = 0;
        for (var line : tblSettlements.rows()) {
            var movement = store().selectResults("select * from FinanceMovement where Id=:Id",
                    new SqlParams().add("Id", line.get("FinanceMovementId")));
            checkSettlement(line, movement, null);
            line.set("DisplayOrder", ++order);
        }
    }
    /** Prevents posting a payment without its finance movements and journal. */
    @Override
    protected void checkCanPost() {
        throw new UnsupportedOperationException("Payment posting requires finance and journal entries.");
    }
}
