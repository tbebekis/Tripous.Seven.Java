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

import minierp.common.TradeType;
import tripous.data.*;

/** Defines document types, numbering and posting options. */
final class RegistryDocumentType {
    //  ● List definition
    /** Configures filters and column types for the document type list. */
    private static void configureList(SelectDef select) {
        select.addFilter("Name", "Name", DataFieldType.String);
        select.addFilter("AccountingDirection", "AccountingDirection", DataFieldType.Integer);
        select.addFilter("AffectsAccounting", "AffectsAccounting", DataFieldType.Boolean);
        select.addFilter("AffectsFinancial", "AffectsFinancial", DataFieldType.Boolean);
        select.addFilter("AffectsStock", "AffectsStock", DataFieldType.Boolean);
        select.addFilter("AllowManualNumber", "AllowManualNumber", DataFieldType.Boolean);
        select.addFilter("AutoComplete", "AutoComplete", DataFieldType.Boolean);
        select.addFilter("Code", "Code", DataFieldType.String);
        select.addFilter("DisplayOrder", "DisplayOrder", DataFieldType.Integer);
        select.addFilter("FinancialDirection", "FinancialDirection", DataFieldType.Integer);
        select.addFilter("IsActive", "IsActive", DataFieldType.Boolean);
        select.addFilter("IsCancellation", "IsCancellation", DataFieldType.Boolean);
        select.addFilter("IsSystem", "IsSystem", DataFieldType.Boolean);
        select.addFilter("ModuleName", "ModuleName", DataFieldType.String);
        select.addFilter("NumberSeries__Code", "NumberSeries__Code", DataFieldType.String);
        select.addFilter("NumberSeries__Name", "NumberSeries__Name", DataFieldType.String);
        select.addFilter("PrintTemplate", "PrintTemplate", DataFieldType.String);
        select.addFilter("ReportName", "ReportName", DataFieldType.String);
        select.addFilter("StockDirection", "StockDirection", DataFieldType.Integer);
        select.addFilter("TradeType", "TradeType", DataFieldType.String);
        select.addFilter("CancellationTarget__Code", "CancellationTarget__Code", DataFieldType.String);
        select.addFilter("CancellationTarget__Name", "CancellationTarget__Name", DataFieldType.String);
        select.columnTypes().put("Id", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("Code", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("Name", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("TradeTypeId", EnumSet.of(DataColumnType.Integer));
        select.columnTypes().put("TradeType", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("NumberSeriesId", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("ModuleName", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("IsActive", EnumSet.of(DataColumnType.Boolean));
        select.columnTypes().put("IsSystem", EnumSet.of(DataColumnType.Boolean));
        select.columnTypes().put("AllowManualNumber", EnumSet.of(DataColumnType.Boolean));
        select.columnTypes().put("AutoComplete", EnumSet.of(DataColumnType.Boolean));
        select.columnTypes().put("AffectsStock", EnumSet.of(DataColumnType.Boolean));
        select.columnTypes().put("AffectsFinancial", EnumSet.of(DataColumnType.Boolean));
        select.columnTypes().put("AffectsAccounting", EnumSet.of(DataColumnType.Boolean));
        select.columnTypes().put("StockDirection", EnumSet.of(DataColumnType.Integer));
        select.columnTypes().put("FinancialDirection", EnumSet.of(DataColumnType.Integer));
        select.columnTypes().put("AccountingDirection", EnumSet.of(DataColumnType.Integer));
        select.columnTypes().put("IsCancellation", EnumSet.of(DataColumnType.Boolean));
        select.columnTypes().put("CancellationTargetId", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("CancellationTarget__Code", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("CancellationTarget__Name", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("PrintTemplate", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("ReportName", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("DisplayOrder", EnumSet.of(DataColumnType.Integer));
        select.columnTypes().put("NumberSeries__Code", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("NumberSeries__Name", EnumSet.of(DataColumnType.Text));
    }

    //  ● Construction
    /** Prevents construction of this utility class. */
    private RegistryDocumentType() {
    }

    //  ● Registration
    /** Registers the document type module and its number series projection. */
    static void registerDocumentType() {
        String sql = """
                select
                   DocumentType.Id,
                   DocumentType.Code,
                   DocumentType.Name,
                   DocumentType.TradeTypeId,
                   case
                      when DocumentType.TradeTypeId = 0 then 'None'
                      when DocumentType.TradeTypeId = 1 then 'Sales'
                      when DocumentType.TradeTypeId = 2 then 'Purchases'
                      when DocumentType.TradeTypeId = 3 then 'Warehouse'
                      when DocumentType.TradeTypeId = 4 then 'Financial'
                      when DocumentType.TradeTypeId = 5 then 'Accounting'
                      else ''
                   end as TradeType,
                   DocumentType.NumberSeriesId,
                   DocumentType.ModuleName,
                   DocumentType.IsActive,
                   DocumentType.IsSystem,
                   DocumentType.AllowManualNumber,
                   DocumentType.AutoComplete,
                   DocumentType.AffectsStock,
                   DocumentType.AffectsFinancial,
                   DocumentType.AffectsAccounting,
                   DocumentType.StockDirection,
                   DocumentType.FinancialDirection,
                   DocumentType.AccountingDirection,
                   DocumentType.IsCancellation,
                   DocumentType.CancellationTargetId,
                   DocumentType.PrintTemplate,
                   DocumentType.ReportName,
                   DocumentType.DisplayOrder,
                   NumberSeries.Code as NumberSeries__Code,
                   NumberSeries.Name as NumberSeries__Name,
                   COALESCE(CancellationTarget.Code, '') as CancellationTarget__Code,
                   COALESCE(CancellationTarget.Name, '') as CancellationTarget__Name
                from
                  DocumentType
                    left join DocumentType CancellationTarget on CancellationTarget.Id = DocumentType.CancellationTargetId
                    left join %s NumberSeries on NumberSeries.Id = DocumentType.NumberSeriesId
                """.formatted(DbConfig.sysNumberSeriesTableName());
        var module = DataRegistry.addModule("DocumentType", "Document Types", null, sql);
        var tblTop = module.table();
        tblTop.setName("DocumentType");
        tblTop.setKeyField("Id");
        tblTop.fieldGroups().addAll(List.of("Posting", "Cancellation", "Output", "Appearance", "Notes"));
        tblTop.addId("Id").setNullable(false);
        tblTop.addString("Code", 40, null, null, EnumSet.of(FieldFlags.Required, FieldFlags.ReadOnlyEdit))
                .setNullable(false);
        tblTop.addString("Name", 96, null, null, EnumSet.of(FieldFlags.Required)).setNullable(false);
        tblTop.addInteger("TradeTypeId", null, "Trade Type", EnumSet.of(FieldFlags.Required))
                .setNullable(false).setLookupSource(TradeType.class.getSimpleName());
        tblTop.addString("NumberSeriesId", 40, null, null, EnumSet.of(FieldFlags.Required))
                .setNullable(false).setLookupSource(DbConfig.sysNumberSeriesTableName());
        tblTop.addString("ModuleName", 96, null, null, EnumSet.of(FieldFlags.Required))
                .setNullable(false).setLookupSource("ModuleName");
        tblTop.addBoolean("IsActive", null, null, EnumSet.of(FieldFlags.Required))
                .setNullable(false).setDefaultValue("true");
        tblTop.addBoolean("IsSystem", null, null, EnumSet.of(FieldFlags.Required))
                .setNullable(false).setDefaultValue("false");
        tblTop.addBoolean("AllowManualNumber", null, null, EnumSet.of(FieldFlags.Required))
                .setNullable(false).setDefaultValue("false");
        tblTop.addBoolean("AutoComplete", null, null, EnumSet.of(FieldFlags.Required))
                .setNullable(false).setDefaultValue("false");
        tblTop.addBoolean("AffectsStock", null, null, EnumSet.of(FieldFlags.Required))
                .setNullable(false).setDefaultValue("false").setGroup("Posting");
        tblTop.addBoolean("AffectsFinancial", null, null, EnumSet.of(FieldFlags.Required))
                .setNullable(false).setDefaultValue("false").setGroup("Posting");
        tblTop.addBoolean("AffectsAccounting", null, null, EnumSet.of(FieldFlags.Required))
                .setNullable(false).setDefaultValue("false").setGroup("Posting");
        tblTop.addInteger("StockDirection", null, null, EnumSet.of(FieldFlags.Required))
                .setNullable(false).setDefaultValue("0").setGroup("Posting");
        tblTop.addInteger("FinancialDirection", null, null, EnumSet.of(FieldFlags.Required))
                .setNullable(false).setDefaultValue("0").setGroup("Posting");
        tblTop.addInteger("AccountingDirection", null, null, EnumSet.of(FieldFlags.Required))
                .setNullable(false).setDefaultValue("0").setGroup("Posting");
        tblTop.addBoolean("IsCancellation", null, null, EnumSet.of(FieldFlags.Required))
                .setNullable(false).setDefaultValue("false").setGroup("Cancellation");
        tblTop.addString("CancellationTargetId", 40)
                .setNullable(true).setGroup("Cancellation").setLookupSource("DocumentType");
        tblTop.addString("PrintTemplate", 96).setNullable(true).setGroup("Output");
        tblTop.addString("ReportName", 96).setNullable(true).setGroup("Output");
        tblTop.addInteger("DisplayOrder", null, null, EnumSet.of(FieldFlags.Required))
                .setNullable(false).setDefaultValue("0");
        tblTop.addTextBlob("Remarks").setNullable(true).setLargeMemo().setGroup("Notes");
        configureList(module.selectList().getFirst());
    }
}
