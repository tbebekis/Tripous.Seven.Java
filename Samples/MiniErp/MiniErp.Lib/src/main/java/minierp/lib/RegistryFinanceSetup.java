/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package minierp.lib;

import java.util.EnumSet;

import tripous.data.*;

/** Defines the version-one finance setup descriptors. */
final class RegistryFinanceSetup {
    //  ● Construction
    /** Prevents construction of this utility class. */
    private RegistryFinanceSetup() {
    }

    //  ● Registration
    /** Registers cash accounts. */
    static void registerCashAccount() {
        String sql = """
                select
                   CashAccount.Id,
                   CashAccount.Code,
                   CashAccount.Name,
                   CashAccount.CurrencyId,
                   CashAccount.CompanyBranchId,
                   CashAccount.Balance,
                   CashAccount.IsActive,
                   Currency.Code as Currency__Code,
                   Currency.Name as Currency__Name,
                   CompanyBranch.Code as CompanyBranch__Code,
                   CompanyBranch.Name as CompanyBranch__Name
                from
                  CashAccount
                    left join Currency Currency on Currency.Id = CashAccount.CurrencyId
                    left join CompanyBranch CompanyBranch on CompanyBranch.Id = CashAccount.CompanyBranchId
                """;
        var module = DataRegistry.addModule("CashAccount", "Cash Accounts", null, sql);
        module.setCodeProvider("CashAccount");
        var tblTop = module.table();
        tblTop.setName("CashAccount");
        tblTop.setKeyField("Id");
        tblTop.addId("Id").setNullable(false);
        tblTop.addString("Code", 40, null, null, EnumSet.of(FieldFlags.Required, FieldFlags.ReadOnlyEdit, FieldFlags.ReadOnlyUI))
                .setNullable(false);
        tblTop.addString("Name", 96, null, null, EnumSet.of(FieldFlags.Required)).setNullable(false);
        tblTop.addString("CurrencyId", 40, null, null, EnumSet.of(FieldFlags.Required))
                .setNullable(false).setLookupSource("Currency");
        tblTop.addString("CompanyBranchId", 40).setNullable(true).setLookupSource("CompanyBranch");
        tblTop.addDecimal("Balance", null, 4).setNullable(true);
        tblTop.addBoolean("IsActive", null, null, EnumSet.of(FieldFlags.Required))
                .setNullable(false).setDefaultValue("true");
        tblTop.addTextBlob("Notes").setNullable(true).setLargeMemo();
        var select = module.selectList().getFirst();
        select.addFilter("Name", "Name", DataFieldType.String);
        select.addFilter("Balance", "Balance", DataFieldType.Decimal);
        select.addFilter("Code", "Code", DataFieldType.String);
        select.addFilter("CompanyBranch__Code", "CompanyBranch__Code", DataFieldType.String);
        select.addFilter("CompanyBranch__Name", "CompanyBranch__Name", DataFieldType.String);
        select.addFilter("Currency__Code", "Currency__Code", DataFieldType.String);
        select.addFilter("Currency__Name", "Currency__Name", DataFieldType.String);
        select.addFilter("IsActive", "IsActive", DataFieldType.Boolean);
        select.columnTypes().put("Id", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("Code", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("Name", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("CurrencyId", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("CompanyBranchId", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("Balance", EnumSet.of(DataColumnType.Currency));
        select.columnTypes().put("IsActive", EnumSet.of(DataColumnType.Boolean));
        select.columnTypes().put("Currency__Code", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("Currency__Name", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("CompanyBranch__Code", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("CompanyBranch__Name", EnumSet.of(DataColumnType.Text));
    }
    /** Registers fiscal years. */
    static void registerFiscalYear() {
        String sql = """
                select
                   FiscalYear.Id,
                   FiscalYear.Code,
                   FiscalYear.Name,
                   FiscalYear.StartDate,
                   FiscalYear.EndDate,
                   FiscalYear.IsActive,
                   FiscalYear.IsClosed
                from
                  FiscalYear
                """;
        var module = DataRegistry.addModule("FiscalYear", "Fiscal Years", null, sql);
        var tblTop = module.table();
        tblTop.setName("FiscalYear");
        tblTop.setKeyField("Id");
        tblTop.addId("Id").setNullable(false);
        tblTop.addString("Code", 40, null, null, EnumSet.of(FieldFlags.Required, FieldFlags.ReadOnlyEdit))
                .setNullable(false);
        tblTop.addString("Name", 96, null, null, EnumSet.of(FieldFlags.Required)).setNullable(false);
        tblTop.addDate("StartDate", null, null, EnumSet.of(FieldFlags.Required)).setNullable(false);
        tblTop.addDate("EndDate", null, null, EnumSet.of(FieldFlags.Required)).setNullable(false);
        tblTop.addBoolean("IsActive", null, null, EnumSet.of(FieldFlags.Required))
                .setNullable(false).setDefaultValue("true");
        tblTop.addBoolean("IsClosed", null, null, EnumSet.of(FieldFlags.Required))
                .setNullable(false).setDefaultValue("false");
        tblTop.addTextBlob("Remarks").setNullable(true);
        var select = module.selectList().getFirst();
        select.addFilter("Name", "Name", DataFieldType.String);
        select.addFilter("Code", "Code", DataFieldType.String);
        select.addFilter("EndDate", "EndDate", DataFieldType.Date);
        select.addFilter("IsActive", "IsActive", DataFieldType.Boolean);
        select.addFilter("IsClosed", "IsClosed", DataFieldType.Boolean);
        select.addFilter("StartDate", "StartDate", DataFieldType.Date);
        select.columnTypes().put("Id", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("Code", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("Name", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("StartDate", EnumSet.of(DataColumnType.Date));
        select.columnTypes().put("EndDate", EnumSet.of(DataColumnType.Date));
        select.columnTypes().put("IsActive", EnumSet.of(DataColumnType.Boolean));
        select.columnTypes().put("IsClosed", EnumSet.of(DataColumnType.Boolean));
        var tblFiscalPeriod = tblTop.addDetail("FiscalPeriod", "Id", "YearId");
        tblFiscalPeriod.setKeyField("Id");
        tblFiscalPeriod.addId("Id").setNullable(false);
        tblFiscalPeriod.addString("YearId", 40, null, null, EnumSet.of(FieldFlags.Required, FieldFlags.Hidden))
                .setNullable(false);
        tblFiscalPeriod.addString("Code", 40, null, null, EnumSet.of(FieldFlags.Required, FieldFlags.ReadOnlyEdit))
                .setNullable(false);
        tblFiscalPeriod.addString("Name", 96, null, null, EnumSet.of(FieldFlags.Required)).setNullable(false);
        tblFiscalPeriod.addInteger("PeriodNo", null, null, EnumSet.of(FieldFlags.Required)).setNullable(false);
        tblFiscalPeriod.addDate("StartDate", null, null, EnumSet.of(FieldFlags.Required)).setNullable(false);
        tblFiscalPeriod.addDate("EndDate", null, null, EnumSet.of(FieldFlags.Required)).setNullable(false);
        tblFiscalPeriod.addBoolean("IsClosed", null, null, EnumSet.of(FieldFlags.Required))
                .setNullable(false).setDefaultValue("false");
        tblFiscalPeriod.addTextBlob("Remarks").setNullable(true);
    }
}
