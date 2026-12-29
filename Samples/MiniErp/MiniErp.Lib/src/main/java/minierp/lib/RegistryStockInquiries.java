/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package minierp.lib;

import java.util.EnumSet;

import minierp.common.TradeType;
import tripous.data.*;

/** Defines stock balances, movements and reservations for version two. */
final class RegistryStockInquiries {
    //  ● Product references
    /** Defines the shared product locator and joined fields. */
    private static void addProduct(TableDef tblTop) {
        var tblProduct = tblTop.addJoin("ProductId", "Product", "Product", "Id");
        tblTop.getField("ProductId").setLocator("Product");
        tblProduct.addId("Id").setNullable(false);
        tblProduct.addString("Code", 40, null, null, EnumSet.of(FieldFlags.Required, FieldFlags.ReadOnlyEdit, FieldFlags.ReadOnlyUI))
                .setNullable(false);
        tblProduct.addString("Name", 96, null, null, EnumSet.of(FieldFlags.Required)).setNullable(false);
        tblProduct.addString("Barcode", 64).setNullable(true);
    }

    //  ● Construction
    /** Prevents construction of this utility class. */
    private RegistryStockInquiries() {
    }

    //  ● Registration
    /** Registers the StockBalance module. */
    static void registerStockBalance() {
        String sql = """
                select
                   StockBalance.Id,
                   StockBalance.ProductId,
                   StockBalance.WarehouseId,
                   StockBalance.PrimaryQuantity,
                   StockBalance.TotalCostAmount,
                   StockBalance.AverageUnitCost,
                   StockBalance.LastMovementDate,
                   StockBalance.LastMovementId,
                   Product.Code as Product__Code,
                   Product.Name as Product__Name,
                   Warehouse.Code as Warehouse__Code,
                   Warehouse.Name as Warehouse__Name,
                   COALESCE(LastMovement.DocumentCode, '') as LastMovement__DocumentCode
                from
                  StockBalance
                    left join Product Product on Product.Id = StockBalance.ProductId
                    left join Warehouse Warehouse on Warehouse.Id = StockBalance.WarehouseId
                    left join StockMovement LastMovement on LastMovement.Id = StockBalance.LastMovementId
                """;
        var module = DataRegistry.addModule("StockBalance", "Stock Balances", null, sql);
        var tblTop = module.table();
        tblTop.setName("StockBalance");
        tblTop.setKeyField("Id");
        tblTop.setUiVisible(false);
        tblTop.addId("Id").setNullable(false);
        tblTop.addString("ProductId", 40, null, "Product", EnumSet.of(FieldFlags.Required, FieldFlags.ReadOnlyUI))
                .setNullable(false);
        tblTop.addString("WarehouseId", 40, null, null, EnumSet.of(FieldFlags.Required, FieldFlags.ReadOnlyUI))
                .setNullable(false).setLookupSource("Warehouse");
        tblTop.addDecimal("PrimaryQuantity", null, 4, null, EnumSet.of(FieldFlags.Required, FieldFlags.ReadOnlyUI))
                .setNullable(false).setDefaultValue("0");
        tblTop.addDecimal("TotalCostAmount", null, 4, null, EnumSet.of(FieldFlags.Required, FieldFlags.ReadOnlyUI))
                .setNullable(false).setDefaultValue("0");
        tblTop.addDecimal("AverageUnitCost", null, 4, null, EnumSet.of(FieldFlags.Required, FieldFlags.ReadOnlyUI))
                .setNullable(false).setDefaultValue("0");
        tblTop.addDate("LastMovementDate", null, null, EnumSet.of(FieldFlags.ReadOnlyUI)).setNullable(true);
        tblTop.addString("LastMovementId", 40, null, "Last Movement", EnumSet.of(FieldFlags.ReadOnlyUI))
                .setNullable(true).setLocator("StockMovement");
        addProduct(tblTop);
        var tblLastMovement = tblTop.addJoin("LastMovementId", "StockMovement", "LastMovement", "Id");
        tblLastMovement.addId("Id").setNullable(false);
        tblLastMovement.addString("UnitOfMeasureName", 40, null, null, EnumSet.of(FieldFlags.Required, FieldFlags.ReadOnlyUI))
                .setNullable(false);
        tblLastMovement.addString("DocumentCode", 40, null, null, EnumSet.of(FieldFlags.Required, FieldFlags.ReadOnlyUI))
                .setNullable(false);
        var select = module.selectList().getFirst();
        select.addFilter("AverageUnitCost", "AverageUnitCost", DataFieldType.Decimal);
        select.addFilter("LastMovementDate", "LastMovementDate", DataFieldType.Date);
        select.addFilter("PrimaryQuantity", "PrimaryQuantity", DataFieldType.Decimal);
        select.addFilter("Product__Code", "Product__Code", DataFieldType.String);
        select.addFilter("Product__Name", "Product__Name", DataFieldType.String);
        select.addFilter("TotalCostAmount", "TotalCostAmount", DataFieldType.Decimal);
        select.addFilter("Warehouse__Code", "Warehouse__Code", DataFieldType.String);
        select.addFilter("Warehouse__Name", "Warehouse__Name", DataFieldType.String);
        select.addFilter("LastMovement__DocumentCode", "LastMovement__DocumentCode", DataFieldType.String);
        select.columnTypes().put("Id", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("ProductId", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("WarehouseId", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("PrimaryQuantity", EnumSet.of(DataColumnType.Decimal));
        select.columnTypes().put("TotalCostAmount", EnumSet.of(DataColumnType.Currency));
        select.columnTypes().put("AverageUnitCost", EnumSet.of(DataColumnType.Decimal));
        select.columnTypes().put("LastMovementDate", EnumSet.of(DataColumnType.Date));
        select.columnTypes().put("LastMovementId", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("LastMovement__DocumentCode", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("Product__Code", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("Product__Name", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("Warehouse__Code", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("Warehouse__Name", EnumSet.of(DataColumnType.Text));
    }
    /** Registers the StockMovement module. */
    static void registerStockMovement() {
        String sql = """
                select
                   StockMovement.Id,
                   StockMovement.TradeTypeId,
                   case
                      when StockMovement.TradeTypeId = 0 then 'None'
                      when StockMovement.TradeTypeId = 1 then 'Sales'
                      when StockMovement.TradeTypeId = 2 then 'Purchases'
                      when StockMovement.TradeTypeId = 3 then 'Warehouse'
                      when StockMovement.TradeTypeId = 4 then 'Financial'
                      when StockMovement.TradeTypeId = 5 then 'Accounting'
                      else ''
                   end as TradeType,
                   StockMovement.ProductId,
                   StockMovement.WarehouseId,
                   StockMovement.MovementDate,
                   StockMovement.Direction,
                   StockMovement.Quantity,
                   StockMovement.PrimaryQuantity,
                   StockMovement.UnitOfMeasureId,
                   StockMovement.UnitOfMeasureName,
                   StockMovement.UnitRatio,
                   StockMovement.UnitCost,
                   StockMovement.CostAmount,
                   StockMovement.SourceModule,
                   StockMovement.SourceTable,
                   StockMovement.SourceId,
                   StockMovement.DocumentTypeId,
                   StockMovement.DocumentCode,
                   StockMovement.DocumentDate,
                   StockMovement.CreatedAt,
                   Creator.UserName as CreatedBy,
                   Product.Code as Product__Code,
                   Product.Name as Product__Name,
                   Warehouse.Code as Warehouse__Code,
                   Warehouse.Name as Warehouse__Name,
                   UnitOfMeasure.Code as UnitOfMeasure__Code,
                   UnitOfMeasure.Name as UnitOfMeasure__Name,
                   DocumentType.Code as DocumentType__Code,
                   DocumentType.Name as DocumentType__Name
                from
                  StockMovement
                    left join Product Product on Product.Id = StockMovement.ProductId
                    left join Warehouse Warehouse on Warehouse.Id = StockMovement.WarehouseId
                    left join UnitOfMeasure UnitOfMeasure on UnitOfMeasure.Id = StockMovement.UnitOfMeasureId
                    left join DocumentType DocumentType on DocumentType.Id = StockMovement.DocumentTypeId
                    left join %s Creator on Creator.Id = StockMovement.CreatedBy
                """.formatted(DbConfig.sysAppUserTableName());
        var module = DataRegistry.addModule("StockMovement", "Stock Movements", null, sql);
        var tblTop = module.table();
        tblTop.setName("StockMovement");
        tblTop.setKeyField("Id");
        tblTop.setUiVisible(false);
        tblTop.addId("Id").setNullable(false);
        tblTop.addInteger("TradeTypeId", null, null, EnumSet.of(FieldFlags.Required, FieldFlags.ReadOnlyUI))
                .setNullable(false).setDefaultValue("0").setLookupSource(TradeType.class.getSimpleName());
        tblTop.addString("ProductId", 40, null, "Product", EnumSet.of(FieldFlags.Required, FieldFlags.ReadOnlyUI))
                .setNullable(false);
        tblTop.addString("WarehouseId", 40, null, null, EnumSet.of(FieldFlags.Required, FieldFlags.ReadOnlyUI))
                .setNullable(false).setLookupSource("Warehouse");
        tblTop.addDate("MovementDate", null, null, EnumSet.of(FieldFlags.Required, FieldFlags.ReadOnlyUI))
                .setNullable(false);
        tblTop.addInteger("Direction", null, null, EnumSet.of(FieldFlags.Required)).setNullable(false);
        tblTop.addDecimal("Quantity", null, 4, null, EnumSet.of(FieldFlags.Required, FieldFlags.ReadOnlyUI))
                .setNullable(false).setDefaultValue("0");
        tblTop.addDecimal("PrimaryQuantity", null, 4, null, EnumSet.of(FieldFlags.Required, FieldFlags.ReadOnlyUI))
                .setNullable(false).setDefaultValue("0");
        tblTop.addString("UnitOfMeasureId", 40, null, null, EnumSet.of(FieldFlags.Required, FieldFlags.ReadOnlyUI))
                .setNullable(false).setLookupSource("UnitOfMeasure");
        tblTop.addString("UnitOfMeasureName", 40, null, null, EnumSet.of(FieldFlags.Required, FieldFlags.ReadOnlyUI))
                .setNullable(false).setSnapshotOf("UnitOfMeasure.Name");
        tblTop.addDecimal("UnitRatio", null, 4, null, EnumSet.of(FieldFlags.Required, FieldFlags.ReadOnlyUI))
                .setNullable(false).setDefaultValue("1");
        tblTop.addDecimal("UnitCost", null, 4, null, EnumSet.of(FieldFlags.Required, FieldFlags.ReadOnlyUI))
                .setNullable(false).setDefaultValue("0");
        tblTop.addDecimal("CostAmount", null, 4, null, EnumSet.of(FieldFlags.Required, FieldFlags.ReadOnlyUI))
                .setNullable(false).setDefaultValue("0");
        tblTop.addString("SourceModule", 64, null, null, EnumSet.of(FieldFlags.Required, FieldFlags.ReadOnlyUI))
                .setNullable(false);
        tblTop.addString("SourceTable", 64, null, null, EnumSet.of(FieldFlags.Required, FieldFlags.ReadOnlyUI))
                .setNullable(false);
        tblTop.addString("SourceId", 40, null, null,
                EnumSet.of(FieldFlags.Hidden, FieldFlags.Required, FieldFlags.ReadOnlyUI))
                .setNullable(false);
        tblTop.addString("DocumentTypeId", 40, null, null, EnumSet.of(FieldFlags.Required, FieldFlags.ReadOnlyUI))
                .setNullable(false).setLookupSource("DocumentType");
        tblTop.addString("DocumentCode", 40, null, null, EnumSet.of(FieldFlags.Required, FieldFlags.ReadOnlyUI))
                .setNullable(false);
        tblTop.addDate("DocumentDate", null, null, EnumSet.of(FieldFlags.Required, FieldFlags.ReadOnlyUI))
                .setNullable(false);
        tblTop.addDateTime("CreatedAt", null, null, EnumSet.of(FieldFlags.Required, FieldFlags.ReadOnlyUI))
                .setNullable(false);
        tblTop.addString("CreatedBy", 40, null, null, EnumSet.of(FieldFlags.Required, FieldFlags.ReadOnlyUI))
                .setNullable(false).setLookupSource(DbConfig.sysAppUserTableName());
        addProduct(tblTop);
        var select = module.selectList().getFirst();
        select.addFilter("CostAmount", "CostAmount", DataFieldType.Decimal);
        select.addFilter("CreatedAt", "CreatedAt", DataFieldType.DateTime);
        select.addFilter("CreatedBy", "CreatedBy", DataFieldType.String);
        select.addFilter("Direction", "Direction", DataFieldType.Integer);
        select.addFilter("DocumentCode", "DocumentCode", DataFieldType.String);
        select.addFilter("DocumentDate", "DocumentDate", DataFieldType.Date);
        select.addFilter("DocumentType__Code", "DocumentType__Code", DataFieldType.String);
        select.addFilter("DocumentType__Name", "DocumentType__Name", DataFieldType.String);
        select.addFilter("MovementDate", "MovementDate", DataFieldType.Date);
        select.addFilter("PrimaryQuantity", "PrimaryQuantity", DataFieldType.Decimal);
        select.addFilter("Product__Code", "Product__Code", DataFieldType.String);
        select.addFilter("Product__Name", "Product__Name", DataFieldType.String);
        select.addFilter("Quantity", "Quantity", DataFieldType.Decimal);
        select.addFilter("SourceModule", "SourceModule", DataFieldType.String);
        select.addFilter("SourceTable", "SourceTable", DataFieldType.String);
        select.addFilter("TradeType", "TradeType", DataFieldType.String);
        select.addFilter("UnitCost", "UnitCost", DataFieldType.Decimal);
        select.addFilter("UnitOfMeasure__Code", "UnitOfMeasure__Code", DataFieldType.String);
        select.displayLabels().put("UnitOfMeasure__Name", "Current Unit");
        select.addFilter("UnitOfMeasure__Name", "UnitOfMeasure__Name", DataFieldType.String)
                .setTitleKey(select.displayLabels().get("UnitOfMeasure__Name"));
        select.displayLabels().put("UnitOfMeasureName", "Recorded Unit");
        select.addFilter("UnitOfMeasureName", "UnitOfMeasureName", DataFieldType.String)
                .setTitleKey(select.displayLabels().get("UnitOfMeasureName"));
        select.addFilter("UnitRatio", "UnitRatio", DataFieldType.Decimal);
        select.addFilter("Warehouse__Code", "Warehouse__Code", DataFieldType.String);
        select.addFilter("Warehouse__Name", "Warehouse__Name", DataFieldType.String);
        select.columnTypes().put("Id", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("TradeTypeId", EnumSet.of(DataColumnType.Integer));
        select.columnTypes().put("TradeType", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("ProductId", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("WarehouseId", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("MovementDate", EnumSet.of(DataColumnType.Date));
        select.columnTypes().put("Direction", EnumSet.of(DataColumnType.Integer));
        select.columnTypes().put("Quantity", EnumSet.of(DataColumnType.Decimal));
        select.columnTypes().put("PrimaryQuantity", EnumSet.of(DataColumnType.Decimal));
        select.columnTypes().put("UnitOfMeasureId", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("UnitOfMeasureName", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("UnitRatio", EnumSet.of(DataColumnType.Decimal));
        select.columnTypes().put("UnitCost", EnumSet.of(DataColumnType.Decimal));
        select.columnTypes().put("CostAmount", EnumSet.of(DataColumnType.Currency));
        select.columnTypes().put("SourceModule", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("SourceTable", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("SourceId", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("DocumentTypeId", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("DocumentCode", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("DocumentDate", EnumSet.of(DataColumnType.Date));
        select.columnTypes().put("CreatedAt", EnumSet.of(DataColumnType.DateTime));
        select.columnTypes().put("CreatedBy", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("Product__Code", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("Product__Name", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("Warehouse__Code", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("Warehouse__Name", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("UnitOfMeasure__Code", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("UnitOfMeasure__Name", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("DocumentType__Code", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("DocumentType__Name", EnumSet.of(DataColumnType.Text));
    }
    /** Registers the StockReservation module. */
    static void registerStockReservation() {
        String sql = """
                select
                   StockReservation.Id,
                   StockReservation.ProductId,
                   StockReservation.WarehouseId,
                   StockReservation.ReservedQuantity,
                   StockReservation.ExecutedQuantity,
                   StockReservation.SourceModule,
                   StockReservation.SourceTable,
                   StockReservation.SourceId,
                   StockReservation.SourceLineId,
                   StockReservation.CreatedAt,
                   Product.Code as Product__Code,
                   Product.Name as Product__Name,
                   Warehouse.Code as Warehouse__Code,
                   Warehouse.Name as Warehouse__Name
                from
                  StockReservation
                    left join Product Product on Product.Id = StockReservation.ProductId
                    left join Warehouse Warehouse on Warehouse.Id = StockReservation.WarehouseId
                """;
        var module = DataRegistry.addModule("StockReservation", "Stock Reservations", null, sql);
        var tblTop = module.table();
        tblTop.setName("StockReservation");
        tblTop.setKeyField("Id");
        tblTop.setUiVisible(false);
        tblTop.addId("Id").setNullable(false);
        tblTop.addString("ProductId", 40, null, "Product", EnumSet.of(FieldFlags.Required)).setNullable(false);
        tblTop.addString("WarehouseId", 40, null, null, EnumSet.of(FieldFlags.Required))
                .setNullable(false).setLookupSource("Warehouse");
        tblTop.addDecimal("ReservedQuantity", null, 4, null, EnumSet.of(FieldFlags.Required))
                .setNullable(false).setDefaultValue("0");
        tblTop.addDecimal("ExecutedQuantity", null, 4, null, EnumSet.of(FieldFlags.Required))
                .setNullable(false).setDefaultValue("0");
        tblTop.addString("SourceModule", 96, null, null, EnumSet.of(FieldFlags.Required)).setNullable(false);
        tblTop.addString("SourceTable", 96, null, null, EnumSet.of(FieldFlags.Required)).setNullable(false);
        tblTop.addString("SourceId", 40, null, null, EnumSet.of(FieldFlags.Hidden, FieldFlags.Required))
                .setNullable(false);
        tblTop.addString("SourceLineId", 40, null, null, EnumSet.of(FieldFlags.Hidden, FieldFlags.Required))
                .setNullable(false);
        tblTop.addDateTime("CreatedAt", null, null, EnumSet.of(FieldFlags.Required, FieldFlags.ReadOnlyUI))
                .setNullable(false);
        addProduct(tblTop);
        var select = module.selectList().getFirst();
        select.addFilter("CreatedAt", "CreatedAt", DataFieldType.DateTime);
        select.addFilter("ExecutedQuantity", "ExecutedQuantity", DataFieldType.Decimal);
        select.addFilter("Product__Code", "Product__Code", DataFieldType.String);
        select.addFilter("Product__Name", "Product__Name", DataFieldType.String);
        select.addFilter("ReservedQuantity", "ReservedQuantity", DataFieldType.Decimal);
        select.addFilter("SourceModule", "SourceModule", DataFieldType.String);
        select.addFilter("SourceTable", "SourceTable", DataFieldType.String);
        select.addFilter("Warehouse__Code", "Warehouse__Code", DataFieldType.String);
        select.addFilter("Warehouse__Name", "Warehouse__Name", DataFieldType.String);
        select.columnTypes().put("Id", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("ProductId", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("WarehouseId", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("ReservedQuantity", EnumSet.of(DataColumnType.Decimal));
        select.columnTypes().put("ExecutedQuantity", EnumSet.of(DataColumnType.Decimal));
        select.columnTypes().put("SourceModule", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("SourceTable", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("SourceId", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("SourceLineId", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("CreatedAt", EnumSet.of(DataColumnType.DateTime));
        select.columnTypes().put("Product__Code", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("Product__Name", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("Warehouse__Code", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("Warehouse__Name", EnumSet.of(DataColumnType.Text));
    }
}
