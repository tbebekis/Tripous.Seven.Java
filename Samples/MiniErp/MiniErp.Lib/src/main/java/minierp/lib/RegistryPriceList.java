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

/** Defines the version-one price list descriptors. */
final class RegistryPriceList {
    //  ● Construction
    /** Prevents construction of this utility class. */
    private RegistryPriceList() {
    }

    //  ● Registration
    /** Registers sales price list entries and their references. */
    static void registerPriceList() {
        String sql = """
                select
                   PriceList.Id,
                   PriceList.PriceListTypeId,
                   PriceList.DiscountCategoryId,
                   PriceList.CustomerId,
                   PriceList.ProductId,
                   PriceList.UnitOfMeasureId,
                   PriceList.MinQuantity,
                   PriceList.UnitPrice,
                   PriceList.ValidFrom,
                   PriceList.ValidTo,
                   PriceList.IsActive,
                   PriceListType.Code as PriceListType__Code,
                   PriceListType.Name as PriceListType__Name,
                   DiscountCategory.Name as DiscountCategory__Name,
                   Customer.Code as Customer__Code,
                   Customer.Name as Customer__Name,
                   Customer.Title as Customer__Title,
                   Product.Code as Product__Code,
                   Product.Name as Product__Name,
                   UnitOfMeasure.Code as UnitOfMeasure__Code,
                   UnitOfMeasure.Name as UnitOfMeasure__Name
                from
                  PriceList
                    left join PriceListType PriceListType on PriceListType.Id = PriceList.PriceListTypeId
                    left join DiscountCategory DiscountCategory on DiscountCategory.Id = PriceList.DiscountCategoryId
                    left join Person Customer on Customer.Id = PriceList.CustomerId
                    left join Product Product on Product.Id = PriceList.ProductId
                    left join UnitOfMeasure UnitOfMeasure on UnitOfMeasure.Id = PriceList.UnitOfMeasureId
                """;
        var module = DataRegistry.addModule("PriceList", "Price Lists", null, sql);
        var tblTop = module.table();
        tblTop.setName("PriceList");
        tblTop.setKeyField("Id");
        tblTop.addId("Id").setNullable(false);
        tblTop.addString("PriceListTypeId", 40, null, null, EnumSet.of(FieldFlags.Required))
                .setNullable(false).setLookupSource("PriceListType");
        tblTop.addString("DiscountCategoryId", 40).setNullable(true).setLookupSource("DiscountCategory");
        tblTop.addString("CustomerId", 40, null, "Customer").setNullable(true);
        tblTop.addString("ProductId", 40, null, "Product", EnumSet.of(FieldFlags.Required)).setNullable(false);
        tblTop.addString("UnitOfMeasureId", 40, null, null, EnumSet.of(FieldFlags.Required))
                .setNullable(false).setLookupSource("UnitOfMeasure");
        tblTop.addDecimal("MinQuantity", null, 4, null, EnumSet.of(FieldFlags.Required))
                .setNullable(false).setDefaultValue("0");
        tblTop.addDecimal("UnitPrice", null, 4, null, EnumSet.of(FieldFlags.Required)).setNullable(false);
        tblTop.addDate("ValidFrom").setNullable(true);
        tblTop.addDate("ValidTo").setNullable(true);
        tblTop.addBoolean("IsActive", null, null, EnumSet.of(FieldFlags.Required))
                .setNullable(false).setDefaultValue("true");
        tblTop.addTextBlob("Remarks").setNullable(true);
        var tblCustomer = tblTop.addJoin("CustomerId", "Person", "Customer", "Id");
        tblTop.getField("CustomerId").setLocator("Customer");
        tblCustomer.addId("Id").setNullable(false);
        tblCustomer.addString("Code", 40, null, null, EnumSet.of(FieldFlags.Required, FieldFlags.ReadOnlyEdit))
                .setNullable(false);
        tblCustomer.addString("Name", 96, null, null, EnumSet.of(FieldFlags.Required)).setNullable(false);
        tblCustomer.addString("PostalCode", 16).setNullable(true).setGroup("Address");
        var tblProduct = tblTop.addJoin("ProductId", "Product", "Product", "Id");
        tblTop.getField("ProductId").setLocator("Product");
        tblProduct.addId("Id").setNullable(false);
        tblProduct.addString("Code", 40, null, null, EnumSet.of(FieldFlags.Required, FieldFlags.ReadOnlyEdit, FieldFlags.ReadOnlyUI))
                .setNullable(false);
        tblProduct.addString("Name", 96, null, null, EnumSet.of(FieldFlags.Required)).setNullable(false);
        tblProduct.addString("Barcode", 64).setNullable(true);
        var select = module.selectList().getFirst();
        select.addFilter("Customer__Code", "Customer__Code", DataFieldType.String);
        select.addFilter("Customer__Name", "Customer__Name", DataFieldType.String);
        select.addFilter("Customer__Title", "Customer__Title", DataFieldType.String);
        select.addFilter("DiscountCategory__Name", "DiscountCategory__Name", DataFieldType.String);
        select.addFilter("IsActive", "IsActive", DataFieldType.Boolean);
        select.addFilter("MinQuantity", "MinQuantity", DataFieldType.Decimal);
        select.addFilter("PriceListType__Code", "PriceListType__Code", DataFieldType.String);
        select.addFilter("PriceListType__Name", "PriceListType__Name", DataFieldType.String);
        select.addFilter("Product__Code", "Product__Code", DataFieldType.String);
        select.addFilter("Product__Name", "Product__Name", DataFieldType.String);
        select.addFilter("UnitOfMeasure__Code", "UnitOfMeasure__Code", DataFieldType.String);
        select.addFilter("UnitOfMeasure__Name", "UnitOfMeasure__Name", DataFieldType.String);
        select.addFilter("UnitPrice", "UnitPrice", DataFieldType.Decimal);
        select.addFilter("ValidFrom", "ValidFrom", DataFieldType.Date);
        select.addFilter("ValidTo", "ValidTo", DataFieldType.Date);
        select.columnTypes().put("Id", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("PriceListTypeId", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("DiscountCategoryId", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("CustomerId", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("ProductId", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("UnitOfMeasureId", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("MinQuantity", EnumSet.of(DataColumnType.Decimal));
        select.columnTypes().put("UnitPrice", EnumSet.of(DataColumnType.Currency));
        select.columnTypes().put("ValidFrom", EnumSet.of(DataColumnType.Date));
        select.columnTypes().put("ValidTo", EnumSet.of(DataColumnType.Date));
        select.columnTypes().put("IsActive", EnumSet.of(DataColumnType.Boolean));
        select.columnTypes().put("PriceListType__Code", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("PriceListType__Name", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("DiscountCategory__Name", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("Customer__Code", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("Customer__Name", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("Customer__Title", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("Product__Code", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("Product__Name", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("UnitOfMeasure__Code", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("UnitOfMeasure__Name", EnumSet.of(DataColumnType.Text));
    }
}
