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

/** Defines the version-one stock reason descriptors. */
final class RegistryStockReason {
    //  ● Construction
    /** Prevents construction of this utility class. */
    private RegistryStockReason() {
    }

    //  ● Registration
    /** Registers reasons for stock movements. */
    static void registerStockReason() {
        String sql = """
                select
                   StockReason.Id,
                   StockReason.Code,
                   StockReason.Name,
                   StockReason.StockDirection,
                   StockReason.AffectsCost,
                   StockReason.RequiresRemarks,
                   StockReason.IsSystem,
                   StockReason.IsActive
                from
                  StockReason
                """;
        var module = DataRegistry.addModule("StockReason", "Stock Reasons", null, sql);
        var tblTop = module.table();
        tblTop.setName("StockReason");
        tblTop.setKeyField("Id");
        tblTop.addId("Id").setNullable(false);
        tblTop.addString("Code", 40, null, null, EnumSet.of(FieldFlags.Required, FieldFlags.ReadOnlyEdit))
                .setNullable(false);
        tblTop.addString("Name", 96, null, null, EnumSet.of(FieldFlags.Required)).setNullable(false);
        tblTop.addInteger("StockDirection", null, null, EnumSet.of(FieldFlags.Required))
                .setNullable(false).setDefaultValue("0");
        tblTop.addBoolean("AffectsCost", null, null, EnumSet.of(FieldFlags.Required))
                .setNullable(false).setDefaultValue("false");
        tblTop.addBoolean("RequiresRemarks", null, null, EnumSet.of(FieldFlags.Required))
                .setNullable(false).setDefaultValue("false");
        tblTop.addBoolean("IsSystem", null, null, EnumSet.of(FieldFlags.Required))
                .setNullable(false).setDefaultValue("false");
        tblTop.addBoolean("IsActive", null, null, EnumSet.of(FieldFlags.Required))
                .setNullable(false).setDefaultValue("true");
        tblTop.addTextBlob("Remarks").setNullable(true);
        var select = module.selectList().getFirst();
        select.addFilter("Name", "Name", DataFieldType.String);
        select.addFilter("AffectsCost", "AffectsCost", DataFieldType.Boolean);
        select.addFilter("Code", "Code", DataFieldType.String);
        select.addFilter("IsActive", "IsActive", DataFieldType.Boolean);
        select.addFilter("IsSystem", "IsSystem", DataFieldType.Boolean);
        select.addFilter("RequiresRemarks", "RequiresRemarks", DataFieldType.Boolean);
        select.addFilter("StockDirection", "StockDirection", DataFieldType.Integer);
        select.columnTypes().put("Id", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("Code", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("Name", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("StockDirection", EnumSet.of(DataColumnType.Integer));
        select.columnTypes().put("AffectsCost", EnumSet.of(DataColumnType.Boolean));
        select.columnTypes().put("RequiresRemarks", EnumSet.of(DataColumnType.Boolean));
        select.columnTypes().put("IsSystem", EnumSet.of(DataColumnType.Boolean));
        select.columnTypes().put("IsActive", EnumSet.of(DataColumnType.Boolean));
    }
}
