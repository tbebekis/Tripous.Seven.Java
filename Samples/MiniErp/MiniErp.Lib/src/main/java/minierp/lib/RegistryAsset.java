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

import minierp.common.AssetStatus;
import tripous.TypeStore;
import tripous.data.*;

/** Defines version-two assets and their depreciation history. */
final class RegistryAsset {
    //  ● List and detail definitions
    /** Configures the asset list filters and projected column types. */
    private static void configureList(SelectDef select) {
        select.addFilter("Name", "Name", DataFieldType.String);
        select.addFilter("AccumulatedDepreciation", "AccumulatedDepreciation", DataFieldType.Decimal);
        select.addFilter("AcquisitionCost", "AcquisitionCost", DataFieldType.Decimal);
        select.addFilter("AcquisitionDate", "AcquisitionDate", DataFieldType.Date);
        select.addFilter("AssetCategory__Name", "AssetCategory__Name", DataFieldType.String);
        select.addFilter("AssetLocation__Name", "AssetLocation__Name", DataFieldType.String);
        select.addFilter("AssetStatus", "AssetStatus", DataFieldType.String);
        select.addFilter("BookValue", "BookValue", DataFieldType.Decimal);
        select.addFilter("Code", "Code", DataFieldType.String);
        select.addFilter("CreatedAt", "CreatedAt", DataFieldType.DateTime);
        select.addFilter("CreatedBy", "CreatedBy", DataFieldType.String);
        select.addFilter("DepreciationMethod__Name", "DepreciationMethod__Name", DataFieldType.String);
        select.addFilter("InServiceDate", "InServiceDate", DataFieldType.Date);
        select.addFilter("ModifiedAt", "ModifiedAt", DataFieldType.DateTime);
        select.addFilter("ModifiedBy", "ModifiedBy", DataFieldType.String);
        select.addFilter("SalvageValue", "SalvageValue", DataFieldType.Decimal);
        select.addFilter("SerialNumber", "SerialNumber", DataFieldType.String);
        select.addFilter("UsefulLifeMonths", "UsefulLifeMonths", DataFieldType.Integer);
        select.addFilter("Supplier__DisplayName", "Supplier__DisplayName", DataFieldType.String);
        select.columnTypes().put("Id", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("Code", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("Name", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("AssetCategoryId", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("AssetLocationId", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("StatusId", EnumSet.of(DataColumnType.Integer));
        select.columnTypes().put("AssetStatus", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("AcquisitionDate", EnumSet.of(DataColumnType.Date));
        select.columnTypes().put("InServiceDate", EnumSet.of(DataColumnType.Date));
        select.columnTypes().put("AcquisitionCost", EnumSet.of(DataColumnType.Decimal));
        select.columnTypes().put("DepreciationMethodId", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("UsefulLifeMonths", EnumSet.of(DataColumnType.Integer));
        select.columnTypes().put("SalvageValue", EnumSet.of(DataColumnType.Decimal));
        select.columnTypes().put("AccumulatedDepreciation", EnumSet.of(DataColumnType.Decimal));
        select.columnTypes().put("BookValue", EnumSet.of(DataColumnType.Decimal));
        select.columnTypes().put("SerialNumber", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("SupplierId", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("Supplier__DisplayName", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("CreatedAt", EnumSet.of(DataColumnType.DateTime));
        select.columnTypes().put("CreatedBy", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("ModifiedAt", EnumSet.of(DataColumnType.DateTime));
        select.columnTypes().put("ModifiedBy", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("AssetCategory__Name", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("AssetLocation__Name", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("DepreciationMethod__Name", EnumSet.of(DataColumnType.Text));
    }
    /** Defines the depreciation history and optional journal entry reference. */
    private static void addDepreciationLines(TableDef tblTop) {
        var tblLines = tblTop.addDetail("AssetDepreciationLine", "Id", "AssetId");
        tblLines.setKeyField("Id");
        tblLines.addId("Id").setNullable(false);
        tblLines.addString("AssetId", 40, null, null, EnumSet.of(FieldFlags.Required, FieldFlags.Hidden))
                .setNullable(false);
        tblLines.addDate("DepreciationDate", null, null, EnumSet.of(FieldFlags.Required)).setNullable(false);
        tblLines.addDecimal("DepreciationAmount", null, 4, null, EnumSet.of(FieldFlags.Required))
                .setNullable(false).setDefaultValue("0");
        tblLines.addDecimal("AccumulatedDepreciation", null, 4, null, EnumSet.of(FieldFlags.Required))
                .setNullable(false).setDefaultValue("0");
        tblLines.addDecimal("BookValueAfter", null, 4, null, EnumSet.of(FieldFlags.Required))
                .setNullable(false).setDefaultValue("0");
        tblLines.addString("JournalEntryId", 40).setNullable(true).setLookupSource("JournalEntry");
        tblLines.addString("Remarks", 512).setNullable(true);
        tblLines.addDateTime("CreatedAt", null, null, EnumSet.of(FieldFlags.Required, FieldFlags.ReadOnlyUI))
                .setNullable(false);
        tblLines.addString("CreatedBy", 40, null, null, EnumSet.of(FieldFlags.Required, FieldFlags.ReadOnlyUI))
                .setNullable(false).setLookupSource(DbConfig.sysAppUserTableName());
    }

    //  ● Construction
    /** Prevents construction of this utility class. */
    private RegistryAsset() {
    }

    //  ● Registration
    /** Registers the asset module and its list query. */
    static void registerAsset() {
        TypeStore.register(AssetDataModule.class);
        String sql = """
                select
                   Asset.Id,
                   Asset.Code,
                   Asset.Name,
                   Asset.AssetCategoryId,
                   Asset.AssetLocationId,
                   Asset.StatusId,
                   case
                      when Asset.StatusId = 0 then 'None'
                      when Asset.StatusId = 1 then 'Draft'
                      when Asset.StatusId = 2 then 'Active'
                      when Asset.StatusId = 3 then 'Disposed'
                      when Asset.StatusId = 4 then 'Sold'
                      when Asset.StatusId = 5 then 'Scrapped'
                      else ''
                   end as AssetStatus,
                   Asset.AcquisitionDate,
                   Asset.InServiceDate,
                   Asset.AcquisitionCost,
                   Asset.DepreciationMethodId,
                   Asset.UsefulLifeMonths,
                   Asset.SalvageValue,
                   Asset.AccumulatedDepreciation,
                   Asset.BookValue,
                   Asset.SerialNumber,
                   Asset.SupplierId,
                   Asset.CreatedAt,
                   Creator.UserName as CreatedBy,
                   Asset.ModifiedAt,
                   Modifier.UserName as ModifiedBy,
                   AssetCategory.Name as AssetCategory__Name,
                   AssetLocation.Name as AssetLocation__Name,
                   DepreciationMethod.Name as DepreciationMethod__Name,
                   COALESCE(Supplier.SupplierCode, Product.Name) as Supplier__DisplayName
                from
                  Asset
                    left join ProductSupplier Supplier on Supplier.Id = Asset.SupplierId
                    left join Product on Product.Id = Supplier.ProductId
                    left join AssetCategory AssetCategory on AssetCategory.Id = Asset.AssetCategoryId
                    left join AssetLocation AssetLocation on AssetLocation.Id = Asset.AssetLocationId
                    left join AssetDepreciationMethod DepreciationMethod on DepreciationMethod.Id = Asset.DepreciationMethodId
                    left join %1$s Creator on Creator.Id = Asset.CreatedBy
                    left join %1$s Modifier on Modifier.Id = Asset.ModifiedBy
                """.formatted(DbConfig.sysAppUserTableName());
        var module = DataRegistry.addModule("Asset", "Assets", AssetDataModule.class.getName(), sql);
        module.setCodeProvider("Asset");
        var tblTop = module.table();
        tblTop.setName("Asset");
        tblTop.setKeyField("Id");
        tblTop.fieldGroups().addAll(List.of("Classification", "Acquisition", "Depreciation", "Supplier", "Audit", "Notes"));
        tblTop.addId("Id").setNullable(false);
        tblTop.addString("Code", 40, null, null, EnumSet.of(FieldFlags.Required, FieldFlags.ReadOnlyEdit, FieldFlags.ReadOnlyUI))
                .setNullable(false);
        tblTop.addString("Name", 96, null, null, EnumSet.of(FieldFlags.Required)).setNullable(false);
        tblTop.addString("AssetCategoryId", 40, null, null, EnumSet.of(FieldFlags.Required))
                .setNullable(false).setGroup("Classification").setLookupSource("AssetCategory");
        tblTop.addString("AssetLocationId", 40)
                .setNullable(true).setGroup("Classification").setLookupSource("AssetLocation");
        tblTop.addInteger("StatusId", null, "Status", EnumSet.of(FieldFlags.Required, FieldFlags.ReadOnlyUI))
                .setNullable(false).setDefaultValue("1").setLookupSource(AssetStatus.class.getSimpleName());
        tblTop.addDate("AcquisitionDate", null, null, EnumSet.of(FieldFlags.Required))
                .setNullable(false).setGroup("Acquisition");
        tblTop.addDate("InServiceDate").setNullable(true).setGroup("Acquisition");
        tblTop.addDecimal("AcquisitionCost", null, 4, null, EnumSet.of(FieldFlags.Required))
                .setNullable(false).setGroup("Acquisition");
        tblTop.addString("DepreciationMethodId", 40, null, null, EnumSet.of(FieldFlags.Required))
                .setNullable(false).setGroup("Depreciation").setLookupSource("AssetDepreciationMethod");
        tblTop.addInteger("UsefulLifeMonths", null, null, EnumSet.of(FieldFlags.Required))
                .setNullable(false).setGroup("Depreciation");
        tblTop.addDecimal("SalvageValue", null, 4, null, EnumSet.of(FieldFlags.Required))
                .setNullable(false).setDefaultValue("0").setGroup("Depreciation");
        tblTop.addDecimal("AccumulatedDepreciation", null, 4, null, EnumSet.of(FieldFlags.Required))
                .setNullable(false).setDefaultValue("0").setGroup("Depreciation");
        tblTop.addDecimal("BookValue", null, 4, null, EnumSet.of(FieldFlags.Required))
                .setNullable(false).setDefaultValue("0").setGroup("Depreciation");
        tblTop.addString("SerialNumber", 96).setNullable(true).setGroup("Classification");
        tblTop.addString("SupplierId", 40, null, "Product Supplier").setGroup("Supplier")
                .setLookupSource("AssetProductSupplier");
        tblTop.addTextBlob("Remarks").setNullable(true).setLargeMemo().setGroup("Notes");
        tblTop.addDateTime("CreatedAt", null, null, EnumSet.of(FieldFlags.Required, FieldFlags.ReadOnlyUI))
                .setNullable(false).setGroup("Audit");
        tblTop.addString("CreatedBy", 40, null, null, EnumSet.of(FieldFlags.Required, FieldFlags.ReadOnlyUI))
                .setNullable(false).setGroup("Audit").setLookupSource(DbConfig.sysAppUserTableName());
        tblTop.addDateTime("ModifiedAt", null, null, EnumSet.of(FieldFlags.ReadOnlyUI))
                .setNullable(true).setGroup("Audit");
        tblTop.addString("ModifiedBy", 40, null, null, EnumSet.of(FieldFlags.ReadOnlyUI))
                .setNullable(true).setGroup("Audit").setLookupSource(DbConfig.sysAppUserTableName());
        var tblSupplier = tblTop.addJoin("SupplierId", "ProductSupplier", "Supplier", "Id");
        tblSupplier.addId("Id").setNullable(false);
        tblSupplier.addString("SupplierCode", 96).setNullable(true).setTitleKey("Supplier Product Code");
        configureList(module.selectList().getFirst());
        addDepreciationLines(tblTop);
    }
}
