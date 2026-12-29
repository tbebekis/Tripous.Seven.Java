/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package minierp.lib;

import java.util.EnumSet;

import minierp.common.AccountType;
import minierp.common.NormalBalance;
import tripous.data.*;

/** Defines the chart of accounts for version two. */
final class RegistryAccount {
    //  ● Construction
    /** Prevents construction of this utility class. */
    private RegistryAccount() {
    }

    //  ● Registration
    /** Registers the Account module. */
    static void registerAccount() {
        String sql = """
                select
                   Account.Id,
                   Account.Code,
                   Account.Name,
                   Account.ParentAccountId,
                   Account.AccountTypeId,
                   case
                      when Account.AccountTypeId = 0 then 'None'
                      when Account.AccountTypeId = 1 then 'Asset'
                      when Account.AccountTypeId = 2 then 'Liability'
                      when Account.AccountTypeId = 3 then 'Equity'
                      when Account.AccountTypeId = 4 then 'Revenue'
                      when Account.AccountTypeId = 5 then 'Expense'
                      else ''
                   end as AccountType,
                   Account.NormalBalanceId,
                   case
                      when Account.NormalBalanceId = 0 then 'None'
                      when Account.NormalBalanceId = 1 then 'Debit'
                      when Account.NormalBalanceId = 2 then 'Credit'
                      else ''
                   end as NormalBalance,
                   Account.IsPosting,
                   Account.IsActive,
                   COALESCE(ParentAccount.Code, '') as ParentAccount__Code,
                   COALESCE(ParentAccount.Name, '') as ParentAccount__Name
                from
                  Account
                    left join Account ParentAccount on ParentAccount.Id = Account.ParentAccountId
                order by Account.Code
                """;
        var module = DataRegistry.addModule("Account", "Accounts", null, sql);
        var tblTop = module.table();
        tblTop.setName("Account");
        tblTop.setKeyField("Id");
        tblTop.addId("Id").setNullable(false);
        tblTop.addString("Code", 40, null, null, EnumSet.of(FieldFlags.Required, FieldFlags.ReadOnlyEdit))
                .setNullable(false);
        tblTop.addString("Name", 96, null, null, EnumSet.of(FieldFlags.Required)).setNullable(false);
        tblTop.addString("ParentAccountId", 40, null, "Parent Account").setLookupSource("AccountParent");
        tblTop.addInteger("AccountTypeId", null, "AccountType", EnumSet.of(FieldFlags.Required))
                .setNullable(false).setLookupSource(AccountType.class.getSimpleName());
        tblTop.addInteger("NormalBalanceId", null, "NormalBalance", EnumSet.of(FieldFlags.Required))
                .setNullable(false).setLookupSource(NormalBalance.class.getSimpleName());
        tblTop.addBoolean("IsPosting", null, null, EnumSet.of(FieldFlags.Required))
                .setNullable(false).setDefaultValue("true");
        tblTop.addBoolean("IsActive", null, null, EnumSet.of(FieldFlags.Required))
                .setNullable(false).setDefaultValue("true");
        tblTop.addTextBlob("Remarks").setNullable(true).setLargeMemo();
        var select = module.selectList().getFirst();
        select.addFilter("Name", "Name", DataFieldType.String);
        select.addFilter("AccountType", "AccountType", DataFieldType.String);
        select.addFilter("Code", "Code", DataFieldType.String);
        select.addFilter("IsActive", "IsActive", DataFieldType.Boolean);
        select.addFilter("IsPosting", "IsPosting", DataFieldType.Boolean);
        select.addFilter("NormalBalance", "NormalBalance", DataFieldType.String);
        select.addFilter("ParentAccount__Code", "ParentAccount__Code", DataFieldType.String);
        select.addFilter("ParentAccount__Name", "ParentAccount__Name", DataFieldType.String);
        select.columnTypes().put("Id", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("Code", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("Name", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("ParentAccountId", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("ParentAccount__Code", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("ParentAccount__Name", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("AccountTypeId", EnumSet.of(DataColumnType.Integer));
        select.columnTypes().put("AccountType", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("NormalBalanceId", EnumSet.of(DataColumnType.Integer));
        select.columnTypes().put("NormalBalance", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("IsPosting", EnumSet.of(DataColumnType.Boolean));
        select.columnTypes().put("IsActive", EnumSet.of(DataColumnType.Boolean));
    }
}
