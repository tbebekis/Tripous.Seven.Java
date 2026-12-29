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

/** Registers version-one product categories, units and groups. */
final class RegistryProductSetup {
    //  ● Construction
    /** Prevents construction of this utility class. */
    private RegistryProductSetup() {
    }

    //  ● Registration
    /** Registers the Category module. */
    static void registerCategory() {
        String sql = """
                select
                   Category.Id,
                   Category.ParentId,
                   Category.Code,
                   Category.Name,
                   Category.LevelNo,
                   Category.SortNo,
                   Category.TaxProductGroupId,
                   Category.RevenueAccount,
                   Category.ExpenseAccount,
                   Category.IsSystem,
                   Category.IsActive,
                   COALESCE(TaxProductGroup.Code, '') as TaxProductGroup__Code,
                   COALESCE(TaxProductGroup.Name, '') as TaxProductGroup__Name,
                   COALESCE(ParentCategory.Code, '') as Parent__Code,
                   COALESCE(ParentCategory.Name, '') as Parent__Name
                from
                  Category
                    left join Category ParentCategory on ParentCategory.Id = Category.ParentId
                    left join TaxProductGroup TaxProductGroup on TaxProductGroup.Id = Category.TaxProductGroupId
                """;
        var module = DataRegistry.addOrUpdateModule("Category", null, null, sql);
        if (!module.table().fields().isEmpty()) {
            return;
        }
        var tblTop = module.table();
        tblTop.setName("Category");
        tblTop.setKeyField("Id");
        tblTop.addId("Id").setNullable(false);
        tblTop.addString("ParentId", 40).setNullable(true).setLookupSource("Category");
        tblTop.addString("Code", 40, null, null, EnumSet.of(FieldFlags.Required, FieldFlags.ReadOnlyEdit))
                .setNullable(false);
        tblTop.addString("Name", 96, null, null, EnumSet.of(FieldFlags.Required)).setNullable(false);
        tblTop.addInteger("LevelNo", null, null, EnumSet.of(FieldFlags.Required))
                .setNullable(false).setDefaultValue("0");
        tblTop.addInteger("SortNo", null, null, EnumSet.of(FieldFlags.Required))
                .setNullable(false).setDefaultValue("0");
        tblTop.addString("TaxProductGroupId", 40).setNullable(true).setLookupSource("TaxProductGroup");
        tblTop.addString("RevenueAccount", 40).setNullable(true);
        tblTop.addString("ExpenseAccount", 40).setNullable(true);
        tblTop.addBoolean("IsSystem", null, null, EnumSet.of(FieldFlags.Required))
                .setNullable(false).setDefaultValue("false");
        tblTop.addBoolean("IsActive", null, null, EnumSet.of(FieldFlags.Required))
                .setNullable(false).setDefaultValue("true");
        tblTop.addTextBlob("Remarks").setNullable(true);
        var select = module.selectList().getFirst();
        select.addFilter("Name", "Name", DataFieldType.String);
        select.addFilter("Code", "Code", DataFieldType.String);
        select.addFilter("ExpenseAccount", "ExpenseAccount", DataFieldType.String);
        select.addFilter("IsActive", "IsActive", DataFieldType.Boolean);
        select.addFilter("IsSystem", "IsSystem", DataFieldType.Boolean);
        select.addFilter("LevelNo", "LevelNo", DataFieldType.Integer);
        select.addFilter("RevenueAccount", "RevenueAccount", DataFieldType.String);
        select.addFilter("SortNo", "SortNo", DataFieldType.Integer);
        select.addFilter("TaxProductGroup__Code", "TaxProductGroup__Code", DataFieldType.String);
        select.addFilter("TaxProductGroup__Name", "TaxProductGroup__Name", DataFieldType.String);
        select.addFilter("Parent__Code", "Parent__Code", DataFieldType.String);
        select.addFilter("Parent__Name", "Parent__Name", DataFieldType.String);
        select.columnTypes().put("Id", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("ParentId", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("Parent__Code", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("Parent__Name", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("Code", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("Name", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("LevelNo", EnumSet.of(DataColumnType.Integer));
        select.columnTypes().put("SortNo", EnumSet.of(DataColumnType.Integer));
        select.columnTypes().put("TaxProductGroupId", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("RevenueAccount", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("ExpenseAccount", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("IsSystem", EnumSet.of(DataColumnType.Boolean));
        select.columnTypes().put("IsActive", EnumSet.of(DataColumnType.Boolean));
        select.columnTypes().put("TaxProductGroup__Code", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("TaxProductGroup__Name", EnumSet.of(DataColumnType.Text));
    }
    /** Registers the UnitOfMeasure module. */
    static void registerUnitOfMeasure() {
        String sql = """
                select
                   UnitOfMeasure.Id,
                   UnitOfMeasure.Code,
                   UnitOfMeasure.Name
                from
                  UnitOfMeasure
                """;
        var module = DataRegistry.addOrUpdateModule("UnitOfMeasure", null, null, sql);
        if (!module.table().fields().isEmpty()) {
            return;
        }
        var tblTop = module.table();
        tblTop.setName("UnitOfMeasure");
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
    /** Registers the ProductGroup module. */
    static void registerProductGroup() {
        String sql = """
                select
                   ProductGroup.Id,
                   ProductGroup.Code,
                   ProductGroup.Name,
                   ProductGroup.IsSystem,
                   ProductGroup.IsActive
                from
                  ProductGroup
                """;
        var module = DataRegistry.addOrUpdateModule("ProductGroup", null, null, sql);
        if (!module.table().fields().isEmpty()) {
            return;
        }
        var tblTop = module.table();
        tblTop.setName("ProductGroup");
        tblTop.setKeyField("Id");
        tblTop.addId("Id").setNullable(false);
        tblTop.addString("Code", 40, null, null, EnumSet.of(FieldFlags.Required, FieldFlags.ReadOnlyEdit))
                .setNullable(false);
        tblTop.addString("Name", 96, null, null, EnumSet.of(FieldFlags.Required)).setNullable(false);
        tblTop.addBoolean("IsSystem", null, null, EnumSet.of(FieldFlags.Required))
                .setNullable(false).setDefaultValue("false");
        tblTop.addBoolean("IsActive", null, null, EnumSet.of(FieldFlags.Required))
                .setNullable(false).setDefaultValue("true");
        tblTop.addTextBlob("Remarks").setNullable(true);
        var select = module.selectList().getFirst();
        select.addFilter("Name", "Name", DataFieldType.String);
        select.addFilter("Code", "Code", DataFieldType.String);
        select.addFilter("IsActive", "IsActive", DataFieldType.Boolean);
        select.addFilter("IsSystem", "IsSystem", DataFieldType.Boolean);
        select.columnTypes().put("Id", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("Code", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("Name", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("IsSystem", EnumSet.of(DataColumnType.Boolean));
        select.columnTypes().put("IsActive", EnumSet.of(DataColumnType.Boolean));
    }
    /** Registers the ProductAttributeGroup module. */
    static void registerProductAttributeGroup() {
        String sql = """
                select
                   ProductAttributeGroup.Id,
                   ProductAttributeGroup.Name,
                   ProductAttributeGroup.DisplayOrder,
                   ProductAttributeGroup.IsActive
                from
                  ProductAttributeGroup
                """;
        var module = DataRegistry.addOrUpdateModule("ProductAttributeGroup", null, null, sql);
        if (!module.table().fields().isEmpty()) {
            return;
        }
        var tblTop = module.table();
        tblTop.setName("ProductAttributeGroup");
        tblTop.setKeyField("Id");
        tblTop.addId("Id").setNullable(false);
        tblTop.addString("Name", 96, null, null, EnumSet.of(FieldFlags.Required)).setNullable(false);
        tblTop.addInteger("DisplayOrder", null, null, EnumSet.of(FieldFlags.Required))
                .setNullable(false).setDefaultValue("0");
        tblTop.addBoolean("IsActive", null, null, EnumSet.of(FieldFlags.Required))
                .setNullable(false).setDefaultValue("true");
        var select = module.selectList().getFirst();
        select.addFilter("Name", "Name", DataFieldType.String);
        select.addFilter("DisplayOrder", "DisplayOrder", DataFieldType.Integer);
        select.addFilter("IsActive", "IsActive", DataFieldType.Boolean);
        select.columnTypes().put("Id", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("Name", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("DisplayOrder", EnumSet.of(DataColumnType.Integer));
        select.columnTypes().put("IsActive", EnumSet.of(DataColumnType.Boolean));
    }
}
