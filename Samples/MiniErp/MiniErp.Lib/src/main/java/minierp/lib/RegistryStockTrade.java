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

import minierp.common.StockTradeOperation;
import minierp.common.TradeStatus;
import minierp.common.TradeType;
import tripous.TypeStore;
import tripous.data.*;

/** Defines warehouse receipts, issues and transfers. */
final class RegistryStockTrade {
    //  ● List and detail definitions
    /** Defines the stock transaction filters and projected column types. */
    private static void configureList(SelectDef select) {
        select.addFilter("CancelledAt", "CancelledAt", DataFieldType.DateTime);
        select.addFilter("CancelledBy", "CancelledBy", DataFieldType.String);
        select.addFilter("Code", "Code", DataFieldType.String);
        select.addFilter("CreatedAt", "CreatedAt", DataFieldType.DateTime);
        select.addFilter("CreatedBy", "CreatedBy", DataFieldType.String);
        select.addFilter("DocumentDate", "DocumentDate", DataFieldType.Date);
        select.addFilter("DocumentType__Code", "DocumentType__Code", DataFieldType.String);
        select.addFilter("DocumentType__Name", "DocumentType__Name", DataFieldType.String);
        select.addFilter("IsCancelled", "IsCancelled", DataFieldType.Boolean);
        select.addFilter("IsLocked", "IsLocked", DataFieldType.Boolean);
        select.addFilter("ModifiedAt", "ModifiedAt", DataFieldType.DateTime);
        select.addFilter("ModifiedBy", "ModifiedBy", DataFieldType.String);
        select.addFilter("PostedAt", "PostedAt", DataFieldType.DateTime);
        select.addFilter("PostedBy", "PostedBy", DataFieldType.String);
        select.addFilter("PostingDate", "PostingDate", DataFieldType.Date);
        select.addFilter("Remarks", "Remarks", DataFieldType.String);
        select.addFilter("StockTradeOperation", "StockTradeOperation", DataFieldType.String);
        select.addFilter("TotalCostAmount", "TotalCostAmount", DataFieldType.Decimal);
        select.addFilter("ToWarehouse__Code", "ToWarehouse__Code", DataFieldType.String);
        select.addFilter("ToWarehouse__Name", "ToWarehouse__Name", DataFieldType.String);
        select.addFilter("TradeStatus", "TradeStatus", DataFieldType.String);
        select.addFilter("TradeType", "TradeType", DataFieldType.String);
        select.addFilter("Warehouse__Code", "Warehouse__Code", DataFieldType.String);
        select.addFilter("Warehouse__Name", "Warehouse__Name", DataFieldType.String);
        select.addFilter("CancelsStockTrade__Code", "CancelsStockTrade__Code", DataFieldType.String);
        select.addFilter("CancelledByStockTrade__Code", "CancelledByStockTrade__Code", DataFieldType.String);
        select.columnTypes().put("Id", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("DocumentTypeId", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("Code", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("TradeTypeId", EnumSet.of(DataColumnType.Integer));
        select.columnTypes().put("TradeType", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("OperationTypeId", EnumSet.of(DataColumnType.Integer));
        select.columnTypes().put("StockTradeOperation", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("StatusId", EnumSet.of(DataColumnType.Integer));
        select.columnTypes().put("TradeStatus", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("WarehouseId", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("ToWarehouseId", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("DocumentDate", EnumSet.of(DataColumnType.Date));
        select.columnTypes().put("PostingDate", EnumSet.of(DataColumnType.Date));
        select.columnTypes().put("IsLocked", EnumSet.of(DataColumnType.Boolean));
        select.columnTypes().put("IsCancelled", EnumSet.of(DataColumnType.Boolean));
        select.columnTypes().put("TotalCostAmount", EnumSet.of(DataColumnType.Currency));
        select.columnTypes().put("Remarks", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("CancelsStockTradeId", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("CancelsStockTrade__Code", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("CancelledByStockTradeId", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("CancelledByStockTrade__Code", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("CreatedAt", EnumSet.of(DataColumnType.DateTime));
        select.columnTypes().put("CreatedBy", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("ModifiedAt", EnumSet.of(DataColumnType.DateTime));
        select.columnTypes().put("ModifiedBy", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("PostedAt", EnumSet.of(DataColumnType.DateTime));
        select.columnTypes().put("PostedBy", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("CancelledAt", EnumSet.of(DataColumnType.DateTime));
        select.columnTypes().put("CancelledBy", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("DocumentType__Code", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("DocumentType__Name", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("Warehouse__Code", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("Warehouse__Name", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("ToWarehouse__Code", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("ToWarehouse__Name", EnumSet.of(DataColumnType.Text));
    }
    /** Adds the stock lines with their product and unit snapshots. */
    private static void addLines(TableDef tbl) {
        var tblLines = tbl.addDetail("StockTradeLine", "Id", "StockTradeId");
        tblLines.setTitleKey("Lines");
        var readOnly = EnumSet.of(FieldFlags.ReadOnlyUI);
        tblLines.addId();
        tblLines.addString("StockTradeId", 40, null, null, EnumSet.of(FieldFlags.Hidden, FieldFlags.Required));
        tblLines.addInteger("DisplayOrder", null, null, readOnly).setDefaultValue("0");
        tblLines.addString("ProductId", 40, null, "Product", EnumSet.of(FieldFlags.Required)).setLocator("Product");
        var tblProduct = tblLines.addJoin("ProductId", "Product", "Product", "Id");
        tblProduct.addString("Code", 40);
        tblProduct.addString("Name", 96);
        tblLines.addString("ProductCode", 40).setSnapshotOf("Product.Code");
        tblLines.addString("ProductName", 128).setSnapshotOf("Product.Name");
        tblLines.addString("WarehouseId", 40).setLookupSource("Warehouse");
        tblLines.addString("UnitOfMeasureId", 40, null, "Unit of Measure").setLookupSource("UnitOfMeasure");
        tblLines.addString("UnitOfMeasureName", 40, null, null, EnumSet.of(FieldFlags.Hidden))
                .setSnapshotOf("UnitOfMeasure.Name");
        tblLines.addDecimal("UnitRatio", null, 4, null, readOnly).setDefaultValue("1");
        tblLines.addDecimal("Quantity", null, 4).setDefaultValue("1");
        tblLines.addDecimal("PrimaryQuantity", null, 4, null, readOnly).setDefaultValue("0");
        tblLines.addDecimal("UnitCost", null, 4).setDefaultValue("0");
        tblLines.addDecimal("CostAmount", null, 4, null, readOnly).setDefaultValue("0");
        tblLines.addString("SourceTradeLineId", 40, null, null, readOnly);
        tblLines.addString("SourceStockTradeLineId", 40, null, null, readOnly);
        tblLines.addString("Remarks", 512);
    }

    //  ● Construction
    /** Prevents construction of this utility class. */
    private RegistryStockTrade() {
    }

    //  ● Registration
    /** Registers the stock transaction module and draft number series. */
    static void registerStockTrade() {
        TypeStore.register(StockTradeDataModule.class);
        String sql = """
                select
                   StockTrade.Id,
                   StockTrade.DocumentTypeId,
                   StockTrade.Code,
                   StockTrade.TradeTypeId,
                   case
                      when StockTrade.TradeTypeId = 0 then 'None'
                      when StockTrade.TradeTypeId = 1 then 'Sales'
                      when StockTrade.TradeTypeId = 2 then 'Purchases'
                      when StockTrade.TradeTypeId = 3 then 'Warehouse'
                      when StockTrade.TradeTypeId = 4 then 'Financial'
                      when StockTrade.TradeTypeId = 5 then 'Accounting'
                      else ''
                   end as TradeType,
                   StockTrade.OperationTypeId,
                   case
                      when StockTrade.OperationTypeId = 0 then 'None'
                      when StockTrade.OperationTypeId = 1 then 'Transfer'
                      when StockTrade.OperationTypeId = 2 then 'Receipt'
                      when StockTrade.OperationTypeId = 3 then 'Issue'
                      else ''
                   end as StockTradeOperation,
                   StockTrade.StatusId,
                   case
                      when StockTrade.StatusId = 0 then 'None'
                      when StockTrade.StatusId = 1 then 'Draft'
                      when StockTrade.StatusId = 2 then 'Posted'
                      when StockTrade.StatusId = 3 then 'Cancelled'
                      when StockTrade.StatusId = 4 then 'Completed'
                      else ''
                   end as TradeStatus,
                   StockTrade.WarehouseId,
                   StockTrade.ToWarehouseId,
                   StockTrade.DocumentDate,
                   StockTrade.PostingDate,
                   StockTrade.IsLocked,
                   StockTrade.IsCancelled,
                   StockTrade.TotalCostAmount,
                   StockTrade.Remarks,
                   StockTrade.CancelsStockTradeId,
                   StockTrade.CancelledByStockTradeId,
                   StockTrade.CreatedAt,
                   CreatedBy.UserName as CreatedBy,
                   StockTrade.ModifiedAt,
                   ModifiedBy.UserName as ModifiedBy,
                   StockTrade.PostedAt,
                   PostedBy.UserName as PostedBy,
                   StockTrade.CancelledAt,
                   CancelledBy.UserName as CancelledBy,
                   COALESCE(DocumentType.Code, '') as DocumentType__Code,
                   COALESCE(DocumentType.Name, '') as DocumentType__Name,
                   COALESCE(Warehouse.Code, '') as Warehouse__Code,
                   COALESCE(Warehouse.Name, '') as Warehouse__Name,
                   COALESCE(ToWarehouse.Code, '') as ToWarehouse__Code,
                   COALESCE(ToWarehouse.Name, '') as ToWarehouse__Name,
                   COALESCE(CancelsStockTrade.Code, '') as CancelsStockTrade__Code,
                   COALESCE(CancelledByStockTrade.Code, '') as CancelledByStockTrade__Code
                from
                  StockTrade
                    left join StockTrade CancelsStockTrade on CancelsStockTrade.Id = StockTrade.CancelsStockTradeId
                    left join StockTrade CancelledByStockTrade on CancelledByStockTrade.Id = StockTrade.CancelledByStockTradeId
                    left join DocumentType DocumentType on DocumentType.Id = StockTrade.DocumentTypeId
                    left join Warehouse Warehouse on Warehouse.Id = StockTrade.WarehouseId
                    left join Warehouse ToWarehouse on ToWarehouse.Id = StockTrade.ToWarehouseId
                    left join %1$s CreatedBy on CreatedBy.Id = StockTrade.CreatedBy
                    left join %1$s ModifiedBy on ModifiedBy.Id = StockTrade.ModifiedBy
                    left join %1$s PostedBy on PostedBy.Id = StockTrade.PostedBy
                    left join %1$s CancelledBy on CancelledBy.Id = StockTrade.CancelledBy
                """.formatted(DbConfig.sysAppUserTableName());
        var module = DataRegistry.addModule("StockTrade", "Stock Transactions", StockTradeDataModule.class.getName(), sql);
        module.setCodeProvider("DRAFT-StockTrade");
        var tbl = module.table();
        tbl.setName("StockTrade");
        tbl.fieldGroups().addAll(List.of("Totals", "Relations", "Audit", "Notes"));
        var required = EnumSet.of(FieldFlags.Required);
        var readOnly = EnumSet.of(FieldFlags.ReadOnlyUI);
        var requiredReadOnly = EnumSet.of(FieldFlags.Required, FieldFlags.ReadOnlyUI);
        tbl.addId();
        tbl.addString("DocumentTypeId", 40, null, "Document Type", requiredReadOnly).setLookupSource("DocumentType");
        tbl.addString("Code", 40, null, null, requiredReadOnly);
        tbl.addInteger("TradeTypeId", null, "Trade Type", requiredReadOnly).setLookupSource(TradeType.class.getSimpleName());
        tbl.addInteger("OperationTypeId", null, "Operation", required).setLookupSource(StockTradeOperation.class.getSimpleName());
        tbl.addInteger("StatusId", null, "Status", requiredReadOnly).setLookupSource(TradeStatus.class.getSimpleName());
        tbl.addString("WarehouseId", 40, null, null, required).setLookupSource("Warehouse");
        tbl.addString("ToWarehouseId", 40, null, "Destination").setLookupSource("Warehouse");
        tbl.addDate("DocumentDate", null, null, required);
        tbl.addDate("PostingDate", null, null, readOnly);
        tbl.addBoolean("IsLocked", null, null, readOnly).setDefaultValue("false");
        tbl.addBoolean("IsCancelled", null, null, readOnly).setDefaultValue("false");
        tbl.addDecimal("TotalCostAmount", "Totals", 4, null, readOnly).setDefaultValue("0");
        tbl.addString("Remarks", 512, "Notes", null, EnumSet.of(FieldFlags.Memo));
        for (String alias : List.of("CancelsStockTrade", "CancelledByStockTrade")) {
            String relationTitle = alias.equals("CancelsStockTrade") ? "Cancels Document" : "Cancelled By Document";
            tbl.addString(alias + "Id", 40, "Relations", relationTitle, readOnly).setLocator("StockTrade");
            tbl.addJoin(alias + "Id", "StockTrade", alias, "Id").addString("Code", 40);
        }
        for (String action : List.of("Created", "Modified", "Posted", "Cancelled")) {
            var flags = action.equals("Created") ? requiredReadOnly : readOnly;
            tbl.addDateTime(action + "At", "Audit", null, flags);
            tbl.addString(action + "By", 40, "Audit", null, flags).setLookupSource(DbConfig.sysAppUserTableName());
        }
        addLines(tbl);
        configureList(module.selectList().getFirst());
    }
}
