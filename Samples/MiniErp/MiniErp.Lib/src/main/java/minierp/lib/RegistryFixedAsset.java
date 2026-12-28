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

/** Defines the version-one fixed asset descriptors. */
final class RegistryFixedAsset {
    //  ● Construction
    /** Prevents construction of this utility class. */
    private RegistryFixedAsset() {
    }

    //  ● Registration
    /** Registers fixed assets and their four detail tables. */
    static void registerFixedAsset() {
        String sql = """
                select
                   FixedAsset.Id,
                   FixedAsset.Code,
                   FixedAsset.Name,
                   FixedAsset.AssetCategoryId,
                   FixedAsset.AssetLocationId,
                   FixedAsset.AssetDepreciationMethodId,
                   FixedAsset.PurchaseDate,
                   FixedAsset.PurchaseValue,
                   FixedAsset.UsefulLifeMonths,
                   FixedAsset.DepreciationRate,
                   FixedAsset.SerialNumber,
                   FixedAsset.Manufacturer,
                   FixedAsset.Model,
                   FixedAsset.IsActive,
                   AssetCategory.Name as AssetCategory__Name,
                   AssetLocation.Name as AssetLocation__Name,
                   AssetDepreciationMethod.Name as AssetDepreciationMethod__Name
                from
                  FixedAsset
                    left join AssetCategory AssetCategory on AssetCategory.Id = FixedAsset.AssetCategoryId
                    left join AssetLocation AssetLocation on AssetLocation.Id = FixedAsset.AssetLocationId
                    left join AssetDepreciationMethod AssetDepreciationMethod on AssetDepreciationMethod.Id = FixedAsset.AssetDepreciationMethodId
                """;
        var module = DataRegistry.addModule("FixedAsset", "Fixed Assets", null, sql);
        module.setCodeProvider("FixedAsset");
        var tblTop = module.table();
        tblTop.setName("FixedAsset");
        tblTop.setKeyField("Id");
        tblTop.addId("Id").setNullable(false);
        tblTop.addString("Code", 40, null, null, EnumSet.of(FieldFlags.Required, FieldFlags.ReadOnlyEdit, FieldFlags.ReadOnlyUI))
                .setNullable(false);
        tblTop.addString("Name", 96, null, null, EnumSet.of(FieldFlags.Required)).setNullable(false);
        tblTop.addString("AssetCategoryId", 40, null, null, EnumSet.of(FieldFlags.Required))
                .setNullable(false).setLookupSource("AssetCategory");
        tblTop.addString("AssetLocationId", 40, null, null, EnumSet.of(FieldFlags.Required))
                .setNullable(false).setLookupSource("AssetLocation");
        tblTop.addString("AssetDepreciationMethodId", 40)
                .setNullable(true).setLookupSource("AssetDepreciationMethod");
        tblTop.addDate("PurchaseDate").setNullable(true);
        tblTop.addDecimal("PurchaseValue", null, 4).setNullable(true);
        tblTop.addInteger("UsefulLifeMonths").setNullable(true);
        tblTop.addDecimal("DepreciationRate", null, 4).setNullable(true);
        tblTop.addString("SerialNumber", 96).setNullable(true);
        tblTop.addString("Manufacturer", 96).setNullable(true);
        tblTop.addString("Model", 96).setNullable(true);
        tblTop.addBoolean("IsActive", null, null, EnumSet.of(FieldFlags.Required))
                .setNullable(false).setDefaultValue("true");
        tblTop.addTextBlob("Notes").setNullable(true).setLargeMemo();
        var select = module.selectList().getFirst();
        select.addFilter("Name", "Name", DataFieldType.String);
        select.addFilter("AssetCategory__Name", "AssetCategory__Name", DataFieldType.String);
        select.addFilter("AssetDepreciationMethod__Name", "AssetDepreciationMethod__Name", DataFieldType.String);
        select.addFilter("AssetLocation__Name", "AssetLocation__Name", DataFieldType.String);
        select.addFilter("Code", "Code", DataFieldType.String);
        select.addFilter("DepreciationRate", "DepreciationRate", DataFieldType.Decimal);
        select.addFilter("IsActive", "IsActive", DataFieldType.Boolean);
        select.addFilter("Manufacturer", "Manufacturer", DataFieldType.String);
        select.addFilter("Model", "Model", DataFieldType.String);
        select.addFilter("PurchaseDate", "PurchaseDate", DataFieldType.Date);
        select.addFilter("PurchaseValue", "PurchaseValue", DataFieldType.Decimal);
        select.addFilter("SerialNumber", "SerialNumber", DataFieldType.String);
        select.addFilter("UsefulLifeMonths", "UsefulLifeMonths", DataFieldType.Integer);
        select.columnTypes().put("Id", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("Code", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("Name", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("AssetCategoryId", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("AssetLocationId", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("AssetDepreciationMethodId", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("PurchaseDate", EnumSet.of(DataColumnType.Date));
        select.columnTypes().put("PurchaseValue", EnumSet.of(DataColumnType.Decimal));
        select.columnTypes().put("UsefulLifeMonths", EnumSet.of(DataColumnType.Integer));
        select.columnTypes().put("DepreciationRate", EnumSet.of(DataColumnType.Decimal));
        select.columnTypes().put("SerialNumber", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("Manufacturer", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("Model", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("IsActive", EnumSet.of(DataColumnType.Boolean));
        select.columnTypes().put("AssetCategory__Name", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("AssetLocation__Name", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("AssetDepreciationMethod__Name", EnumSet.of(DataColumnType.Text));
        var tblAssetAssignment = tblTop.addDetail("AssetAssignment", "Id", "FixedAssetId");
        tblAssetAssignment.setKeyField("Id");
        tblAssetAssignment.addId("Id").setNullable(false);
        tblAssetAssignment.addString("FixedAssetId", 40, null, null, EnumSet.of(FieldFlags.Required, FieldFlags.Hidden))
                .setNullable(false);
        tblAssetAssignment.addString("PersonId", 40).setNullable(true);
        tblAssetAssignment.addDate("AssignmentDate").setNullable(true);
        tblAssetAssignment.addDate("ReturnDate").setNullable(true);
        tblAssetAssignment.addTextBlob("Notes").setNullable(true).setLargeMemo();
        var tblPerson = tblAssetAssignment.addJoin("PersonId", "Person", "Person", "Id");
        tblAssetAssignment.getField("PersonId").setLocator("Employee");
        tblPerson.addId("Id").setNullable(false);
        tblPerson.addString("Code", 40, null, null, EnumSet.of(FieldFlags.Required, FieldFlags.ReadOnlyEdit))
                .setNullable(false);
        tblPerson.addString("Name", 96, null, null, EnumSet.of(FieldFlags.Required)).setNullable(false);
        tblPerson.addString("PostalCode", 16).setNullable(true).setGroup("Address");
        var tblAssetMaintenance = tblTop.addDetail("AssetMaintenance", "Id", "FixedAssetId");
        tblAssetMaintenance.setKeyField("Id");
        tblAssetMaintenance.addId("Id").setNullable(false);
        tblAssetMaintenance.addString("FixedAssetId", 40, null, null, EnumSet.of(FieldFlags.Required, FieldFlags.Hidden))
                .setNullable(false);
        tblAssetMaintenance.addDate("MaintenanceDate", null, null, EnumSet.of(FieldFlags.Required))
                .setNullable(false);
        tblAssetMaintenance.addString("Description", 255, null, null, EnumSet.of(FieldFlags.Required))
                .setNullable(false);
        tblAssetMaintenance.addDecimal("Cost", null, 4).setNullable(true);
        tblAssetMaintenance.addTextBlob("Notes").setNullable(true).setLargeMemo();
        var tblAssetDocument = tblTop.addDetail("AssetDocument", "Id", "FixedAssetId");
        tblAssetDocument.setKeyField("Id");
        tblAssetDocument.addId("Id").setNullable(false);
        tblAssetDocument.addString("FixedAssetId", 40, null, null, EnumSet.of(FieldFlags.Required, FieldFlags.Hidden))
                .setNullable(false);
        tblAssetDocument.addString("Name", 96, null, null, EnumSet.of(FieldFlags.Required)).setNullable(false);
        tblAssetDocument.addString("FileName", 255).setNullable(true);
        tblAssetDocument.addString("Description", 255).setNullable(true);
        tblAssetDocument.addTextBlob("BlobText").setNullable(true).setLargeMemo();
        var tblAssetInsurance = tblTop.addDetail("AssetInsurance", "Id", "FixedAssetId");
        tblAssetInsurance.setKeyField("Id");
        tblAssetInsurance.addId("Id").setNullable(false);
        tblAssetInsurance.addString("FixedAssetId", 40, null, null, EnumSet.of(FieldFlags.Required, FieldFlags.Hidden))
                .setNullable(false);
        tblAssetInsurance.addString("PolicyNumber", 96).setNullable(true);
        tblAssetInsurance.addDate("StartDate").setNullable(true);
        tblAssetInsurance.addDate("EndDate").setNullable(true);
        tblAssetInsurance.addDecimal("Amount", null, 4).setNullable(true);
        tblAssetInsurance.addBoolean("IsActive", null, null, EnumSet.of(FieldFlags.Required))
                .setNullable(false).setDefaultValue("true");
        tblAssetInsurance.addTextBlob("Notes").setNullable(true);
    }
}
