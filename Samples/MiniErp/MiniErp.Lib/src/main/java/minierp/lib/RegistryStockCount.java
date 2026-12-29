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

import minierp.common.TradeStatus;
import minierp.common.TradeType;
import tripous.TypeStore;
import tripous.data.*;

/** Defines physical stock counts and their inventory snapshots. */
final class RegistryStockCount {
    //  ● List and detail definitions
    /** Defines the stock count filters and projected column types. */
    private static void configureList(SelectDef select) {
        select.addFilter("Code", "Code", DataFieldType.String);
        select.addFilter("CountDate", "CountDate", DataFieldType.Date);
        select.addFilter("CreatedAt", "CreatedAt", DataFieldType.DateTime);
        select.addFilter("CreatedBy", "CreatedBy", DataFieldType.String);
        select.addFilter("DocumentType__Code", "DocumentType__Code", DataFieldType.String);
        select.addFilter("DocumentType__Name", "DocumentType__Name", DataFieldType.String);
        select.addFilter("ModifiedAt", "ModifiedAt", DataFieldType.DateTime);
        select.addFilter("ModifiedBy", "ModifiedBy", DataFieldType.String);
        select.addFilter("TradeStatus", "TradeStatus", DataFieldType.String);
        select.addFilter("TradeType", "TradeType", DataFieldType.String);
        select.addFilter("Warehouse__Code", "Warehouse__Code", DataFieldType.String);
        select.addFilter("Warehouse__Name", "Warehouse__Name", DataFieldType.String);
        select.addFilter("CancelledDocument__Code", "CancelledDocument__Code", DataFieldType.String);
        select.addFilter("CancellationDocument__Code", "CancellationDocument__Code", DataFieldType.String);
        select.columnTypes().put("Id", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("DocumentTypeId", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("Code", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("TradeTypeId", EnumSet.of(DataColumnType.Integer));
        select.columnTypes().put("TradeType", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("StatusId", EnumSet.of(DataColumnType.Integer));
        select.columnTypes().put("TradeStatus", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("WarehouseId", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("CountDate", EnumSet.of(DataColumnType.Date));
        select.columnTypes().put("CancelledDocumentId", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("CancelledDocument__Code", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("CancellationDocumentId", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("CancellationDocument__Code", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("CreatedAt", EnumSet.of(DataColumnType.DateTime));
        select.columnTypes().put("CreatedBy", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("ModifiedAt", EnumSet.of(DataColumnType.DateTime));
        select.columnTypes().put("ModifiedBy", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("DocumentType__Code", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("DocumentType__Name", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("Warehouse__Code", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("Warehouse__Name", EnumSet.of(DataColumnType.Text));
    }
    /** Adds the physical count, captured system quantity and signed differences. */
    private static void addLines(TableDef tbl) {
        var tblLines = tbl.addDetail("StockCountLine", "Id", "StockCountId");
        tblLines.setTitleKey("Lines");
        var readOnly = EnumSet.of(FieldFlags.ReadOnlyUI);
        tblLines.addId();
        tblLines.addString("StockCountId", 40, null, null, EnumSet.of(FieldFlags.Hidden, FieldFlags.Required));
        tblLines.addInteger("DisplayOrder", null, null, readOnly).setDefaultValue("0");
        tblLines.addString("ProductId", 40, null, "Product", EnumSet.of(FieldFlags.Required)).setLocator("Product");
        var tblProduct = tblLines.addJoin("ProductId", "Product", "Product", "Id");
        tblProduct.addString("Code", 40);
        tblProduct.addString("Name", 96);
        tblLines.addString("ProductCode", 40).setSnapshotOf("Product.Code");
        tblLines.addString("ProductName", 96).setSnapshotOf("Product.Name");
        tblLines.addString("UnitOfMeasureId", 40, null, "Primary Unit", readOnly).setLookupSource("UnitOfMeasure");
        tblLines.addDecimal("SystemQuantity", null, 4, null, readOnly).setDefaultValue("0");
        tblLines.addDecimal("CountedQuantity", null, 4).setDefaultValue("0");
        tblLines.addDecimal("DifferenceQuantity", null, 4, null, readOnly).setDefaultValue("0");
        tblLines.addDecimal("UnitCost", null, 4).setDefaultValue("0");
        tblLines.addDecimal("DifferenceCostAmount", null, 4, null, readOnly).setDefaultValue("0");
        tblLines.addString("Remarks", 512);
    }

    //  ● Construction
    /** Prevents construction of this utility class. */
    private RegistryStockCount() {
    }

    //  ● Registration
    /** Registers the stock count document and its lines. */
    static void registerStockCount() {
        TypeStore.register(StockCountDataModule.class);
        String sql = """
                select
                   StockCount.Id,
                   StockCount.DocumentTypeId,
                   StockCount.Code,
                   StockCount.TradeTypeId,
                   case
                      when StockCount.TradeTypeId = 0 then 'None'
                      when StockCount.TradeTypeId = 1 then 'Sales'
                      when StockCount.TradeTypeId = 2 then 'Purchases'
                      when StockCount.TradeTypeId = 3 then 'Warehouse'
                      when StockCount.TradeTypeId = 4 then 'Financial'
                      when StockCount.TradeTypeId = 5 then 'Accounting'
                      else ''
                   end as TradeType,
                   StockCount.StatusId,
                   case
                      when StockCount.StatusId = 0 then 'None'
                      when StockCount.StatusId = 1 then 'Draft'
                      when StockCount.StatusId = 2 then 'Posted'
                      when StockCount.StatusId = 3 then 'Cancelled'
                      when StockCount.StatusId = 4 then 'Completed'
                      else ''
                   end as TradeStatus,
                   StockCount.WarehouseId,
                   StockCount.CountDate,
                   StockCount.CancelledDocumentId,
                   StockCount.CancellationDocumentId,
                   StockCount.CreatedAt,
                   CreatedBy.UserName as CreatedBy,
                   StockCount.ModifiedAt,
                   ModifiedBy.UserName as ModifiedBy,
                   COALESCE(DocumentType.Code, '') as DocumentType__Code,
                   COALESCE(DocumentType.Name, '') as DocumentType__Name,
                   COALESCE(Warehouse.Code, '') as Warehouse__Code,
                   COALESCE(Warehouse.Name, '') as Warehouse__Name,
                   COALESCE(CancelledDocument.Code, '') as CancelledDocument__Code,
                   COALESCE(CancellationDocument.Code, '') as CancellationDocument__Code
                from
                  StockCount
                    left join StockCount CancelledDocument on CancelledDocument.Id = StockCount.CancelledDocumentId
                    left join StockCount CancellationDocument on CancellationDocument.Id = StockCount.CancellationDocumentId
                    left join DocumentType DocumentType on DocumentType.Id = StockCount.DocumentTypeId
                    left join Warehouse Warehouse on Warehouse.Id = StockCount.WarehouseId
                    left join %1$s CreatedBy on CreatedBy.Id = StockCount.CreatedBy
                    left join %1$s ModifiedBy on ModifiedBy.Id = StockCount.ModifiedBy
                """.formatted(DbConfig.sysAppUserTableName());
        var module = DataRegistry.addModule("StockCount", "Stock Counts", StockCountDataModule.class.getName(), sql);
        module.setCodeProvider("DRAFT-StockCount");
        var tbl = module.table();
        tbl.setName("StockCount");
        tbl.fieldGroups().addAll(List.of("Relations", "Audit", "Notes"));
        var required = EnumSet.of(FieldFlags.Required);
        var readOnly = EnumSet.of(FieldFlags.ReadOnlyUI);
        var requiredReadOnly = EnumSet.of(FieldFlags.Required, FieldFlags.ReadOnlyUI);
        tbl.addId();
        tbl.addString("DocumentTypeId", 40, null, "Document Type", requiredReadOnly).setLookupSource("DocumentType");
        tbl.addString("Code", 40, null, null, requiredReadOnly);
        tbl.addInteger("TradeTypeId", null, "Trade Type", requiredReadOnly).setLookupSource(TradeType.class.getSimpleName());
        tbl.addInteger("StatusId", null, "Status", requiredReadOnly).setLookupSource(TradeStatus.class.getSimpleName());
        tbl.addString("WarehouseId", 40, null, null, required).setLookupSource("Warehouse");
        tbl.addDate("CountDate", null, null, required);
        tbl.addTextBlob("Remarks", "Notes");
        for (String alias : List.of("CancelledDocument", "CancellationDocument")) {
            String relationTitle = alias.equals("CancelledDocument") ? "Cancels Document" : "Cancelled By Document";
            tbl.addString(alias + "Id", 40, "Relations", relationTitle, readOnly).setLocator("StockCount");
            tbl.addJoin(alias + "Id", "StockCount", alias, "Id").addString("Code", 40);
        }
        for (String action : List.of("Created", "Modified")) {
            var flags = action.equals("Created") ? requiredReadOnly : readOnly;
            tbl.addDateTime(action + "At", "Audit", null, flags);
            tbl.addString(action + "By", 40, "Audit", null, flags).setLookupSource(DbConfig.sysAppUserTableName());
        }
        addLines(tbl);
        configureList(module.selectList().getFirst());
    }
}
