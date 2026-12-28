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

/** Registers version-one countries, currencies and business classifications. */
final class RegistryGeneralSetup {
    //  ● Construction
    /** Prevents construction of this utility class. */
    private RegistryGeneralSetup() {
    }

    //  ● Registration
    /** Registers the Country module. */
    static void registerCountry() {
        String sql = """
                select
                   Country.Id,
                   Country.Code,
                   Country.Iso2,
                   Country.Iso3,
                   Country.Name
                from
                  Country
                """;
        var module = DataRegistry.addOrUpdateModule("Country", null, null, sql);
        if (!module.table().fields().isEmpty()) {
            return;
        }
        var tblTop = module.table();
        tblTop.setName("Country");
        tblTop.setKeyField("Id");
        tblTop.addId("Id").setNullable(false);
        tblTop.addString("Code", 40, null, null, EnumSet.of(FieldFlags.Required, FieldFlags.ReadOnlyEdit))
                .setNullable(false);
        tblTop.addString("Iso2", 2, null, null, EnumSet.of(FieldFlags.Required)).setNullable(false);
        tblTop.addString("Iso3", 3).setNullable(true);
        tblTop.addString("Name", 96, null, null, EnumSet.of(FieldFlags.Required)).setNullable(false);
        var select = module.selectList().getFirst();
        select.addFilter("Name", "Name", DataFieldType.String);
        select.addFilter("Code", "Code", DataFieldType.String);
        select.addFilter("Iso2", "Iso2", DataFieldType.String);
        select.addFilter("Iso3", "Iso3", DataFieldType.String);
        select.columnTypes().put("Id", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("Code", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("Iso2", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("Iso3", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("Name", EnumSet.of(DataColumnType.Text));
    }
    /** Registers the Currency module. */
    static void registerCurrency() {
        String sql = """
                select
                   Currency.Id,
                   Currency.Code,
                   Currency.Name,
                   Currency.Symbol,
                   Currency.Decimals
                from
                  Currency
                """;
        var module = DataRegistry.addOrUpdateModule("Currency", null, null, sql);
        if (!module.table().fields().isEmpty()) {
            return;
        }
        var tblTop = module.table();
        tblTop.setName("Currency");
        tblTop.setKeyField("Id");
        tblTop.addId("Id").setNullable(false);
        tblTop.addString("Code", 40, null, null, EnumSet.of(FieldFlags.Required, FieldFlags.ReadOnlyEdit))
                .setNullable(false);
        tblTop.addString("Name", 96, null, null, EnumSet.of(FieldFlags.Required)).setNullable(false);
        tblTop.addString("Symbol", 8, null, null, EnumSet.of(FieldFlags.Required)).setNullable(false);
        tblTop.addInteger("Decimals", null, null, EnumSet.of(FieldFlags.Required))
                .setNullable(false).setDefaultValue("2");
        var select = module.selectList().getFirst();
        select.addFilter("Name", "Name", DataFieldType.String);
        select.addFilter("Code", "Code", DataFieldType.String);
        select.addFilter("Decimals", "Decimals", DataFieldType.Integer);
        select.addFilter("Symbol", "Symbol", DataFieldType.String);
        select.columnTypes().put("Id", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("Code", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("Name", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("Symbol", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("Decimals", EnumSet.of(DataColumnType.Integer));
    }
    /** Registers the CustomerCategory module. */
    static void registerCustomerCategory() {
        String sql = """
                select
                   CustomerCategory.Id,
                   CustomerCategory.Name
                from
                  CustomerCategory
                """;
        var module = DataRegistry.addOrUpdateModule("CustomerCategory", null, null, sql);
        if (!module.table().fields().isEmpty()) {
            return;
        }
        var tblTop = module.table();
        tblTop.setName("CustomerCategory");
        tblTop.setKeyField("Id");
        tblTop.addId("Id").setNullable(false);
        tblTop.addString("Name", 96, null, null, EnumSet.of(FieldFlags.Required)).setNullable(false);
        var select = module.selectList().getFirst();
        select.addFilter("Name", "Name", DataFieldType.String);
        select.columnTypes().put("Id", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("Name", EnumSet.of(DataColumnType.Text));
    }
    /** Registers the PersonRoleType module. */
    static void registerPersonRoleType() {
        String sql = """
                select
                   PersonRoleType.Id,
                   PersonRoleType.Code,
                   PersonRoleType.Name
                from
                  PersonRoleType
                """;
        var module = DataRegistry.addOrUpdateModule("PersonRoleType", null, null, sql);
        if (!module.table().fields().isEmpty()) {
            return;
        }
        var tblTop = module.table();
        tblTop.setName("PersonRoleType");
        tblTop.setKeyField("Id");
        tblTop.addId("Id").setNullable(false);
        tblTop.addString("Code", 40, null, null, EnumSet.of(FieldFlags.Required, FieldFlags.ReadOnlyEdit))
                .setNullable(false);
        tblTop.addString("Name", 96, null, null, EnumSet.of(FieldFlags.Required)).setNullable(false);
        tblTop.addTextBlob("Remarks").setNullable(true);
        var select = module.selectList().getFirst();
        select.addFilter("Name", "Name", DataFieldType.String);
        select.addFilter("Code", "Code", DataFieldType.String);
        select.columnTypes().put("Id", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("Code", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("Name", EnumSet.of(DataColumnType.Text));
    }
    /** Registers the ContactType module. */
    static void registerContactType() {
        String sql = """
                select
                   ContactType.Id,
                   ContactType.Name,
                   ContactType.IsActive
                from
                  ContactType
                """;
        var module = DataRegistry.addOrUpdateModule("ContactType", null, null, sql);
        if (!module.table().fields().isEmpty()) {
            return;
        }
        var tblTop = module.table();
        tblTop.setName("ContactType");
        tblTop.setKeyField("Id");
        tblTop.addId("Id").setNullable(false);
        tblTop.addString("Name", 96, null, null, EnumSet.of(FieldFlags.Required)).setNullable(false);
        tblTop.addBoolean("IsActive", null, null, EnumSet.of(FieldFlags.Required))
                .setNullable(false).setDefaultValue("true");
        var select = module.selectList().getFirst();
        select.addFilter("Name", "Name", DataFieldType.String);
        select.addFilter("IsActive", "IsActive", DataFieldType.Boolean);
        select.columnTypes().put("Id", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("Name", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("IsActive", EnumSet.of(DataColumnType.Boolean));
    }
    /** Registers the Bank module. */
    static void registerBank() {
        String sql = """
                select
                   Bank.Id,
                   Bank.Code,
                   Bank.Name
                from
                  Bank
                """;
        var module = DataRegistry.addOrUpdateModule("Bank", null, null, sql);
        if (!module.table().fields().isEmpty()) {
            return;
        }
        var tblTop = module.table();
        tblTop.setName("Bank");
        tblTop.setKeyField("Id");
        tblTop.addId("Id").setNullable(false);
        tblTop.addString("Code", 40, null, null, EnumSet.of(FieldFlags.Required, FieldFlags.ReadOnlyEdit))
                .setNullable(false);
        tblTop.addString("Name", 96, null, null, EnumSet.of(FieldFlags.Required)).setNullable(false);
        var select = module.selectList().getFirst();
        select.addFilter("Name", "Name", DataFieldType.String);
        select.addFilter("Code", "Code", DataFieldType.String);
        select.columnTypes().put("Id", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("Code", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("Name", EnumSet.of(DataColumnType.Text));
    }
}
