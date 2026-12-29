/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package minierp.lib;

import java.util.EnumSet;
import java.util.List;

import minierp.common.TradeStatus;
import minierp.common.TradeType;
import tripous.TypeStore;
import tripous.data.*;

/** Defines receipts, payments and their cancellation modules. */
final class RegistryPayment {
    //  ● List and detail definitions
    /** Defines the shared payment filters and column types. */
    private static void configureList(SelectDef select) {
        select.addFilter("Code", "Code", DataFieldType.String);
        select.addFilter("PaymentDate", "PaymentDate", DataFieldType.Date);
        select.addFilter("Person__Code", "Person__Code", DataFieldType.String);
        select.addFilter("Person__Name", "Person__Name", DataFieldType.String);
        select.addFilter("TradeStatus", "TradeStatus", DataFieldType.String);
        select.addFilter("Amount", "Amount", DataFieldType.Decimal);
        select.addFilter("CancelledPayment__Code", "CancelledPayment__Code", DataFieldType.String);
        select.addFilter("CancellationPayment__Code", "CancellationPayment__Code", DataFieldType.String);
        select.addFilter("CreatedBy", "CreatedBy", DataFieldType.String);
        select.addFilter("ModifiedBy", "ModifiedBy", DataFieldType.String);
        select.addFilter("PostedBy", "PostedBy", DataFieldType.String);
        select.addFilter("CancelledBy", "CancelledBy", DataFieldType.String);
        select.columnTypes().put("Id", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("DocumentTypeId", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("Code", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("TradeTypeId", EnumSet.of(DataColumnType.Integer));
        select.columnTypes().put("TradeType", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("PartnerTradeTypeId", EnumSet.of(DataColumnType.Integer));
        select.columnTypes().put("PartnerTradeType", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("StatusId", EnumSet.of(DataColumnType.Integer));
        select.columnTypes().put("TradeStatus", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("PersonId", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("PaymentMethodId", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("CashAccountId", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("CompanyBankAccountId", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("CurrencyId", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("ExchangeRate", EnumSet.of(DataColumnType.Decimal));
        select.columnTypes().put("PaymentDate", EnumSet.of(DataColumnType.Date));
        select.columnTypes().put("PostingDate", EnumSet.of(DataColumnType.Date));
        select.columnTypes().put("Amount", EnumSet.of(DataColumnType.Currency));
        select.columnTypes().put("IsLocked", EnumSet.of(DataColumnType.Boolean));
        select.columnTypes().put("IsCancelled", EnumSet.of(DataColumnType.Boolean));
        select.columnTypes().put("SettledAmount", EnumSet.of(DataColumnType.Currency));
        select.columnTypes().put("UnappliedAmount", EnumSet.of(DataColumnType.Currency));
        select.columnTypes().put("ExternalRef", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("CancelledPaymentId", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("CancelledPayment__Code", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("CancellationPaymentId", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("CancellationPayment__Code", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("CreatedAt", EnumSet.of(DataColumnType.DateTime));
        select.columnTypes().put("CreatedBy", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("ModifiedAt", EnumSet.of(DataColumnType.DateTime));
        select.columnTypes().put("ModifiedBy", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("PostedAt", EnumSet.of(DataColumnType.DateTime));
        select.columnTypes().put("PostedBy", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("CancelledAt", EnumSet.of(DataColumnType.DateTime));
        select.columnTypes().put("CancelledBy", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("DocumentType__Code", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("DocumentType__Name", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("Person__Code", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("Person__Name", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("Person__Title", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("PaymentMethod__Code", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("PaymentMethod__Name", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("CashAccount__Code", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("CashAccount__Name", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("CompanyBankAccount__Code", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("CompanyBankAccount__Name", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("Currency__Code", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("Currency__Name", EnumSet.of(DataColumnType.Text));
    }
    /** Links each settlement to an invoice movement selected in the payment context. */
    private static void addSettlements(TableDef tbl) {
        var tblLines = tbl.addDetail("PaymentSettlement", "Id", "PaymentId");
        tblLines.setTitleKey("Settlements");
        tblLines.addId();
        tblLines.addString("PaymentId", 40, null, null, EnumSet.of(FieldFlags.Hidden, FieldFlags.Required));
        tblLines.addInteger("DisplayOrder", null, null, EnumSet.of(FieldFlags.ReadOnlyUI)).setDefaultValue("0");
        tblLines.addString("FinanceMovementId", 40, null, "Invoice", EnumSet.of(FieldFlags.Required))
                .setLocator("PaymentSettlementFinanceMovement");
        var tblMovement = tblLines.addJoin("FinanceMovementId", "FinanceMovement", "FinanceMovement", "Id");
        tblMovement.addString("DocumentCode", 40);
        tblLines.addDecimal("Amount", null, 4).setDefaultValue("0");
        tblLines.addString("Remarks", 512);
    }
    /** Registers one document type and limits its list to matching payments. */
    private static void registerPayment(String name, String title, String documentCode, String partner) {
        String sql = """
                select
                   Payment.Id,
                   Payment.DocumentTypeId,
                   Payment.Code,
                   Payment.TradeTypeId,
                   case
                      when Payment.TradeTypeId = 0 then 'None'
                      when Payment.TradeTypeId = 1 then 'Sales'
                      when Payment.TradeTypeId = 2 then 'Purchases'
                      when Payment.TradeTypeId = 3 then 'Warehouse'
                      when Payment.TradeTypeId = 4 then 'Financial'
                      when Payment.TradeTypeId = 5 then 'Accounting'
                      else ''
                   end as TradeType,
                   Payment.PartnerTradeTypeId,
                   case
                      when Payment.PartnerTradeTypeId = 0 then 'None'
                      when Payment.PartnerTradeTypeId = 1 then 'Sales'
                      when Payment.PartnerTradeTypeId = 2 then 'Purchases'
                      when Payment.PartnerTradeTypeId = 3 then 'Warehouse'
                      when Payment.PartnerTradeTypeId = 4 then 'Financial'
                      when Payment.PartnerTradeTypeId = 5 then 'Accounting'
                      else ''
                   end as PartnerTradeType,
                   Payment.StatusId,
                   case
                      when Payment.StatusId = 0 then 'None'
                      when Payment.StatusId = 1 then 'Draft'
                      when Payment.StatusId = 2 then 'Posted'
                      when Payment.StatusId = 3 then 'Cancelled'
                      when Payment.StatusId = 4 then 'Completed'
                      else ''
                   end as TradeStatus,
                   Payment.PersonId,
                   Payment.PaymentMethodId,
                   Payment.CashAccountId,
                   Payment.CompanyBankAccountId,
                   Payment.CurrencyId,
                   Payment.ExchangeRate,
                   Payment.PaymentDate,
                   Payment.PostingDate,
                   Payment.Amount,
                   Payment.IsLocked,
                   Payment.IsCancelled,
                   Payment.SettledAmount,
                   Payment.UnappliedAmount,
                   Payment.ExternalRef,
                   Payment.CancelledPaymentId,
                   Payment.CancellationPaymentId,
                   Payment.CreatedAt,
                   CreatedBy.UserName as CreatedBy,
                   Payment.ModifiedAt,
                   ModifiedBy.UserName as ModifiedBy,
                   Payment.PostedAt,
                   PostedBy.UserName as PostedBy,
                   Payment.CancelledAt,
                   CancelledBy.UserName as CancelledBy,
                   COALESCE(DocumentType.Code, '') as DocumentType__Code,
                   COALESCE(DocumentType.Name, '') as DocumentType__Name,
                   COALESCE(Person.Code, '') as Person__Code,
                   COALESCE(Person.Name, '') as Person__Name,
                   COALESCE(Person.Title, '') as Person__Title,
                   COALESCE(PaymentMethod.Code, '') as PaymentMethod__Code,
                   COALESCE(PaymentMethod.Name, '') as PaymentMethod__Name,
                   COALESCE(CashAccount.Code, '') as CashAccount__Code,
                   COALESCE(CashAccount.Name, '') as CashAccount__Name,
                   COALESCE(CompanyBankAccount.Code, '') as CompanyBankAccount__Code,
                   COALESCE(CompanyBankAccount.Name, '') as CompanyBankAccount__Name,
                   COALESCE(Currency.Code, '') as Currency__Code,
                   COALESCE(Currency.Name, '') as Currency__Name,
                   COALESCE(CancelledPayment.Code, '') as CancelledPayment__Code,
                   COALESCE(CancellationPayment.Code, '') as CancellationPayment__Code
                from
                  Payment
                    left join Payment CancelledPayment on CancelledPayment.Id = Payment.CancelledPaymentId
                    left join Payment CancellationPayment on CancellationPayment.Id = Payment.CancellationPaymentId
                    left join DocumentType DocumentType on DocumentType.Id = Payment.DocumentTypeId
                    left join Person Person on Person.Id = Payment.PersonId
                    left join PaymentMethod PaymentMethod on PaymentMethod.Id = Payment.PaymentMethodId
                    left join CashAccount CashAccount on CashAccount.Id = Payment.CashAccountId
                    left join CompanyBankAccount CompanyBankAccount on CompanyBankAccount.Id = Payment.CompanyBankAccountId
                    left join Currency Currency on Currency.Id = Payment.CurrencyId
                    left join %1$s CreatedBy on CreatedBy.Id = Payment.CreatedBy
                    left join %1$s ModifiedBy on ModifiedBy.Id = Payment.ModifiedBy
                    left join %1$s PostedBy on PostedBy.Id = Payment.PostedBy
                    left join %1$s CancelledBy on CancelledBy.Id = Payment.CancelledBy
                where DocumentType.Code = '%2$s'
                """.formatted(DbConfig.sysAppUserTableName(), documentCode);
        var module = DataRegistry.addModule(name, title, PaymentDataModule.class.getName(), sql);
        module.setCodeProvider("DRAFT-" + name);
        var tbl = module.table();
        tbl.setName("Payment");
        tbl.fieldGroups().addAll(List.of("Settlement", "Relations", "Audit", "Notes"));
        var required = EnumSet.of(FieldFlags.Required);
        var readOnly = EnumSet.of(FieldFlags.ReadOnlyUI);
        var requiredReadOnly = EnumSet.of(FieldFlags.Required, FieldFlags.ReadOnlyUI);
        tbl.addId();
        tbl.addString("DocumentTypeId", 40, null, "Document Type", requiredReadOnly).setLookupSource("DocumentType");
        tbl.addString("Code", 40, null, null, requiredReadOnly);
        tbl.addInteger("TradeTypeId", null, "Trade Type", requiredReadOnly).setLookupSource(TradeType.class.getSimpleName());
        tbl.addInteger("PartnerTradeTypeId", null, "Partner Trade Type", requiredReadOnly)
                .setLookupSource(TradeType.class.getSimpleName());
        tbl.addInteger("StatusId", null, "Status", requiredReadOnly).setLookupSource(TradeStatus.class.getSimpleName());
        tbl.addString("PersonId", 40, null, partner, required).setLocator(partner);
        var tblPerson = tbl.addJoin("PersonId", "Person", "Person", "Id");
        tblPerson.addString("Code", 40);
        tblPerson.addString("Name", 96);
        tbl.addString("PaymentMethodId", 40).setLookupSource("PaymentMethod");
        tbl.addString("CashAccountId", 40).setLookupSource("CashAccount");
        tbl.addString("CompanyBankAccountId", 40, null, "Bank Account").setLookupSource("CompanyBankAccount");
        tbl.addString("CurrencyId", 40, null, null, required).setLookupSource("Currency");
        tbl.addDecimal("ExchangeRate", null, 4, null, required).setDefaultValue("1");
        tbl.addDate("PaymentDate", null, null, required);
        tbl.addDate("PostingDate", null, null, readOnly);
        tbl.addDecimal("Amount", null, 4, null, required).setDefaultValue("0");
        tbl.addBoolean("IsLocked", null, null, readOnly).setDefaultValue("false");
        tbl.addBoolean("IsCancelled", null, null, readOnly).setDefaultValue("false");
        tbl.addDecimal("SettledAmount", "Settlement", 4, null, readOnly).setDefaultValue("0");
        tbl.addDecimal("UnappliedAmount", "Settlement", 4, null, readOnly).setDefaultValue("0");
        tbl.addString("ExternalRef", 96);
        tbl.addString("Remarks", 512, "Notes", null, EnumSet.of(FieldFlags.Memo));
        for (String alias : List.of("CancelledPayment", "CancellationPayment")) {
            String relationTitle = alias.equals("CancelledPayment") ? "Cancels Document" : "Cancelled By Document";
            tbl.addString(alias + "Id", 40, "Relations", relationTitle, readOnly).setLocator("Payment");
            tbl.addJoin(alias + "Id", "Payment", alias, "Id").addString("Code", 40);
        }
        for (String action : List.of("Created", "Modified", "Posted", "Cancelled")) {
            var flags = action.equals("Created") ? requiredReadOnly : readOnly;
            tbl.addDateTime(action + "At", "Audit", null, flags);
            tbl.addString(action + "By", 40, "Audit", null, flags).setLookupSource(DbConfig.sysAppUserTableName());
        }
        addSettlements(tbl);
        configureList(module.selectList().getFirst());
    }

    //  ● Construction
    /** Prevents construction of this utility class. */
    private RegistryPayment() {
    }

    //  ● Registration
    /** Registers the four payment modules in descriptor order. */
    static void registerPayments() {
        TypeStore.register(PaymentDataModule.class);
        registerPayment("CustomerReceipt", "Customer Receipts", "CUS-REC", "Customer");
        registerPayment("CustomerReceiptCancellation", "Customer Receipt Cancellations", "CUS-REC-CANCEL", "Customer");
        registerPayment("SupplierPayment", "Supplier Payments", "SUP-PAY", "Supplier");
        registerPayment("SupplierPaymentCancellation", "Supplier Payment Cancellations", "SUP-PAY-CANCEL", "Supplier");
    }
}
