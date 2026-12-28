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

/** Builds the reference modules shared by the first descriptor version. */
final class RegistryReferences {
    //  ● Reference definitions
    /** Defines the list, item fields and equality filters for a reference table. */
    private static ModuleDef registerReference(String name, String title, boolean hasCode, boolean hasActive,
                                                boolean numbered) {
        String sql = "select Id" + (hasCode ? ", Code" : "") + ", Name" + (hasActive ? ", IsActive" : "")
                + " from " + name;
        var module = DataRegistry.addModule(name, title, null, sql);
        var tblTop = module.table();
        tblTop.setName(name);
        tblTop.setKeyField("Id");
        tblTop.addId().setNullable(false);

        var select = module.selectList().getFirst();
        select.columnTypes().put("Id", EnumSet.of(DataColumnType.Text));
        if (hasCode) {
            var flags = EnumSet.of(FieldFlags.Required, FieldFlags.ReadOnlyEdit);
            if (numbered) {
                module.setCodeProvider(name);
                flags.add(FieldFlags.ReadOnlyUI);
            }
            tblTop.addString("Code", 40, null, null, flags).setNullable(false);
            select.columnTypes().put("Code", EnumSet.of(DataColumnType.Text));
        }
        addNameAndStatus(tblTop, hasActive);
        select.addFilter("Name", "Name", DataFieldType.String);
        select.columnTypes().put("Name", EnumSet.of(DataColumnType.Text));
        if (hasCode) {
            select.addFilter("Code", "Code", DataFieldType.String);
        }
        if (hasActive) {
            select.addFilter("IsActive", "IsActive", DataFieldType.Boolean);
            select.columnTypes().put("IsActive", EnumSet.of(DataColumnType.Boolean));
        }
        return module;
    }
    /** Adds the required name and optional status, initially active. */
    private static void addNameAndStatus(TableDef tbl, boolean hasActive) {
        tbl.addString("Name", 96, null, null, EnumSet.of(FieldFlags.Required)).setNullable(false);
        if (hasActive) {
            tbl.addBoolean("IsActive", null, null, EnumSet.of(FieldFlags.Required))
                    .setNullable(false).setDefaultValue("true");
        }
    }

    //  ● Construction
    /** Prevents construction of this utility class. */
    private RegistryReferences() {
    }

    //  ● Registration
    /** Registers the classifications used by fixed assets. */
    static void registerAssetReferences() {
        registerReference("AssetCategory", "Asset Categories", false, true, false);
        registerReference("AssetLocation", "Asset Locations", false, true, false);
        registerReference("AssetDepreciationMethod", "Asset Depreciation Methods", false, true, false);
    }
    /** Registers the remaining standalone references in descriptor order. */
    static void registerBusinessReferences() {
        registerReference("Carrier", "Carriers", true, true, false);
        registerReference("DiscountCategory", "Discount Categories", false, false, false);
        registerReference("ExpenseCategory", "Expense Categories", true, false, false);
        registerReference("ProductBrand", "Product Brands", false, false, false);
        registerReference("SalesPerson", "Salespeople", true, true, true);
        registerReference("SupplierCategory", "Supplier Categories", false, false, false);
    }
    /** Registers product dimensions and their selectable values. */
    static void registerProductDimension() {
        var module = registerReference("ProductDimension", "Product Dimensions", false, true, false);
        var tblValues = module.table().addDetail("ProductDimensionValue", "Id", "ProductDimensionId");
        tblValues.setKeyField("Id");
        tblValues.addId().setNullable(false);
        tblValues.addString("ProductDimensionId", 40, null, null, EnumSet.of(FieldFlags.Required, FieldFlags.Hidden))
                .setNullable(false);
        addNameAndStatus(tblValues, true);
    }
}
