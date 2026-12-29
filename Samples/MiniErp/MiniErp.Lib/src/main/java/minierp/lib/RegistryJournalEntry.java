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

/** Defines manual and generated journal entries and their lines. */
final class RegistryJournalEntry {
    //  ● List and detail definitions
    /** Defines the filters and projected column types for the journal list. */
    private static void configureList(SelectDef select) {
        select.addFilter("CancelledAt", "CancelledAt", DataFieldType.DateTime);
        select.addFilter("CancelledBy", "CancelledBy", DataFieldType.String);
        select.addFilter("Code", "Code", DataFieldType.String);
        select.addFilter("CreatedAt", "CreatedAt", DataFieldType.DateTime);
        select.addFilter("CreatedBy", "CreatedBy", DataFieldType.String);
        select.addFilter("DocumentCode", "DocumentCode", DataFieldType.String);
        select.addFilter("DocumentDate", "DocumentDate", DataFieldType.Date);
        select.addFilter("DocumentType__Code", "DocumentType__Code", DataFieldType.String);
        select.addFilter("DocumentType__Name", "DocumentType__Name", DataFieldType.String);
        select.addFilter("EntryDate", "EntryDate", DataFieldType.Date);
        select.addFilter("IsCancelled", "IsCancelled", DataFieldType.Boolean);
        select.addFilter("IsLocked", "IsLocked", DataFieldType.Boolean);
        select.addFilter("ModifiedAt", "ModifiedAt", DataFieldType.DateTime);
        select.addFilter("ModifiedBy", "ModifiedBy", DataFieldType.String);
        select.addFilter("PostedAt", "PostedAt", DataFieldType.DateTime);
        select.addFilter("PostedBy", "PostedBy", DataFieldType.String);
        select.addFilter("SourceModule", "SourceModule", DataFieldType.String);
        select.addFilter("SourceTable", "SourceTable", DataFieldType.String);
        select.addFilter("TotalCredit", "TotalCredit", DataFieldType.Decimal);
        select.addFilter("TotalDebit", "TotalDebit", DataFieldType.Decimal);
        select.addFilter("TradeStatus", "TradeStatus", DataFieldType.String);
        select.addFilter("TradeType", "TradeType", DataFieldType.String);
        select.addFilter("CancelledDocument__Code", "CancelledDocument__Code", DataFieldType.String);
        select.addFilter("CancellationDocument__Code", "CancellationDocument__Code", DataFieldType.String);
        select.columnTypes().put("Id", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("Code", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("DocumentTypeId", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("TradeTypeId", EnumSet.of(DataColumnType.Integer));
        select.columnTypes().put("TradeType", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("StatusId", EnumSet.of(DataColumnType.Integer));
        select.columnTypes().put("TradeStatus", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("EntryDate", EnumSet.of(DataColumnType.Date));
        select.columnTypes().put("DocumentDate", EnumSet.of(DataColumnType.Date));
        select.columnTypes().put("IsLocked", EnumSet.of(DataColumnType.Boolean));
        select.columnTypes().put("IsCancelled", EnumSet.of(DataColumnType.Boolean));
        select.columnTypes().put("TotalDebit", EnumSet.of(DataColumnType.Currency));
        select.columnTypes().put("TotalCredit", EnumSet.of(DataColumnType.Currency));
        select.columnTypes().put("SourceModule", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("SourceTable", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("SourceId", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("DocumentCode", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("CancelledDocumentId", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("CancelledDocument__Code", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("CancellationDocumentId", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("CancellationDocument__Code", EnumSet.of(DataColumnType.Text));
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
    }
    /** Adds the accounting lines in their declared order. */
    private static void addLines(TableDef tblTop) {
        var tblLines = tblTop.addDetail("JournalEntryLine", "Id", "JournalEntryId");
        tblLines.setKeyField("Id");
        tblLines.addId("Id").setNullable(false);
        tblLines.addString("JournalEntryId", 40, null, null, EnumSet.of(FieldFlags.Hidden, FieldFlags.Required))
                .setNullable(false);
        tblLines.addInteger("DisplayOrder", null, null, EnumSet.of(FieldFlags.Hidden, FieldFlags.Required))
                .setNullable(false);
        tblLines.addString("AccountId", 40, null, null, EnumSet.of(FieldFlags.Required))
                .setNullable(false).setLookupSource("Account");
        tblLines.addDecimal("DebitAmount", null, 4, null, EnumSet.of(FieldFlags.Required))
                .setNullable(false).setDefaultValue("0");
        tblLines.addDecimal("CreditAmount", null, 4, null, EnumSet.of(FieldFlags.Required))
                .setNullable(false).setDefaultValue("0");
        tblLines.addString("CurrencyId", 40).setNullable(true).setLookupSource("Currency");
        tblLines.addDecimal("ExchangeRate", null, 4, null, EnumSet.of(FieldFlags.Required))
                .setNullable(false).setDefaultValue("1");
        tblLines.addString("ReferenceNo", 40).setNullable(true);
        tblLines.addString("Remarks", 512).setNullable(true);
        tblLines.addString("SourceModule", 64).setNullable(true);
        tblLines.addString("SourceTable", 64).setNullable(true);
        tblLines.addString("SourceId", 40, null, null, EnumSet.of(FieldFlags.Hidden)).setNullable(true);
    }
    /** Adds a reference to the original or reversing entry. */
    private static void addRelation(TableDef tblTop, String alias) {
        var tblEntry = tblTop.addJoin(alias + "Id", "JournalEntry", alias, "Id");
        tblEntry.addId("Id").setNullable(false);
        tblEntry.addString("Code", 40, null, null, EnumSet.of(FieldFlags.Required, FieldFlags.ReadOnlyEdit, FieldFlags.ReadOnlyUI))
                .setNullable(false);
        tblEntry.addString("DocumentCode", 40, null, null, EnumSet.of(FieldFlags.ReadOnlyUI))
                .setNullable(true).setGroup("Document");
    }

    //  ● Construction
    /** Prevents construction. */
    private RegistryJournalEntry() {
    }

    //  ● Registration
    /** Registers the journal document and its draft numbering provider. */
    static void registerJournalEntry() {
        TypeStore.register(JournalEntryDataModule.class);
        String sql = """
                select
                   JournalEntry.Id,
                   JournalEntry.Code,
                   JournalEntry.DocumentTypeId,
                   JournalEntry.TradeTypeId,
                   case
                      when JournalEntry.TradeTypeId = 0 then 'None'
                      when JournalEntry.TradeTypeId = 1 then 'Sales'
                      when JournalEntry.TradeTypeId = 2 then 'Purchases'
                      when JournalEntry.TradeTypeId = 3 then 'Warehouse'
                      when JournalEntry.TradeTypeId = 4 then 'Financial'
                      when JournalEntry.TradeTypeId = 5 then 'Accounting'
                      else ''
                   end as TradeType,
                   JournalEntry.StatusId,
                   case
                      when JournalEntry.StatusId = 0 then 'None'
                      when JournalEntry.StatusId = 1 then 'Draft'
                      when JournalEntry.StatusId = 2 then 'Posted'
                      when JournalEntry.StatusId = 3 then 'Cancelled'
                      when JournalEntry.StatusId = 4 then 'Completed'
                      else ''
                   end as TradeStatus,
                   JournalEntry.EntryDate,
                   JournalEntry.DocumentDate,
                   JournalEntry.IsLocked,
                   JournalEntry.IsCancelled,
                   JournalEntry.TotalDebit,
                   JournalEntry.TotalCredit,
                   JournalEntry.SourceModule,
                   JournalEntry.SourceTable,
                   JournalEntry.SourceId,
                   JournalEntry.DocumentCode,
                   JournalEntry.CancelledDocumentId,
                   JournalEntry.CancellationDocumentId,
                   JournalEntry.CreatedAt,
                   CreatedBy.UserName as CreatedBy,
                   JournalEntry.ModifiedAt,
                   ModifiedBy.UserName as ModifiedBy,
                   JournalEntry.PostedAt,
                   PostedBy.UserName as PostedBy,
                   JournalEntry.CancelledAt,
                   CancelledBy.UserName as CancelledBy,
                   DocumentType.Code as DocumentType__Code,
                   DocumentType.Name as DocumentType__Name,
                   COALESCE(CancelledDocument.Code, '') as CancelledDocument__Code,
                   COALESCE(CancellationDocument.Code, '') as CancellationDocument__Code
                from
                  JournalEntry
                    left join JournalEntry CancelledDocument on CancelledDocument.Id = JournalEntry.CancelledDocumentId
                    left join JournalEntry CancellationDocument on CancellationDocument.Id = JournalEntry.CancellationDocumentId
                    left join DocumentType DocumentType on DocumentType.Id = JournalEntry.DocumentTypeId
                    left join %1$s CreatedBy on CreatedBy.Id = JournalEntry.CreatedBy
                    left join %1$s ModifiedBy on ModifiedBy.Id = JournalEntry.ModifiedBy
                    left join %1$s PostedBy on PostedBy.Id = JournalEntry.PostedBy
                    left join %1$s CancelledBy on CancelledBy.Id = JournalEntry.CancelledBy
                """.formatted(DbConfig.sysAppUserTableName());
        var module = DataRegistry.addModule("JournalEntry", "Journal Entries", JournalEntryDataModule.class.getName(), sql);
        module.setCodeProvider("DRAFT-JournalEntry");
        var tblTop = module.table();
        tblTop.setName("JournalEntry");
        tblTop.setKeyField("Id");
        tblTop.fieldGroups().addAll(List.of("Totals", "Source", "Document", "Relations", "Audit", "Notes"));
        tblTop.addId("Id").setNullable(false);
        tblTop.addString("Code", 40, null, null, EnumSet.of(FieldFlags.Required, FieldFlags.ReadOnlyEdit, FieldFlags.ReadOnlyUI))
                .setNullable(false);
        tblTop.addString("DocumentTypeId", 40, null, null, EnumSet.of(FieldFlags.ReadOnlyUI))
                .setNullable(true).setLookupSource("DocumentType");
        tblTop.addInteger("TradeTypeId", null, null, EnumSet.of(FieldFlags.Required, FieldFlags.ReadOnlyUI))
                .setNullable(false).setDefaultValue("0").setLookupSource(TradeType.class.getSimpleName());
        tblTop.addInteger("StatusId", null, null, EnumSet.of(FieldFlags.Required, FieldFlags.ReadOnlyUI))
                .setNullable(false).setDefaultValue("1").setLookupSource(TradeStatus.class.getSimpleName());
        tblTop.addDate("EntryDate", null, null, EnumSet.of(FieldFlags.Required)).setNullable(false);
        tblTop.addDate("DocumentDate", null, null, EnumSet.of(FieldFlags.ReadOnlyUI)).setNullable(true);
        tblTop.addBoolean("IsLocked", null, null, EnumSet.of(FieldFlags.Required, FieldFlags.ReadOnlyUI))
                .setNullable(false).setDefaultValue("false");
        tblTop.addBoolean("IsCancelled", null, null, EnumSet.of(FieldFlags.Required, FieldFlags.ReadOnlyUI))
                .setNullable(false).setDefaultValue("false");
        tblTop.addDecimal("TotalDebit", null, 4, null, EnumSet.of(FieldFlags.Required, FieldFlags.ReadOnlyUI))
                .setNullable(false).setDefaultValue("0").setGroup("Totals");
        tblTop.addDecimal("TotalCredit", null, 4, null, EnumSet.of(FieldFlags.Required, FieldFlags.ReadOnlyUI))
                .setNullable(false).setDefaultValue("0").setGroup("Totals");
        tblTop.addString("SourceModule", 64, null, null, EnumSet.of(FieldFlags.ReadOnlyUI))
                .setNullable(true).setGroup("Source");
        tblTop.addString("SourceTable", 64, null, null, EnumSet.of(FieldFlags.ReadOnlyUI))
                .setNullable(true).setGroup("Source");
        tblTop.addString("SourceId", 40, null, null, EnumSet.of(FieldFlags.Hidden, FieldFlags.ReadOnlyUI))
                .setNullable(true).setGroup("Source");
        tblTop.addString("DocumentCode", 40, null, null, EnumSet.of(FieldFlags.ReadOnlyUI))
                .setNullable(true).setGroup("Document");
        tblTop.addTextBlob("Remarks").setNullable(true).setLargeMemo().setGroup("Notes");
        tblTop.addString("CancelledDocumentId", 40, null, "Cancels Document", EnumSet.of(FieldFlags.ReadOnlyUI))
                .setNullable(true).setGroup("Relations").setLocator("JournalEntry");
        tblTop.addString("CancellationDocumentId", 40, null, "Cancelled By Document", EnumSet.of(FieldFlags.ReadOnlyUI))
                .setNullable(true).setGroup("Relations").setLocator("JournalEntry");
        tblTop.addDateTime("CreatedAt", null, null, EnumSet.of(FieldFlags.Required, FieldFlags.ReadOnlyUI))
                .setNullable(false).setGroup("Audit");
        tblTop.addString("CreatedBy", 40, null, null, EnumSet.of(FieldFlags.Required, FieldFlags.ReadOnlyUI))
                .setNullable(false).setGroup("Audit").setLookupSource(DbConfig.sysAppUserTableName());
        tblTop.addDateTime("ModifiedAt", null, null, EnumSet.of(FieldFlags.ReadOnlyUI))
                .setNullable(true).setGroup("Audit");
        tblTop.addString("ModifiedBy", 40, null, null, EnumSet.of(FieldFlags.ReadOnlyUI))
                .setNullable(true).setGroup("Audit").setLookupSource(DbConfig.sysAppUserTableName());
        tblTop.addDateTime("PostedAt", null, null, EnumSet.of(FieldFlags.ReadOnlyUI))
                .setNullable(true).setGroup("Audit");
        tblTop.addString("PostedBy", 40, null, null, EnumSet.of(FieldFlags.ReadOnlyUI))
                .setNullable(true).setGroup("Audit").setLookupSource(DbConfig.sysAppUserTableName());
        tblTop.addDateTime("CancelledAt", null, null, EnumSet.of(FieldFlags.ReadOnlyUI))
                .setNullable(true).setGroup("Audit");
        tblTop.addString("CancelledBy", 40, null, null, EnumSet.of(FieldFlags.ReadOnlyUI))
                .setNullable(true).setGroup("Audit").setLookupSource(DbConfig.sysAppUserTableName());
        addRelation(tblTop, "CancelledDocument");
        addRelation(tblTop, "CancellationDocument");
        configureList(module.selectList().getFirst());
        addLines(tblTop);
    }
}
