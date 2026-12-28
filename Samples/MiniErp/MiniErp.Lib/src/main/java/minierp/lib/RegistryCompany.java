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

/** Defines the version-one Company module and its detail tables. */
final class RegistryCompany {
    //  ● List query
    /** Defines filters and column types for the projected fields. */
    private static void configureList(SelectDef select) {
        select.addFilter("Name", "Name", DataFieldType.String);
        select.addFilter("AddressLine1", "AddressLine1", DataFieldType.String);
        select.addFilter("AddressLine2", "AddressLine2", DataFieldType.String);
        select.addFilter("City", "City", DataFieldType.String);
        select.addFilter("Code", "Code", DataFieldType.String);
        select.addFilter("Country__Code", "Country__Code", DataFieldType.String);
        select.addFilter("Country__Name", "Country__Name", DataFieldType.String);
        select.addFilter("Currency__Code", "Currency__Code", DataFieldType.String);
        select.addFilter("Currency__Name", "Currency__Name", DataFieldType.String);
        select.addFilter("Email", "Email", DataFieldType.String);
        select.addFilter("Phone", "Phone", DataFieldType.String);
        select.addFilter("PostalCode", "PostalCode", DataFieldType.String);
        select.addFilter("TaxNumber", "TaxNumber", DataFieldType.String);
        select.addFilter("TaxOffice__Code", "TaxOffice__Code", DataFieldType.String);
        select.addFilter("TaxOffice__Name", "TaxOffice__Name", DataFieldType.String);
        select.addFilter("Title", "Title", DataFieldType.String);
        select.addFilter("Website", "Website", DataFieldType.String);
        select.columnTypes().put("Id", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("Code", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("Name", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("Title", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("TaxNumber", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("TaxOfficeId", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("CountryId", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("CurrencyId", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("AddressLine1", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("AddressLine2", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("City", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("PostalCode", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("Phone", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("Email", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("Website", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("TaxOffice__Code", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("TaxOffice__Name", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("Country__Code", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("Country__Name", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("Currency__Code", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("Currency__Name", EnumSet.of(DataColumnType.Text));
    }

    //  ● Detail tables
    /** Defines the CompanyBranch detail. */
    private static void addCompanyBranch(TableDef tblTop) {
        var tblCompanyBranch = tblTop.addDetail("CompanyBranch", "Id", "CompanyId");
        tblCompanyBranch.setKeyField("Id");
        tblCompanyBranch.addId("Id").setNullable(false);
        tblCompanyBranch.addString("CompanyId", 40, null, null, EnumSet.of(FieldFlags.Required))
                .setNullable(false);
        tblCompanyBranch.addString("Code", 40, null, null, EnumSet.of(FieldFlags.Required, FieldFlags.ReadOnlyEdit))
                .setNullable(false);
        tblCompanyBranch.addString("Name", 96, null, null, EnumSet.of(FieldFlags.Required)).setNullable(false);
        tblCompanyBranch.addString("AddressLine1", 160).setNullable(true);
        tblCompanyBranch.addString("AddressLine2", 160).setNullable(true);
        tblCompanyBranch.addString("City", 96).setNullable(true);
        tblCompanyBranch.addString("PostalCode", 16).setNullable(true);
        tblCompanyBranch.addString("CountryId", 40, null, null, EnumSet.of(FieldFlags.Required))
                .setNullable(false).setLookupSource("Country");
        tblCompanyBranch.addString("Phone", 32).setNullable(true);
        tblCompanyBranch.addString("Email", 96).setNullable(true);
        tblCompanyBranch.addBoolean("IsPrimary", null, null, EnumSet.of(FieldFlags.Required))
                .setNullable(false).setDefaultValue("false");
        tblCompanyBranch.addBoolean("IsActive", null, null, EnumSet.of(FieldFlags.Required))
                .setNullable(false).setDefaultValue("true");
    }
    /** Defines the CompanyBankAccount detail. */
    private static void addCompanyBankAccount(TableDef tblTop) {
        var tblCompanyBankAccount = tblTop.addDetail("CompanyBankAccount", "Id", "CompanyId");
        tblCompanyBankAccount.setKeyField("Id");
        tblCompanyBankAccount.addId("Id").setNullable(false);
        tblCompanyBankAccount.addString("CompanyId", 40, null, null, EnumSet.of(FieldFlags.Required))
                .setNullable(false);
        tblCompanyBankAccount.addString("Code", 40, null, null, EnumSet.of(FieldFlags.Required, FieldFlags.ReadOnlyEdit))
                .setNullable(false);
        tblCompanyBankAccount.addString("Name", 96, null, null, EnumSet.of(FieldFlags.Required))
                .setNullable(false);
        tblCompanyBankAccount.addString("BankName", 96, null, null, EnumSet.of(FieldFlags.Required))
                .setNullable(false);
        tblCompanyBankAccount.addString("Iban", 40, null, null, EnumSet.of(FieldFlags.Required))
                .setNullable(false);
        tblCompanyBankAccount.addString("SwiftBic", 16).setNullable(true);
        tblCompanyBankAccount.addString("CurrencyId", 40, null, null, EnumSet.of(FieldFlags.Required))
                .setNullable(false).setLookupSource("Currency");
        tblCompanyBankAccount.addBoolean("IsDefault", null, null, EnumSet.of(FieldFlags.Required))
                .setNullable(false).setDefaultValue("false");
        tblCompanyBankAccount.addBoolean("IsActive", null, null, EnumSet.of(FieldFlags.Required))
                .setNullable(false).setDefaultValue("true");
    }

    //  ● Construction
    /** Prevents construction of this utility class. */
    private RegistryCompany() {
    }

    //  ● Registration
    /** Registers the Company module and its list query. */
    static void registerCompany() {
        String sql = """
                select
                   Company.Id,
                   Company.Code,
                   Company.Name,
                   Company.Title,
                   Company.TaxNumber,
                   Company.TaxOfficeId,
                   Company.CountryId,
                   Company.CurrencyId,
                   Company.AddressLine1,
                   Company.AddressLine2,
                   Company.City,
                   Company.PostalCode,
                   Company.Phone,
                   Company.Email,
                   Company.Website,
                   COALESCE(TaxOffice.Code, '') as TaxOffice__Code,
                   COALESCE(TaxOffice.Name, '') as TaxOffice__Name,
                   COALESCE(Country.Code, '') as Country__Code,
                   COALESCE(Country.Name, '') as Country__Name,
                   COALESCE(Currency.Code, '') as Currency__Code,
                   COALESCE(Currency.Name, '') as Currency__Name
                from
                  Company
                    left join TaxOffice TaxOffice on TaxOffice.Id = Company.TaxOfficeId
                    left join Country Country on Country.Id = Company.CountryId
                    left join Currency Currency on Currency.Id = Company.CurrencyId
                """;
        var module = DataRegistry.addOrUpdateModule("Company", null, null, sql);
        if (!module.table().fields().isEmpty()) {
            return;
        }
        module.setCodeProvider("Company");
        var tblTop = module.table();
        tblTop.setName("Company");
        tblTop.setKeyField("Id");
        tblTop.addId("Id").setNullable(false);
        tblTop.addString("Code", 40, null, null, EnumSet.of(FieldFlags.Required, FieldFlags.ReadOnlyEdit, FieldFlags.ReadOnlyUI))
                .setNullable(false);
        tblTop.addString("Name", 96, null, null, EnumSet.of(FieldFlags.Required)).setNullable(false);
        tblTop.addString("Title", 160).setNullable(true);
        tblTop.addString("TaxNumber", 32, null, null, EnumSet.of(FieldFlags.Required)).setNullable(false);
        tblTop.addString("TaxOfficeId", 40).setNullable(true).setLookupSource("TaxOffice");
        tblTop.addString("CountryId", 40).setNullable(true).setLookupSource("Country");
        tblTop.addString("CurrencyId", 40).setNullable(true).setLookupSource("Currency");
        tblTop.addString("AddressLine1", 160).setNullable(true);
        tblTop.addString("AddressLine2", 160).setNullable(true);
        tblTop.addString("City", 96).setNullable(true);
        tblTop.addString("PostalCode", 16).setNullable(true);
        tblTop.addString("Phone", 32).setNullable(true);
        tblTop.addString("Email", 96).setNullable(true);
        tblTop.addString("Website", 96).setNullable(true);
        configureList(module.selectList().getFirst());
        addCompanyBranch(tblTop);
        addCompanyBankAccount(tblTop);
    }
}
