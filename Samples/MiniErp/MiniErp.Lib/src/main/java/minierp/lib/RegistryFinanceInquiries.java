/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package minierp.lib;

import java.util.EnumSet;

import minierp.common.TradeType;
import tripous.data.*;

/** Defines financial balances and movements for version two. */
final class RegistryFinanceInquiries {
    //  ● Construction
    /** Prevents construction of this utility class. */
    private RegistryFinanceInquiries() {
    }

    //  ● Registration
    /** Registers the FinanceBalance module. */
    static void registerFinanceBalance() {
        String sql = """
                select
                   FinanceBalance.Id,
                   FinanceBalance.TradeTypeId,
                   case
                      when FinanceBalance.TradeTypeId = 0 then 'None'
                      when FinanceBalance.TradeTypeId = 1 then 'Sales'
                      when FinanceBalance.TradeTypeId = 2 then 'Purchases'
                      when FinanceBalance.TradeTypeId = 3 then 'Warehouse'
                      when FinanceBalance.TradeTypeId = 4 then 'Financial'
                      when FinanceBalance.TradeTypeId = 5 then 'Accounting'
                      else ''
                   end as TradeType,
                   FinanceBalance.CurrencyId,
                   FinanceBalance.PersonId,
                   FinanceBalance.CashAccountId,
                   FinanceBalance.CompanyBankAccountId,
                   FinanceBalance.Balance,
                   FinanceBalance.LastMovementDate,
                   FinanceBalance.LastMovementId,
                   Currency.Code as Currency__Code,
                   Currency.Name as Currency__Name,
                   Person.Code as Person__Code,
                   Person.Name as Person__Name,
                   Person.Title as Person__Title,
                   CashAccount.Code as CashAccount__Code,
                   CashAccount.Name as CashAccount__Name,
                   CompanyBankAccount.Code as CompanyBankAccount__Code,
                   CompanyBankAccount.Name as CompanyBankAccount__Name,
                   COALESCE(LastMovement.DocumentCode, '') as LastMovement__DocumentCode
                from
                  FinanceBalance
                    left join Currency Currency on Currency.Id = FinanceBalance.CurrencyId
                    left join Person Person on Person.Id = FinanceBalance.PersonId
                    left join CashAccount CashAccount on CashAccount.Id = FinanceBalance.CashAccountId
                    left join CompanyBankAccount CompanyBankAccount on CompanyBankAccount.Id = FinanceBalance.CompanyBankAccountId
                    left join FinanceMovement LastMovement on LastMovement.Id = FinanceBalance.LastMovementId
                """;
        var module = DataRegistry.addModule("FinanceBalance", "Finance Balances", null, sql);
        var tblTop = module.table();
        tblTop.setName("FinanceBalance");
        tblTop.setKeyField("Id");
        tblTop.setUiVisible(false);
        tblTop.addId("Id").setNullable(false);
        tblTop.addInteger("TradeTypeId", null, null, EnumSet.of(FieldFlags.Required, FieldFlags.ReadOnlyUI))
                .setNullable(false).setDefaultValue("0").setLookupSource(TradeType.class.getSimpleName());
        tblTop.addString("CurrencyId", 40, null, null, EnumSet.of(FieldFlags.Required, FieldFlags.ReadOnlyUI))
                .setNullable(false).setLookupSource("Currency");
        tblTop.addString("PersonId", 40, null, null, EnumSet.of(FieldFlags.ReadOnlyUI))
                .setNullable(true).setLookupSource("Person");
        tblTop.addString("CashAccountId", 40, null, null, EnumSet.of(FieldFlags.ReadOnlyUI))
                .setNullable(true).setLookupSource("CashAccount");
        tblTop.addString("CompanyBankAccountId", 40, null, null, EnumSet.of(FieldFlags.ReadOnlyUI))
                .setNullable(true).setLookupSource("CompanyBankAccount");
        tblTop.addDecimal("Balance", null, 4, null, EnumSet.of(FieldFlags.Required, FieldFlags.ReadOnlyUI))
                .setNullable(false).setDefaultValue("0");
        tblTop.addDate("LastMovementDate", null, null, EnumSet.of(FieldFlags.ReadOnlyUI)).setNullable(true);
        tblTop.addString("LastMovementId", 40, null, "Last Movement", EnumSet.of(FieldFlags.ReadOnlyUI))
                .setNullable(true).setLocator("FinanceMovement");
        var tblLastMovement = tblTop.addJoin("LastMovementId", "FinanceMovement", "LastMovement", "Id");
        tblLastMovement.addId("Id").setNullable(false);
        tblLastMovement.addString("DocumentCode", 40, null, null, EnumSet.of(FieldFlags.Required, FieldFlags.ReadOnlyUI))
                .setNullable(false);
        var select = module.selectList().getFirst();
        select.addFilter("Balance", "Balance", DataFieldType.Decimal);
        select.addFilter("CashAccount__Code", "CashAccount__Code", DataFieldType.String);
        select.addFilter("CashAccount__Name", "CashAccount__Name", DataFieldType.String);
        select.addFilter("CompanyBankAccount__Code", "CompanyBankAccount__Code", DataFieldType.String);
        select.addFilter("CompanyBankAccount__Name", "CompanyBankAccount__Name", DataFieldType.String);
        select.addFilter("Currency__Code", "Currency__Code", DataFieldType.String);
        select.addFilter("Currency__Name", "Currency__Name", DataFieldType.String);
        select.addFilter("LastMovementDate", "LastMovementDate", DataFieldType.Date);
        select.addFilter("Person__Code", "Person__Code", DataFieldType.String);
        select.addFilter("Person__Name", "Person__Name", DataFieldType.String);
        select.addFilter("Person__Title", "Person__Title", DataFieldType.String);
        select.addFilter("TradeType", "TradeType", DataFieldType.String);
        select.addFilter("LastMovement__DocumentCode", "LastMovement__DocumentCode", DataFieldType.String);
        select.columnTypes().put("Id", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("TradeTypeId", EnumSet.of(DataColumnType.Integer));
        select.columnTypes().put("TradeType", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("CurrencyId", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("PersonId", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("CashAccountId", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("CompanyBankAccountId", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("Balance", EnumSet.of(DataColumnType.Currency));
        select.columnTypes().put("LastMovementDate", EnumSet.of(DataColumnType.Date));
        select.columnTypes().put("LastMovementId", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("LastMovement__DocumentCode", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("Currency__Code", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("Currency__Name", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("Person__Code", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("Person__Name", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("Person__Title", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("CashAccount__Code", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("CashAccount__Name", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("CompanyBankAccount__Code", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("CompanyBankAccount__Name", EnumSet.of(DataColumnType.Text));
    }
    /** Registers the FinanceMovement module. */
    static void registerFinanceMovement() {
        String sql = """
                select
                   FinanceMovement.Id,
                   FinanceMovement.TradeTypeId,
                   case
                      when FinanceMovement.TradeTypeId = 0 then 'None'
                      when FinanceMovement.TradeTypeId = 1 then 'Sales'
                      when FinanceMovement.TradeTypeId = 2 then 'Purchases'
                      when FinanceMovement.TradeTypeId = 3 then 'Warehouse'
                      when FinanceMovement.TradeTypeId = 4 then 'Financial'
                      when FinanceMovement.TradeTypeId = 5 then 'Accounting'
                      else ''
                   end as TradeType,
                   FinanceMovement.DocumentTypeId,
                   FinanceMovement.DocumentCode,
                   FinanceMovement.PersonId,
                   FinanceMovement.CashAccountId,
                   FinanceMovement.CompanyBankAccountId,
                   FinanceMovement.CurrencyId,
                   FinanceMovement.ExchangeRate,
                   FinanceMovement.MovementDate,
                   FinanceMovement.DocumentDate,
                   FinanceMovement.Direction,
                   FinanceMovement.Amount,
                   FinanceMovement.SourceModule,
                   FinanceMovement.SourceTable,
                   FinanceMovement.SourceId,
                   FinanceMovement.CancelledMovementId,
                   FinanceMovement.CancellationMovementId,
                   FinanceMovement.Remarks,
                   FinanceMovement.CreatedAt,
                   Creator.UserName as CreatedBy,
                   Person.Code as Person__Code,
                   Person.Name as Person__Name,
                   Person.Title as Person__Title,
                   CashAccount.Code as CashAccount__Code,
                   CashAccount.Name as CashAccount__Name,
                   CompanyBankAccount.Code as CompanyBankAccount__Code,
                   CompanyBankAccount.Name as CompanyBankAccount__Name,
                   Currency.Code as Currency__Code,
                   Currency.Name as Currency__Name,
                   DocumentType.Code as DocumentType__Code,
                   DocumentType.Name as DocumentType__Name,
                   COALESCE(CancelledMovement.DocumentCode, '') as CancelledMovement__DocumentCode,
                   COALESCE(CancellationMovement.DocumentCode, '') as CancellationMovement__DocumentCode
                from
                  FinanceMovement
                    left join FinanceMovement CancelledMovement on CancelledMovement.Id = FinanceMovement.CancelledMovementId
                    left join FinanceMovement CancellationMovement on CancellationMovement.Id = FinanceMovement.CancellationMovementId
                    left join Person Person on Person.Id = FinanceMovement.PersonId
                    left join CashAccount CashAccount on CashAccount.Id = FinanceMovement.CashAccountId
                    left join CompanyBankAccount CompanyBankAccount on CompanyBankAccount.Id = FinanceMovement.CompanyBankAccountId
                    left join Currency Currency on Currency.Id = FinanceMovement.CurrencyId
                    left join DocumentType DocumentType on DocumentType.Id = FinanceMovement.DocumentTypeId
                    left join %s Creator on Creator.Id = FinanceMovement.CreatedBy
                """.formatted(DbConfig.sysAppUserTableName());
        var module = DataRegistry.addModule("FinanceMovement", "Finance Movements", null, sql);
        var tblTop = module.table();
        tblTop.setName("FinanceMovement");
        tblTop.setKeyField("Id");
        tblTop.setUiVisible(false);
        tblTop.addId("Id").setNullable(false);
        tblTop.addInteger("TradeTypeId", null, null, EnumSet.of(FieldFlags.Required, FieldFlags.ReadOnlyUI))
                .setNullable(false).setDefaultValue("0").setLookupSource(TradeType.class.getSimpleName());
        tblTop.addString("DocumentTypeId", 40, null, null, EnumSet.of(FieldFlags.Required, FieldFlags.ReadOnlyUI))
                .setNullable(false).setLookupSource("DocumentType");
        tblTop.addString("DocumentCode", 40, null, null, EnumSet.of(FieldFlags.Required, FieldFlags.ReadOnlyUI))
                .setNullable(false);
        tblTop.addString("PersonId", 40, null, null, EnumSet.of(FieldFlags.ReadOnlyUI))
                .setNullable(true).setLookupSource("Person");
        tblTop.addString("CashAccountId", 40, null, null, EnumSet.of(FieldFlags.ReadOnlyUI))
                .setNullable(true).setLookupSource("CashAccount");
        tblTop.addString("CompanyBankAccountId", 40, null, null, EnumSet.of(FieldFlags.ReadOnlyUI))
                .setNullable(true).setLookupSource("CompanyBankAccount");
        tblTop.addString("CurrencyId", 40, null, null, EnumSet.of(FieldFlags.Required, FieldFlags.ReadOnlyUI))
                .setNullable(false).setLookupSource("Currency");
        tblTop.addDecimal("ExchangeRate", null, 4, null, EnumSet.of(FieldFlags.Required, FieldFlags.ReadOnlyUI))
                .setNullable(false).setDefaultValue("1");
        tblTop.addDate("MovementDate", null, null, EnumSet.of(FieldFlags.Required, FieldFlags.ReadOnlyUI))
                .setNullable(false);
        tblTop.addDate("DocumentDate", null, null, EnumSet.of(FieldFlags.Required, FieldFlags.ReadOnlyUI))
                .setNullable(false);
        tblTop.addInteger("Direction", null, null, EnumSet.of(FieldFlags.Required)).setNullable(false);
        tblTop.addDecimal("Amount", null, 4, null, EnumSet.of(FieldFlags.Required, FieldFlags.ReadOnlyUI))
                .setNullable(false).setDefaultValue("0");
        tblTop.addString("SourceModule", 64, null, null, EnumSet.of(FieldFlags.Required, FieldFlags.ReadOnlyUI))
                .setNullable(false);
        tblTop.addString("SourceTable", 64, null, null, EnumSet.of(FieldFlags.Required, FieldFlags.ReadOnlyUI))
                .setNullable(false);
        tblTop.addString("SourceId", 40, null, null,
                EnumSet.of(FieldFlags.Hidden, FieldFlags.Required, FieldFlags.ReadOnlyUI))
                .setNullable(false);
        tblTop.addString("CancelledMovementId", 40, null, "Cancels Movement", EnumSet.of(FieldFlags.ReadOnlyUI))
                .setNullable(true).setLocator("FinanceMovement");
        tblTop.addString("CancellationMovementId", 40, null, "Cancelled By Movement", EnumSet.of(FieldFlags.ReadOnlyUI))
                .setNullable(true).setLocator("FinanceMovement");
        tblTop.addString("Remarks", 512, null, null, EnumSet.of(FieldFlags.ReadOnlyUI)).setNullable(true);
        tblTop.addDateTime("CreatedAt", null, null, EnumSet.of(FieldFlags.Required, FieldFlags.ReadOnlyUI))
                .setNullable(false);
        tblTop.addString("CreatedBy", 40, null, null, EnumSet.of(FieldFlags.Required, FieldFlags.ReadOnlyUI))
                .setNullable(false).setLookupSource(DbConfig.sysAppUserTableName());
        var tblCancelledMovement = tblTop.addJoin("CancelledMovementId", "FinanceMovement", "CancelledMovement", "Id");
        tblCancelledMovement.addId("Id").setNullable(false);
        tblCancelledMovement.addString("DocumentCode", 40, null, null, EnumSet.of(FieldFlags.Required, FieldFlags.ReadOnlyUI))
                .setNullable(false);
        var tblCancellationMovement = tblTop.addJoin("CancellationMovementId", "FinanceMovement", "CancellationMovement", "Id");
        tblCancellationMovement.addId("Id").setNullable(false);
        tblCancellationMovement.addString("DocumentCode", 40, null, null, EnumSet.of(FieldFlags.Required, FieldFlags.ReadOnlyUI))
                .setNullable(false);
        var select = module.selectList().getFirst();
        select.addFilter("Amount", "Amount", DataFieldType.Decimal);
        select.addFilter("CashAccount__Code", "CashAccount__Code", DataFieldType.String);
        select.addFilter("CashAccount__Name", "CashAccount__Name", DataFieldType.String);
        select.addFilter("CompanyBankAccount__Code", "CompanyBankAccount__Code", DataFieldType.String);
        select.addFilter("CompanyBankAccount__Name", "CompanyBankAccount__Name", DataFieldType.String);
        select.addFilter("CreatedAt", "CreatedAt", DataFieldType.DateTime);
        select.addFilter("CreatedBy", "CreatedBy", DataFieldType.String);
        select.addFilter("Currency__Code", "Currency__Code", DataFieldType.String);
        select.addFilter("Currency__Name", "Currency__Name", DataFieldType.String);
        select.addFilter("Direction", "Direction", DataFieldType.Integer);
        select.addFilter("DocumentCode", "DocumentCode", DataFieldType.String);
        select.addFilter("DocumentDate", "DocumentDate", DataFieldType.Date);
        select.addFilter("DocumentType__Code", "DocumentType__Code", DataFieldType.String);
        select.addFilter("DocumentType__Name", "DocumentType__Name", DataFieldType.String);
        select.addFilter("ExchangeRate", "ExchangeRate", DataFieldType.Decimal);
        select.addFilter("MovementDate", "MovementDate", DataFieldType.Date);
        select.addFilter("Person__Code", "Person__Code", DataFieldType.String);
        select.addFilter("Person__Name", "Person__Name", DataFieldType.String);
        select.addFilter("Person__Title", "Person__Title", DataFieldType.String);
        select.addFilter("Remarks", "Remarks", DataFieldType.String);
        select.addFilter("SourceModule", "SourceModule", DataFieldType.String);
        select.addFilter("SourceTable", "SourceTable", DataFieldType.String);
        select.addFilter("TradeType", "TradeType", DataFieldType.String);
        select.addFilter("CancelledMovement__DocumentCode", "CancelledMovement__DocumentCode", DataFieldType.String);
        select.addFilter("CancellationMovement__DocumentCode", "CancellationMovement__DocumentCode", DataFieldType.String);
        select.columnTypes().put("Id", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("TradeTypeId", EnumSet.of(DataColumnType.Integer));
        select.columnTypes().put("TradeType", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("DocumentTypeId", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("DocumentCode", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("PersonId", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("CashAccountId", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("CompanyBankAccountId", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("CurrencyId", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("ExchangeRate", EnumSet.of(DataColumnType.Decimal));
        select.columnTypes().put("MovementDate", EnumSet.of(DataColumnType.Date));
        select.columnTypes().put("DocumentDate", EnumSet.of(DataColumnType.Date));
        select.columnTypes().put("Direction", EnumSet.of(DataColumnType.Integer));
        select.columnTypes().put("Amount", EnumSet.of(DataColumnType.Currency));
        select.columnTypes().put("SourceModule", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("SourceTable", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("SourceId", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("CancelledMovementId", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("CancelledMovement__DocumentCode", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("CancellationMovementId", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("CancellationMovement__DocumentCode", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("Remarks", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("CreatedAt", EnumSet.of(DataColumnType.DateTime));
        select.columnTypes().put("CreatedBy", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("Person__Code", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("Person__Name", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("Person__Title", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("CashAccount__Code", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("CashAccount__Name", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("CompanyBankAccount__Code", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("CompanyBankAccount__Name", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("Currency__Code", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("Currency__Name", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("DocumentType__Code", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("DocumentType__Name", EnumSet.of(DataColumnType.Text));
    }
}
