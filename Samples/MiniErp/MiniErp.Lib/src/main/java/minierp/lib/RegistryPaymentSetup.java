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

/** Registers version-one payment terms, payment methods and price list types. */
final class RegistryPaymentSetup {
    //  ● Construction
    /** Prevents construction of this utility class. */
    private RegistryPaymentSetup() {
    }

    //  ● Registration
    /** Registers the PaymentTerm module. */
    static void registerPaymentTerm() {
        String sql = """
                select
                   PaymentTerm.Id,
                   PaymentTerm.Code,
                   PaymentTerm.Name,
                   PaymentTerm.Days,
                   PaymentTerm.IsActive
                from
                  PaymentTerm
                """;
        var module = DataRegistry.addOrUpdateModule("PaymentTerm", null, null, sql);
        if (!module.table().fields().isEmpty()) {
            return;
        }
        var tblTop = module.table();
        tblTop.setName("PaymentTerm");
        tblTop.setKeyField("Id");
        tblTop.addId("Id").setNullable(false);
        tblTop.addString("Code", 40, null, null, EnumSet.of(FieldFlags.Required, FieldFlags.ReadOnlyEdit))
                .setNullable(false);
        tblTop.addString("Name", 96, null, null, EnumSet.of(FieldFlags.Required)).setNullable(false);
        tblTop.addInteger("Days", null, null, EnumSet.of(FieldFlags.Required)).setNullable(false);
        tblTop.addBoolean("IsActive", null, null, EnumSet.of(FieldFlags.Required))
                .setNullable(false).setDefaultValue("true");
        tblTop.addTextBlob("Remarks").setNullable(true);
        var select = module.selectList().getFirst();
        select.addFilter("Name", "Name", DataFieldType.String);
        select.addFilter("Code", "Code", DataFieldType.String);
        select.addFilter("Days", "Days", DataFieldType.Integer);
        select.addFilter("IsActive", "IsActive", DataFieldType.Boolean);
        select.columnTypes().put("Id", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("Code", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("Name", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("Days", EnumSet.of(DataColumnType.Integer));
        select.columnTypes().put("IsActive", EnumSet.of(DataColumnType.Boolean));
    }
    /** Registers the PaymentMethod module. */
    static void registerPaymentMethod() {
        String sql = """
                select
                   PaymentMethod.Id,
                   PaymentMethod.Code,
                   PaymentMethod.Name,
                   PaymentMethod.IsActive
                from
                  PaymentMethod
                """;
        var module = DataRegistry.addOrUpdateModule("PaymentMethod", null, null, sql);
        if (!module.table().fields().isEmpty()) {
            return;
        }
        var tblTop = module.table();
        tblTop.setName("PaymentMethod");
        tblTop.setKeyField("Id");
        tblTop.addId("Id").setNullable(false);
        tblTop.addString("Code", 40, null, null, EnumSet.of(FieldFlags.Required, FieldFlags.ReadOnlyEdit))
                .setNullable(false);
        tblTop.addString("Name", 96, null, null, EnumSet.of(FieldFlags.Required)).setNullable(false);
        tblTop.addBoolean("IsActive", null, null, EnumSet.of(FieldFlags.Required))
                .setNullable(false).setDefaultValue("true");
        var select = module.selectList().getFirst();
        select.addFilter("Name", "Name", DataFieldType.String);
        select.addFilter("Code", "Code", DataFieldType.String);
        select.addFilter("IsActive", "IsActive", DataFieldType.Boolean);
        select.columnTypes().put("Id", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("Code", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("Name", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("IsActive", EnumSet.of(DataColumnType.Boolean));
    }
    /** Registers the PriceListType module. */
    static void registerPriceListType() {
        String sql = """
                select
                   PriceListType.Id,
                   PriceListType.Code,
                   PriceListType.Name,
                   PriceListType.CurrencyId,
                   PriceListType.IsTaxIncluded,
                   PriceListType.IsDefault,
                   PriceListType.IsActive,
                   COALESCE(Currency.Code, '') as Currency__Code,
                   COALESCE(Currency.Name, '') as Currency__Name
                from
                  PriceListType
                    left join Currency Currency on Currency.Id = PriceListType.CurrencyId
                """;
        var module = DataRegistry.addOrUpdateModule("PriceListType", null, null, sql);
        if (!module.table().fields().isEmpty()) {
            return;
        }
        var tblTop = module.table();
        tblTop.setName("PriceListType");
        tblTop.setKeyField("Id");
        tblTop.addId("Id").setNullable(false);
        tblTop.addString("Code", 40, null, null, EnumSet.of(FieldFlags.Required, FieldFlags.ReadOnlyEdit))
                .setNullable(false);
        tblTop.addString("Name", 96, null, null, EnumSet.of(FieldFlags.Required)).setNullable(false);
        tblTop.addString("CurrencyId", 40, null, null, EnumSet.of(FieldFlags.Required))
                .setNullable(false).setLookupSource("Currency");
        tblTop.addBoolean("IsTaxIncluded", null, null, EnumSet.of(FieldFlags.Required))
                .setNullable(false).setDefaultValue("true");
        tblTop.addBoolean("IsDefault", null, null, EnumSet.of(FieldFlags.Required))
                .setNullable(false).setDefaultValue("false");
        tblTop.addBoolean("IsActive", null, null, EnumSet.of(FieldFlags.Required))
                .setNullable(false).setDefaultValue("true");
        tblTop.addTextBlob("Remarks").setNullable(true);
        var select = module.selectList().getFirst();
        select.addFilter("Name", "Name", DataFieldType.String);
        select.addFilter("Code", "Code", DataFieldType.String);
        select.addFilter("Currency__Code", "Currency__Code", DataFieldType.String);
        select.addFilter("Currency__Name", "Currency__Name", DataFieldType.String);
        select.addFilter("IsActive", "IsActive", DataFieldType.Boolean);
        select.addFilter("IsDefault", "IsDefault", DataFieldType.Boolean);
        select.addFilter("IsTaxIncluded", "IsTaxIncluded", DataFieldType.Boolean);
        select.columnTypes().put("Id", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("Code", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("Name", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("CurrencyId", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("IsTaxIncluded", EnumSet.of(DataColumnType.Boolean));
        select.columnTypes().put("IsDefault", EnumSet.of(DataColumnType.Boolean));
        select.columnTypes().put("IsActive", EnumSet.of(DataColumnType.Boolean));
        select.columnTypes().put("Currency__Code", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("Currency__Name", EnumSet.of(DataColumnType.Text));
    }
}
