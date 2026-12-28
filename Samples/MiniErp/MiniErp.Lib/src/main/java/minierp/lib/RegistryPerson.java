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

import tripous.data.*;

/** Defines the version-one Person module and its detail tables. */
final class RegistryPerson {
    //  ● List query
    /** Defines filters and column types for the projected fields. */
    private static void configureList(SelectDef select) {
        select.addFilter("Name", "Name", DataFieldType.String);
        select.addFilter("AddressLine1", "AddressLine1", DataFieldType.String);
        select.addFilter("AddressLine2", "AddressLine2", DataFieldType.String);
        select.addFilter("City", "City", DataFieldType.String);
        select.addFilter("Code", "Code", DataFieldType.String);
        select.addFilter("ContactPerson", "ContactPerson", DataFieldType.String);
        select.addFilter("Country__Code", "Country__Code", DataFieldType.String);
        select.addFilter("Country__Name", "Country__Name", DataFieldType.String);
        select.addFilter("Currency__Code", "Currency__Code", DataFieldType.String);
        select.addFilter("Currency__Name", "Currency__Name", DataFieldType.String);
        select.addFilter("Email", "Email", DataFieldType.String);
        select.addFilter("IsActive", "IsActive", DataFieldType.Boolean);
        select.addFilter("IsCompany", "IsCompany", DataFieldType.Boolean);
        select.addFilter("Language__Code", "Language__Code", DataFieldType.String);
        select.addFilter("Language__Name", "Language__Name", DataFieldType.String);
        select.addFilter("Mobile", "Mobile", DataFieldType.String);
        select.addFilter("Phone", "Phone", DataFieldType.String);
        select.addFilter("PostalCode", "PostalCode", DataFieldType.String);
        select.addFilter("TaxBusinessGroup__Code", "TaxBusinessGroup__Code", DataFieldType.String);
        select.addFilter("TaxBusinessGroup__Name", "TaxBusinessGroup__Name", DataFieldType.String);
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
        select.columnTypes().put("TaxBusinessGroupId", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("CountryId", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("CurrencyId", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("LanguageId", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("AddressLine1", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("AddressLine2", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("City", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("PostalCode", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("Phone", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("Mobile", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("Email", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("Website", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("ContactPerson", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("IsCompany", EnumSet.of(DataColumnType.Boolean));
        select.columnTypes().put("IsActive", EnumSet.of(DataColumnType.Boolean));
        select.columnTypes().put("TaxOffice__Code", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("TaxOffice__Name", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("TaxBusinessGroup__Code", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("TaxBusinessGroup__Name", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("Country__Code", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("Country__Name", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("Currency__Code", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("Currency__Name", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("Language__Code", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("Language__Name", EnumSet.of(DataColumnType.Text));
    }

    //  ● Detail tables
    /** Defines the PersonRole detail. */
    private static void addPersonRole(TableDef tblTop) {
        var tblPersonRole = tblTop.addDetail("PersonRole", "Id", "PersonId");
        tblPersonRole.setKeyField("Id");
        tblPersonRole.addId("Id").setNullable(false);
        tblPersonRole.addString("PersonId", 40, null, null, EnumSet.of(FieldFlags.Required)).setNullable(false);
        tblPersonRole.addString("RoleTypeId", 40, null, null, EnumSet.of(FieldFlags.Required))
                .setNullable(false).setLookupSource("PersonRoleType");
        tblPersonRole.addTextBlob("Remarks").setNullable(true);
    }
    /** Defines the PersonAddress detail. */
    private static void addPersonAddress(TableDef tblTop) {
        var tblPersonAddress = tblTop.addDetail("PersonAddress", "Id", "PersonId");
        tblPersonAddress.setKeyField("Id");
        tblPersonAddress.addId("Id").setNullable(false);
        tblPersonAddress.addString("PersonId", 40, null, null, EnumSet.of(FieldFlags.Required))
                .setNullable(false);
        tblPersonAddress.addInteger("AddressTypeId", null, null, EnumSet.of(FieldFlags.Required))
                .setNullable(false).setLookupSource(AddressType.class.getSimpleName());
        tblPersonAddress.addString("Name", 96).setNullable(true);
        tblPersonAddress.addString("CountryId", 40).setNullable(true).setLookupSource("Country");
        tblPersonAddress.addString("Region", 96).setNullable(true);
        tblPersonAddress.addString("City", 96).setNullable(true);
        tblPersonAddress.addString("PostalCode", 40).setNullable(true);
        tblPersonAddress.addString("AddressLine1", 96).setNullable(true);
        tblPersonAddress.addString("AddressLine2", 96).setNullable(true);
        tblPersonAddress.addBoolean("IsDefault", null, null, EnumSet.of(FieldFlags.Required))
                .setNullable(false).setDefaultValue("false");
        tblPersonAddress.addTextBlob("Notes").setNullable(true).setLargeMemo();
    }
    /** Defines the PersonContact detail. */
    private static void addPersonContact(TableDef tblTop) {
        var tblPersonContact = tblTop.addDetail("PersonContact", "Id", "PersonId");
        tblPersonContact.setKeyField("Id");
        tblPersonContact.addId("Id").setNullable(false);
        tblPersonContact.addString("PersonId", 40, null, null, EnumSet.of(FieldFlags.Required))
                .setNullable(false);
        tblPersonContact.addString("ContactTypeId", 40, null, null, EnumSet.of(FieldFlags.Required))
                .setNullable(false).setLookupSource("ContactType");
        tblPersonContact.addString("Name", 96, null, null, EnumSet.of(FieldFlags.Required)).setNullable(false);
        tblPersonContact.addString("JobTitle", 96).setNullable(true);
        tblPersonContact.addString("Phone", 40).setNullable(true);
        tblPersonContact.addString("Mobile", 40).setNullable(true);
        tblPersonContact.addString("Email", 96).setNullable(true);
        tblPersonContact.addBoolean("IsDefault", null, null, EnumSet.of(FieldFlags.Required))
                .setNullable(false).setDefaultValue("false");
        tblPersonContact.addTextBlob("Notes").setNullable(true).setLargeMemo();
    }
    /** Defines the PersonBankAccount detail. */
    private static void addPersonBankAccount(TableDef tblTop) {
        var tblPersonBankAccount = tblTop.addDetail("PersonBankAccount", "Id", "PersonId");
        tblPersonBankAccount.setKeyField("Id");
        tblPersonBankAccount.addId("Id").setNullable(false);
        tblPersonBankAccount.addString("PersonId", 40, null, null, EnumSet.of(FieldFlags.Required))
                .setNullable(false);
        tblPersonBankAccount.addString("BankId", 40, null, null, EnumSet.of(FieldFlags.Required))
                .setNullable(false).setLookupSource("Bank");
        tblPersonBankAccount.addString("Name", 96, null, null, EnumSet.of(FieldFlags.Required))
                .setNullable(false);
        tblPersonBankAccount.addString("Iban", 40).setNullable(true);
        tblPersonBankAccount.addString("SwiftCode", 40).setNullable(true);
        tblPersonBankAccount.addBoolean("IsDefault", null, null, EnumSet.of(FieldFlags.Required))
                .setNullable(false).setDefaultValue("false");
        tblPersonBankAccount.addBoolean("IsActive", null, null, EnumSet.of(FieldFlags.Required))
                .setNullable(false).setDefaultValue("true");
        tblPersonBankAccount.addTextBlob("Notes").setNullable(true).setLargeMemo();
    }

    //  ● Construction
    /** Prevents construction of this utility class. */
    private RegistryPerson() {
    }

    //  ● Registration
    /** Registers the Person module and its list query. */
    static void registerPerson() {
        String sql = """
                select
                   Person.Id,
                   Person.Code,
                   Person.Name,
                   Person.Title,
                   Person.TaxNumber,
                   Person.TaxOfficeId,
                   Person.TaxBusinessGroupId,
                   Person.CountryId,
                   Person.CurrencyId,
                   Person.LanguageId,
                   Person.AddressLine1,
                   Person.AddressLine2,
                   Person.City,
                   Person.PostalCode,
                   Person.Phone,
                   Person.Mobile,
                   Person.Email,
                   Person.Website,
                   Person.ContactPerson,
                   Person.IsCompany,
                   Person.IsActive,
                   COALESCE(TaxOffice.Code, '') as TaxOffice__Code,
                   COALESCE(TaxOffice.Name, '') as TaxOffice__Name,
                   COALESCE(TaxBusinessGroup.Code, '') as TaxBusinessGroup__Code,
                   COALESCE(TaxBusinessGroup.Name, '') as TaxBusinessGroup__Name,
                   COALESCE(Country.Code, '') as Country__Code,
                   COALESCE(Country.Name, '') as Country__Name,
                   COALESCE(Currency.Code, '') as Currency__Code,
                   COALESCE(Currency.Name, '') as Currency__Name,
                   COALESCE(Language.Code, '') as Language__Code,
                   COALESCE(Language.Name, '') as Language__Name
                from
                  Person
                    left join TaxOffice TaxOffice on TaxOffice.Id = Person.TaxOfficeId
                    left join TaxBusinessGroup TaxBusinessGroup on TaxBusinessGroup.Id = Person.TaxBusinessGroupId
                    left join Country Country on Country.Id = Person.CountryId
                    left join Currency Currency on Currency.Id = Person.CurrencyId
                    left join %s Language on Language.Id = Person.LanguageId
                """.formatted(DbConfig.sysLangTableName());
        var module = DataRegistry.addOrUpdateModule("Person", null, null, sql);
        if (!module.table().fields().isEmpty()) {
            return;
        }
        var tblTop = module.table();
        tblTop.setName("Person");
        tblTop.setKeyField("Id");
        tblTop.fieldGroups().addAll(List.of("Tax", "Preferences", "Address", "Appearance", "Notes"));
        tblTop.addId("Id").setNullable(false);
        tblTop.addString("Code", 40, null, null, EnumSet.of(FieldFlags.Required, FieldFlags.ReadOnlyEdit))
                .setNullable(false);
        tblTop.addString("Name", 96, null, null, EnumSet.of(FieldFlags.Required)).setNullable(false);
        tblTop.addString("Title", 160).setNullable(true);
        tblTop.addString("TaxNumber", 32).setNullable(true).setGroup("Tax");
        tblTop.addString("TaxOfficeId", 40).setNullable(true).setGroup("Tax").setLookupSource("TaxOffice");
        tblTop.addString("TaxBusinessGroupId", 40)
                .setNullable(true).setGroup("Tax").setLookupSource("TaxBusinessGroup");
        tblTop.addString("CountryId", 40).setNullable(true).setGroup("Preferences").setLookupSource("Country");
        tblTop.addString("CurrencyId", 40)
                .setNullable(true).setGroup("Preferences").setLookupSource("Currency");
        tblTop.addString("LanguageId", 40)
                .setNullable(true).setGroup("Preferences").setLookupSource(DbConfig.sysLangTableName());
        tblTop.addString("AddressLine1", 160).setNullable(true).setGroup("Address");
        tblTop.addString("AddressLine2", 160).setNullable(true).setGroup("Address");
        tblTop.addString("City", 96).setNullable(true).setGroup("Address");
        tblTop.addString("PostalCode", 16).setNullable(true).setGroup("Address");
        tblTop.addString("Phone", 32).setNullable(true).setGroup("Address");
        tblTop.addString("Mobile", 32).setNullable(true).setGroup("Address");
        tblTop.addString("Email", 96).setNullable(true).setGroup("Address");
        tblTop.addString("Website", 96).setNullable(true).setGroup("Address");
        tblTop.addString("ContactPerson", 96).setNullable(true).setGroup("Address");
        tblTop.addTextBlob("Notes").setNullable(true).setLargeMemo().setGroup("Notes");
        tblTop.addBoolean("IsCompany", null, null, EnumSet.of(FieldFlags.Required))
                .setNullable(false).setDefaultValue("true");
        tblTop.addBoolean("IsActive", null, null, EnumSet.of(FieldFlags.Required))
                .setNullable(false).setDefaultValue("true");
        configureList(module.selectList().getFirst());
        addPersonRole(tblTop);
        addPersonAddress(tblTop);
        addPersonContact(tblTop);
        addPersonBankAccount(tblTop);
    }
}
