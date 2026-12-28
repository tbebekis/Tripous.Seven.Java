/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package minierp.lib;

import java.util.EnumSet;

import tripous.TypeStore;
import tripous.data.*;

/** Defines products, their commercial units and the bill of materials. */
final class RegistryProduct {
    //  ● Detail tables
    /** Maps a direct detail to the product key. */
    private static TableDef addDetail(TableDef tblTop, String name) {
        var tblDetail = tblTop.addDetail(name, "Id", "ProductId");
        tblDetail.setKeyField("Id");
        tblDetail.addId("Id").setNullable(false);
        tblDetail.addString("ProductId", 40, null, null, EnumSet.of(FieldFlags.Required)).setNullable(false);
        return tblDetail;
    }
    /** Defines the ProductGroups detail. */
    private static void addProductGroups(TableDef tblTop) {
        var tblProductGroups = addDetail(tblTop, "ProductGroups");
        tblProductGroups.addString("GroupId", 40, null, null, EnumSet.of(FieldFlags.Required))
                .setNullable(false).setLookupSource("ProductGroup");
        tblProductGroups.addTextBlob("Remarks").setNullable(true);
    }
    /** Defines the ProductCategory detail. */
    private static void addProductCategory(TableDef tblTop) {
        var tblProductCategory = addDetail(tblTop, "ProductCategory");
        tblProductCategory.addString("CategoryId", 40, null, null, EnumSet.of(FieldFlags.Required))
                .setNullable(false).setLookupSource("Category");
        tblProductCategory.addBoolean("IsActive", null, null, EnumSet.of(FieldFlags.Required))
                .setNullable(false).setDefaultValue("true");
    }
    /** Defines the ProductUnitOfMeasure detail. */
    private static void addProductUnitOfMeasure(TableDef tblTop) {
        var tblProductUnitOfMeasure = addDetail(tblTop, "ProductUnitOfMeasure");
        tblProductUnitOfMeasure.addString("UnitId", 40, null, null, EnumSet.of(FieldFlags.Required))
                .setNullable(false).setLookupSource("UnitOfMeasure");
        tblProductUnitOfMeasure.addDecimal("Ratio", null, 4, null, EnumSet.of(FieldFlags.Required))
                .setNullable(false);
        tblProductUnitOfMeasure.addString("Barcode", 64).setNullable(true);
        tblProductUnitOfMeasure.addBoolean("IsActive", null, null, EnumSet.of(FieldFlags.Required))
                .setNullable(false).setDefaultValue("true");
        tblProductUnitOfMeasure.addTextBlob("Remarks").setNullable(true);
    }
    /** Defines the ProductBarcode detail. */
    private static void addProductBarcode(TableDef tblTop) {
        var tblProductBarcode = addDetail(tblTop, "ProductBarcode");
        tblProductBarcode.addString("Barcode", 512, null, null, EnumSet.of(FieldFlags.Required))
                .setNullable(false);
        tblProductBarcode.addString("Name", 96).setNullable(true);
        tblProductBarcode.addBoolean("IsDefault", null, null, EnumSet.of(FieldFlags.Required))
                .setNullable(false).setDefaultValue("false");
        tblProductBarcode.addBoolean("IsActive", null, null, EnumSet.of(FieldFlags.Required))
                .setNullable(false).setDefaultValue("true");
        tblProductBarcode.addTextBlob("Notes").setNullable(true).setLargeMemo();
    }
    /** Defines the ProductSupplier detail. */
    private static void addProductSupplier(TableDef tblTop) {
        var tblProductSupplier = addDetail(tblTop, "ProductSupplier");
        tblProductSupplier.addString("SupplierId", 40, null, null, EnumSet.of(FieldFlags.Required))
                .setNullable(false);
        tblProductSupplier.addString("SupplierCode", 96).setNullable(true).setTitleKey("Supplier Product Code");
        tblProductSupplier.addInteger("LeadDays").setNullable(true);
        tblProductSupplier.addDecimal("LastCost", null, 4)
                .setNullable(true).setTitleKey("Last Cost per Base Unit");
        tblProductSupplier.addBoolean("IsDefault", null, null, EnumSet.of(FieldFlags.Required))
                .setNullable(false).setDefaultValue("false");
        tblProductSupplier.addBoolean("IsActive", null, null, EnumSet.of(FieldFlags.Required))
                .setNullable(false).setDefaultValue("true");
        tblProductSupplier.addTextBlob("Notes").setNullable(true).setLargeMemo();
        var tblSupplier = tblProductSupplier.addJoin("SupplierId", "Person", "Supplier", "Id");
        tblProductSupplier.getField("SupplierId").setLocator("Supplier");
        tblSupplier.addId("Id").setNullable(false);
        tblSupplier.addString("Code", 40, null, null, EnumSet.of(FieldFlags.Required, FieldFlags.ReadOnlyEdit))
                .setNullable(false);
        tblSupplier.addString("Name", 96, null, null, EnumSet.of(FieldFlags.Required)).setNullable(false);
        tblSupplier.addString("PostalCode", 16).setNullable(true).setGroup("Address");
    }
    /** Defines the BillOfMaterial detail. */
    private static void addBillOfMaterial(TableDef tblTop) {
        var tblBillOfMaterial = addDetail(tblTop, "BillOfMaterial");
        tblBillOfMaterial.addString("Name", 96, null, null, EnumSet.of(FieldFlags.Required)).setNullable(false);
        tblBillOfMaterial.addDecimal("Quantity", null, 4, null, EnumSet.of(FieldFlags.Required))
                .setNullable(false);
        tblBillOfMaterial.addBoolean("IsDefault", null, null, EnumSet.of(FieldFlags.Required))
                .setNullable(false).setDefaultValue("false");
        tblBillOfMaterial.addBoolean("IsActive", null, null, EnumSet.of(FieldFlags.Required))
                .setNullable(false).setDefaultValue("true");
        tblBillOfMaterial.addTextBlob("Notes").setNullable(true).setLargeMemo();
        var tblBillOfMaterialLine = tblBillOfMaterial.addDetail("BillOfMaterialLine", "Id", "BillOfMaterialId");
        tblBillOfMaterialLine.setKeyField("Id");
        tblBillOfMaterialLine.addId("Id").setNullable(false);
        tblBillOfMaterialLine.addString("BillOfMaterialId", 40, null, null, EnumSet.of(FieldFlags.Required))
                .setNullable(false);
        tblBillOfMaterialLine.addString("ProductId", 40, null, null, EnumSet.of(FieldFlags.Required))
                .setNullable(false);
        tblBillOfMaterialLine.addDecimal("Quantity", null, 4, null, EnumSet.of(FieldFlags.Required))
                .setNullable(false);
        tblBillOfMaterialLine.addTextBlob("Notes").setNullable(true).setLargeMemo();
        var tblProduct = tblBillOfMaterialLine.addJoin("ProductId", "Product", "Product", "Id");
        tblBillOfMaterialLine.getField("ProductId").setLocator("Product");
        tblProduct.addId("Id").setNullable(false);
        tblProduct.addString("Code", 40, null, null, EnumSet.of(FieldFlags.Required, FieldFlags.ReadOnlyEdit, FieldFlags.ReadOnlyUI))
                .setNullable(false);
        tblProduct.addString("Name", 96, null, null, EnumSet.of(FieldFlags.Required)).setNullable(false);
        tblProduct.addString("Barcode", 64).setNullable(true);
    }
    /** Defines the ProductImage detail. */
    private static void addProductImage(TableDef tblTop) {
        var tblProductImage = addDetail(tblTop, "ProductImage");
        tblProductImage.addString("Name", 96, null, null, EnumSet.of(FieldFlags.Required)).setNullable(false);
        tblProductImage.addBlob("ImageBlob", null, null, EnumSet.of(FieldFlags.Hidden)).setNullable(true);
        tblProductImage.addBoolean("IsDefault", null, null, EnumSet.of(FieldFlags.Required))
                .setNullable(false).setDefaultValue("false");
        tblProductImage.addBoolean("IsActive", null, null, EnumSet.of(FieldFlags.Required))
                .setNullable(false).setDefaultValue("true");
        tblProductImage.addInteger("DisplayOrder", null, null, EnumSet.of(FieldFlags.Required))
                .setNullable(false).setDefaultValue("0");
        tblProductImage.addTextBlob("Remarks").setNullable(true);
    }
    /** Defines the ProductAttribute detail. */
    private static void addProductAttribute(TableDef tblTop) {
        var tblProductAttribute = addDetail(tblTop, "ProductAttribute");
        tblProductAttribute.addString("ProductAttributeGroupId", 40)
                .setNullable(true).setLookupSource("ProductAttributeGroup");
        tblProductAttribute.addString("Name", 96, null, null, EnumSet.of(FieldFlags.Required))
                .setNullable(false);
        tblProductAttribute.addInteger("TypeId", null, null, EnumSet.of(FieldFlags.Required))
                .setNullable(false).setLookupSource(ProductAttributeType.class.getSimpleName());
        tblProductAttribute.addString("TextValue", 512, null, null, EnumSet.of(FieldFlags.Required))
                .setNullable(false);
        tblProductAttribute.addString("UnitOfMeasure", 30).setNullable(true);
        tblProductAttribute.addInteger("DisplayOrder", null, null, EnumSet.of(FieldFlags.Required))
                .setNullable(false).setDefaultValue("0");
        tblProductAttribute.addBoolean("IsSpec", null, null, EnumSet.of(FieldFlags.Required))
                .setNullable(false).setDefaultValue("true");
        tblProductAttribute.addBoolean("IsFilter", null, null, EnumSet.of(FieldFlags.Required))
                .setNullable(false).setDefaultValue("false");
        tblProductAttribute.addBoolean("IsActive", null, null, EnumSet.of(FieldFlags.Required))
                .setNullable(false).setDefaultValue("true");
    }
    /** Defines the ProductWarehouse detail. */
    private static void addProductWarehouse(TableDef tblTop) {
        var tblProductWarehouse = addDetail(tblTop, "ProductWarehouse");
        tblProductWarehouse.addString("WarehouseId", 40, null, null, EnumSet.of(FieldFlags.Required))
                .setNullable(false).setLookupSource("Warehouse");
        tblProductWarehouse.addDecimal("MinStock", null, 4).setNullable(true);
        tblProductWarehouse.addDecimal("MaxStock", null, 4).setNullable(true);
        tblProductWarehouse.addDecimal("ReorderPoint", null, 4).setNullable(true);
        tblProductWarehouse.addBoolean("IsDefault", null, null, EnumSet.of(FieldFlags.Required))
                .setNullable(false).setDefaultValue("false");
        tblProductWarehouse.addBoolean("IsActive", null, null, EnumSet.of(FieldFlags.Required))
                .setNullable(false).setDefaultValue("true");
        tblProductWarehouse.addTextBlob("Notes").setNullable(true).setLargeMemo();
    }

    //  ● Construction
    /** Prevents construction of this utility class. */
    private RegistryProduct() {
    }

    //  ● Registration
    /** Registers the product module and its list query. */
    static void registerProduct() {
        TypeStore.register(ProductDataModule.class);
        String sql = """
                select
                   Product.Id,
                   Product.Code,
                   Product.Name,
                   Product.ProductTypeId,
                   case
                      when Product.ProductTypeId = 0 then 'None'
                      when Product.ProductTypeId = 1 then 'Goods'
                      when Product.ProductTypeId = 2 then 'Service'
                      when Product.ProductTypeId = 3 then 'RawMaterial'
                      else ''
                   end as ProductType,
                   Product.CategoryId,
                   Product.TaxProductGroupId,
                   Product.PrimaryUnitOfMeasureId,
                   Product.Barcode,
                   Product.Weight,
                   Product.Volume,
                   Product.IsActive,
                   COALESCE(Category.Code, '') as Category__Code,
                   COALESCE(Category.Name, '') as Category__Name,
                   COALESCE(TaxProductGroup.Code, '') as TaxProductGroup__Code,
                   COALESCE(TaxProductGroup.Name, '') as TaxProductGroup__Name,
                   COALESCE(PrimaryUnitOfMeasure.Code, '') as PrimaryUnitOfMeasure__Code,
                   COALESCE(PrimaryUnitOfMeasure.Name, '') as PrimaryUnitOfMeasure__Name
                from
                  Product
                    left join Category Category on Category.Id = Product.CategoryId
                    left join TaxProductGroup TaxProductGroup on TaxProductGroup.Id = Product.TaxProductGroupId
                    left join UnitOfMeasure PrimaryUnitOfMeasure on PrimaryUnitOfMeasure.Id = Product.PrimaryUnitOfMeasureId
                """;
        var module = DataRegistry.addOrUpdateModule("Product", null, ProductDataModule.class.getName(), sql);
        if (!module.table().fields().isEmpty()) {
            return;
        }
        module.setCodeProvider("Product");
        module.setCodeFieldName("Code");
        var tblTop = module.table();
        tblTop.setName("Product");
        tblTop.setKeyField("Id");
        tblTop.addId("Id").setNullable(false);
        tblTop.addString("Code", 40, null, null, EnumSet.of(FieldFlags.Required, FieldFlags.ReadOnlyEdit, FieldFlags.ReadOnlyUI))
                .setNullable(false);
        tblTop.addString("Name", 96, null, null, EnumSet.of(FieldFlags.Required)).setNullable(false);
        tblTop.addInteger("ProductTypeId", null, null, EnumSet.of(FieldFlags.Required))
                .setNullable(false).setLookupSource(ProductType.class.getSimpleName());
        tblTop.addString("CategoryId", 40).setNullable(true).setLookupSource("Category");
        tblTop.addString("TaxProductGroupId", 40).setNullable(true).setLookupSource("TaxProductGroup");
        tblTop.addString("PrimaryUnitOfMeasureId", 40, null, null, EnumSet.of(FieldFlags.Required))
                .setNullable(false).setLookupSource("UnitOfMeasure");
        tblTop.addString("SalesUnitOfMeasureId", 40, null, "Default Sales Unit")
                .setNullable(true).setLookupSource("UnitOfMeasure");
        tblTop.addString("PurchaseUnitOfMeasureId", 40, null, "Default Purchase Unit")
                .setNullable(true).setLookupSource("UnitOfMeasure");
        tblTop.addString("Barcode", 64).setNullable(true);
        tblTop.addDecimal("Weight", null, 4).setNullable(true);
        tblTop.addDecimal("Volume", null, 4).setNullable(true);
        tblTop.addBoolean("IsActive", null, null, EnumSet.of(FieldFlags.Required))
                .setNullable(false).setDefaultValue("true");
        tblTop.addTextBlob("Remarks").setNullable(true);
        var select = module.selectList().getFirst();
        select.addFilter("Name", "Name", DataFieldType.String);
        select.addFilter("Barcode", "Barcode", DataFieldType.String);
        select.addFilter("Category__Code", "Category__Code", DataFieldType.String);
        select.addFilter("Category__Name", "Category__Name", DataFieldType.String);
        select.addFilter("Code", "Code", DataFieldType.String);
        select.addFilter("IsActive", "IsActive", DataFieldType.Boolean);
        select.addFilter("PrimaryUnitOfMeasure__Code", "PrimaryUnitOfMeasure__Code", DataFieldType.String);
        select.addFilter("PrimaryUnitOfMeasure__Name", "PrimaryUnitOfMeasure__Name", DataFieldType.String);
        select.addFilter("ProductType", "ProductType", DataFieldType.String);
        select.addFilter("TaxProductGroup__Code", "TaxProductGroup__Code", DataFieldType.String);
        select.addFilter("TaxProductGroup__Name", "TaxProductGroup__Name", DataFieldType.String);
        select.addFilter("Volume", "Volume", DataFieldType.Decimal);
        select.addFilter("Weight", "Weight", DataFieldType.Decimal);
        select.columnTypes().put("Id", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("Code", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("Name", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("ProductTypeId", EnumSet.of(DataColumnType.Integer));
        select.columnTypes().put("ProductType", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("CategoryId", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("TaxProductGroupId", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("PrimaryUnitOfMeasureId", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("Barcode", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("Weight", EnumSet.of(DataColumnType.Decimal));
        select.columnTypes().put("Volume", EnumSet.of(DataColumnType.Decimal));
        select.columnTypes().put("IsActive", EnumSet.of(DataColumnType.Boolean));
        select.columnTypes().put("Category__Code", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("Category__Name", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("TaxProductGroup__Code", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("TaxProductGroup__Name", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("PrimaryUnitOfMeasure__Code", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("PrimaryUnitOfMeasure__Name", EnumSet.of(DataColumnType.Text));
        addProductGroups(tblTop);
        addProductCategory(tblTop);
        addProductUnitOfMeasure(tblTop);
        addProductBarcode(tblTop);
        addProductSupplier(tblTop);
        addBillOfMaterial(tblTop);
        addProductImage(tblTop);
        addProductAttribute(tblTop);
        addProductWarehouse(tblTop);
    }
}
