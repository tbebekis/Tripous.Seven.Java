/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package minierp.lib;

import java.util.EnumSet;

import minierp.common.TaxCalculationType;
import minierp.common.TaxType;
import minierp.common.TradeType;
import tripous.data.*;

/** Defines the version-one tax setup descriptors. */
final class RegistryTaxSetup {
    //  ● Shared definitions
    /** Defines the two tax groups without replacing previously declared fields. */
    private static void registerGroup(String name) {
        String sql = "select Id, Code, Name, IsActive from " + name;
        var module = DataRegistry.addOrUpdateModule(name, null, null, sql);
        if (!module.table().fields().isEmpty()) {
            return;
        }
        var tblTop = module.table();
        tblTop.setName(name);
        tblTop.setKeyField("Id");
        tblTop.addId("Id").setNullable(false);
        tblTop.addString("Code", 40, null, null, EnumSet.of(FieldFlags.Required, FieldFlags.ReadOnlyEdit))
                .setNullable(false);
        tblTop.addString("Name", 96, null, null, EnumSet.of(FieldFlags.Required)).setNullable(false);
        tblTop.addBoolean("IsActive", null, null, EnumSet.of(FieldFlags.Required))
                .setNullable(false).setDefaultValue("true");
        tblTop.addTextBlob("Remarks").setNullable(true).setLargeMemo();
        var select = module.selectList().getFirst();
        select.addFilter("Name", "Name", DataFieldType.String);
        select.addFilter("Code", "Code", DataFieldType.String);
        select.addFilter("IsActive", "IsActive", DataFieldType.Boolean);
        select.columnTypes().put("Id", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("Code", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("Name", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("IsActive", EnumSet.of(DataColumnType.Boolean));
    }

    //  ● Construction
    /** Prevents construction of this utility class. */
    private RegistryTaxSetup() {
    }

    //  ● Registration
    /** Registers tax clauses. */
    static void registerTaxClause() {
        String sql = """
                select
                   TaxClause.Id,
                   TaxClause.Code,
                   TaxClause.Name,
                   TaxClause.ClauseText,
                   TaxClause.IsActive
                from
                  TaxClause
                """;
        var module = DataRegistry.addModule("TaxClause", "Tax Clauses", null, sql);
        var tblTop = module.table();
        tblTop.setName("TaxClause");
        tblTop.setKeyField("Id");
        tblTop.addId("Id").setNullable(false);
        tblTop.addString("Code", 40, null, null, EnumSet.of(FieldFlags.Required, FieldFlags.ReadOnlyEdit))
                .setNullable(false);
        tblTop.addString("Name", 96, null, null, EnumSet.of(FieldFlags.Required)).setNullable(false);
        tblTop.addString("ClauseText", 512, null, null, EnumSet.of(FieldFlags.Required)).setNullable(false);
        tblTop.addBoolean("IsActive", null, null, EnumSet.of(FieldFlags.Required))
                .setNullable(false).setDefaultValue("true");
        tblTop.addTextBlob("Remarks").setNullable(true).setLargeMemo();
        var select = module.selectList().getFirst();
        select.addFilter("Name", "Name", DataFieldType.String);
        select.addFilter("ClauseText", "ClauseText", DataFieldType.String);
        select.addFilter("Code", "Code", DataFieldType.String);
        select.addFilter("IsActive", "IsActive", DataFieldType.Boolean);
        select.columnTypes().put("Id", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("Code", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("Name", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("ClauseText", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("IsActive", EnumSet.of(DataColumnType.Boolean));
    }
    /** Registers tax rates. */
    static void registerTaxRate() {
        String sql = """
                select
                   TaxRate.Id,
                   TaxRate.Code,
                   TaxRate.Name,
                   TaxRate.TaxTypeId,
                   case
                      when TaxRate.TaxTypeId = 0 then 'None'
                      when TaxRate.TaxTypeId = 1 then 'Vat'
                      when TaxRate.TaxTypeId = 2 then 'SalesTax'
                      when TaxRate.TaxTypeId = 3 then 'Gst'
                      when TaxRate.TaxTypeId = 4 then 'Other'
                      else ''
                   end as TaxType,
                   TaxRate.TaxPercent,
                   TaxRate.IsActive
                from
                  TaxRate
                """;
        var module = DataRegistry.addModule("TaxRate", "Tax Rates", null, sql);
        var tblTop = module.table();
        tblTop.setName("TaxRate");
        tblTop.setKeyField("Id");
        tblTop.addId("Id").setNullable(false);
        tblTop.addString("Code", 40, null, null, EnumSet.of(FieldFlags.Required, FieldFlags.ReadOnlyEdit))
                .setNullable(false);
        tblTop.addString("Name", 96, null, null, EnumSet.of(FieldFlags.Required)).setNullable(false);
        tblTop.addInteger("TaxTypeId", null, "TaxType", EnumSet.of(FieldFlags.Required))
                .setNullable(false).setDefaultValue("1").setLookupSource(TaxType.class.getSimpleName());
        tblTop.addDecimal("TaxPercent", null, 4, null, EnumSet.of(FieldFlags.Required)).setNullable(false);
        tblTop.addBoolean("IsActive", null, null, EnumSet.of(FieldFlags.Required))
                .setNullable(false).setDefaultValue("true");
        tblTop.addTextBlob("Remarks").setNullable(true).setLargeMemo();
        var select = module.selectList().getFirst();
        select.addFilter("Name", "Name", DataFieldType.String);
        select.addFilter("Code", "Code", DataFieldType.String);
        select.addFilter("IsActive", "IsActive", DataFieldType.Boolean);
        select.addFilter("TaxPercent", "TaxPercent", DataFieldType.Decimal);
        select.addFilter("TaxType", "TaxType", DataFieldType.String);
        select.columnTypes().put("Id", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("Code", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("Name", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("TaxTypeId", EnumSet.of(DataColumnType.Integer));
        select.columnTypes().put("TaxType", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("TaxPercent", EnumSet.of(DataColumnType.Decimal));
        select.columnTypes().put("IsActive", EnumSet.of(DataColumnType.Boolean));
    }
    /** Registers tax rules and the joined list of applicable rates and clauses. */
    static void registerTaxRule() {
        String sql = """
                select
                   TaxRule.Id,
                   TaxRule.Code,
                   TaxRule.Name,
                   TaxRule.TaxBusinessGroupId,
                   TaxRule.TaxProductGroupId,
                   TaxRule.OriginTaxJurisdictionId,
                   TaxRule.DestinationTaxJurisdictionId,
                   TaxRule.TaxRateId,
                   TaxRule.TaxClauseId,
                   TaxRule.TradeTypeId,
                   case
                      when TaxRule.TradeTypeId = 0 then 'None'
                      when TaxRule.TradeTypeId = 1 then 'Sales'
                      when TaxRule.TradeTypeId = 2 then 'Purchases'
                      when TaxRule.TradeTypeId = 3 then 'Warehouse'
                      when TaxRule.TradeTypeId = 4 then 'Financial'
                      when TaxRule.TradeTypeId = 5 then 'Accounting'
                      else ''
                   end as TradeType,
                   TaxRule.TaxCalculationTypeId,
                   case
                      when TaxRule.TaxCalculationTypeId = 0 then 'None'
                      when TaxRule.TaxCalculationTypeId = 1 then 'Percentage'
                      when TaxRule.TaxCalculationTypeId = 2 then 'TaxOnTax'
                      else ''
                   end as TaxCalculationType,
                   TaxRule.Priority,
                   TaxRule.IsExempt,
                   TaxRule.IsReverseCharge,
                   TaxRule.ValidFrom,
                   TaxRule.ValidTo,
                   TaxRule.IsActive,
                   TaxBusinessGroup.Code as TaxBusinessGroup__Code,
                   TaxBusinessGroup.Name as TaxBusinessGroup__Name,
                   TaxProductGroup.Code as TaxProductGroup__Code,
                   TaxProductGroup.Name as TaxProductGroup__Name,
                   OriginTaxJurisdiction.Code as OriginTaxJurisdiction__Code,
                   OriginTaxJurisdiction.Name as OriginTaxJurisdiction__Name,
                   DestinationTaxJurisdiction.Code as DestinationTaxJurisdiction__Code,
                   DestinationTaxJurisdiction.Name as DestinationTaxJurisdiction__Name,
                   TaxRate.Code as TaxRate__Code,
                   TaxRate.Name as TaxRate__Name,
                   TaxClause.Code as TaxClause__Code,
                   TaxClause.Name as TaxClause__Name
                from
                  TaxRule
                    left join TaxBusinessGroup TaxBusinessGroup on TaxBusinessGroup.Id = TaxRule.TaxBusinessGroupId
                    left join TaxProductGroup TaxProductGroup on TaxProductGroup.Id = TaxRule.TaxProductGroupId
                    left join TaxJurisdiction OriginTaxJurisdiction on OriginTaxJurisdiction.Id = TaxRule.OriginTaxJurisdictionId
                    left join TaxJurisdiction DestinationTaxJurisdiction on DestinationTaxJurisdiction.Id = TaxRule.DestinationTaxJurisdictionId
                    left join TaxRate TaxRate on TaxRate.Id = TaxRule.TaxRateId
                    left join TaxClause TaxClause on TaxClause.Id = TaxRule.TaxClauseId
                """;
        var module = DataRegistry.addModule("TaxRule", "Tax Rules", null, sql);
        var tblTop = module.table();
        tblTop.setName("TaxRule");
        tblTop.setKeyField("Id");
        tblTop.addId("Id").setNullable(false);
        tblTop.addString("Code", 40, null, null, EnumSet.of(FieldFlags.Required, FieldFlags.ReadOnlyEdit))
                .setNullable(false);
        tblTop.addString("Name", 96, null, null, EnumSet.of(FieldFlags.Required)).setNullable(false);
        tblTop.addString("TaxBusinessGroupId", 40, null, null, EnumSet.of(FieldFlags.Required))
                .setNullable(false).setLookupSource("TaxBusinessGroup");
        tblTop.addString("TaxProductGroupId", 40, null, null, EnumSet.of(FieldFlags.Required))
                .setNullable(false).setLookupSource("TaxProductGroup");
        tblTop.addString("OriginTaxJurisdictionId", 40).setNullable(true).setLookupSource("TaxJurisdiction");
        tblTop.addString("DestinationTaxJurisdictionId", 40)
                .setNullable(true).setLookupSource("TaxJurisdiction");
        tblTop.addString("TaxRateId", 40, null, null, EnumSet.of(FieldFlags.Required))
                .setNullable(false).setLookupSource("TaxRate");
        tblTop.addString("TaxClauseId", 40).setNullable(true).setLookupSource("TaxClause");
        tblTop.addInteger("TradeTypeId", null, "TradeType", EnumSet.of(FieldFlags.Required))
                .setNullable(false).setDefaultValue("0").setLookupSource(TradeType.class.getSimpleName());
        tblTop.addInteger("TaxCalculationTypeId", null, "TaxCalculationType", EnumSet.of(FieldFlags.Required))
                .setNullable(false).setDefaultValue("1").setLookupSource(TaxCalculationType.class.getSimpleName());
        tblTop.addInteger("Priority", null, null, EnumSet.of(FieldFlags.Required))
                .setNullable(false).setDefaultValue("0");
        tblTop.addBoolean("IsExempt", null, null, EnumSet.of(FieldFlags.Required))
                .setNullable(false).setDefaultValue("false");
        tblTop.addBoolean("IsReverseCharge", null, null, EnumSet.of(FieldFlags.Required))
                .setNullable(false).setDefaultValue("false");
        tblTop.addDate("ValidFrom").setNullable(true);
        tblTop.addDate("ValidTo").setNullable(true);
        tblTop.addBoolean("IsActive", null, null, EnumSet.of(FieldFlags.Required))
                .setNullable(false).setDefaultValue("true");
        tblTop.addTextBlob("Remarks").setNullable(true).setLargeMemo();
        var select = module.selectList().getFirst();
        select.addFilter("Name", "Name", DataFieldType.String);
        select.addFilter("Code", "Code", DataFieldType.String);
        select.addFilter("DestinationTaxJurisdiction__Code", "DestinationTaxJurisdiction__Code", DataFieldType.String);
        select.addFilter("DestinationTaxJurisdiction__Name", "DestinationTaxJurisdiction__Name", DataFieldType.String);
        select.addFilter("IsActive", "IsActive", DataFieldType.Boolean);
        select.addFilter("IsExempt", "IsExempt", DataFieldType.Boolean);
        select.addFilter("IsReverseCharge", "IsReverseCharge", DataFieldType.Boolean);
        select.addFilter("OriginTaxJurisdiction__Code", "OriginTaxJurisdiction__Code", DataFieldType.String);
        select.addFilter("OriginTaxJurisdiction__Name", "OriginTaxJurisdiction__Name", DataFieldType.String);
        select.addFilter("Priority", "Priority", DataFieldType.Integer);
        select.addFilter("TaxBusinessGroup__Code", "TaxBusinessGroup__Code", DataFieldType.String);
        select.addFilter("TaxBusinessGroup__Name", "TaxBusinessGroup__Name", DataFieldType.String);
        select.addFilter("TaxCalculationType", "TaxCalculationType", DataFieldType.String);
        select.addFilter("TaxClause__Code", "TaxClause__Code", DataFieldType.String);
        select.addFilter("TaxClause__Name", "TaxClause__Name", DataFieldType.String);
        select.addFilter("TaxProductGroup__Code", "TaxProductGroup__Code", DataFieldType.String);
        select.addFilter("TaxProductGroup__Name", "TaxProductGroup__Name", DataFieldType.String);
        select.addFilter("TaxRate__Code", "TaxRate__Code", DataFieldType.String);
        select.addFilter("TaxRate__Name", "TaxRate__Name", DataFieldType.String);
        select.addFilter("TradeType", "TradeType", DataFieldType.String);
        select.addFilter("ValidFrom", "ValidFrom", DataFieldType.Date);
        select.addFilter("ValidTo", "ValidTo", DataFieldType.Date);
        select.columnTypes().put("Id", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("Code", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("Name", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("TaxBusinessGroupId", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("TaxProductGroupId", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("OriginTaxJurisdictionId", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("DestinationTaxJurisdictionId", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("TaxRateId", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("TaxClauseId", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("TradeTypeId", EnumSet.of(DataColumnType.Integer));
        select.columnTypes().put("TradeType", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("TaxCalculationTypeId", EnumSet.of(DataColumnType.Integer));
        select.columnTypes().put("TaxCalculationType", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("Priority", EnumSet.of(DataColumnType.Integer));
        select.columnTypes().put("IsExempt", EnumSet.of(DataColumnType.Boolean));
        select.columnTypes().put("IsReverseCharge", EnumSet.of(DataColumnType.Boolean));
        select.columnTypes().put("ValidFrom", EnumSet.of(DataColumnType.Date));
        select.columnTypes().put("ValidTo", EnumSet.of(DataColumnType.Date));
        select.columnTypes().put("IsActive", EnumSet.of(DataColumnType.Boolean));
        select.columnTypes().put("TaxBusinessGroup__Code", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("TaxBusinessGroup__Name", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("TaxProductGroup__Code", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("TaxProductGroup__Name", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("OriginTaxJurisdiction__Code", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("OriginTaxJurisdiction__Name", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("DestinationTaxJurisdiction__Code", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("DestinationTaxJurisdiction__Name", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("TaxRate__Code", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("TaxRate__Name", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("TaxClause__Code", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("TaxClause__Name", EnumSet.of(DataColumnType.Text));
    }
    /** Registers product tax groups. */
    static void registerTaxProductGroup() {
        registerGroup("TaxProductGroup");
    }
    /** Registers tax offices. */
    static void registerTaxOffice() {
        String sql = """
                select
                   TaxOffice.Id,
                   TaxOffice.Code,
                   TaxOffice.Name
                from
                  TaxOffice
                """;
        var module = DataRegistry.addOrUpdateModule("TaxOffice", null, null, sql);
        if (!module.table().fields().isEmpty()) {
            return;
        }
        var tblTop = module.table();
        tblTop.setName("TaxOffice");
        tblTop.setKeyField("Id");
        tblTop.addId("Id").setNullable(false);
        tblTop.addString("Code", 40, null, null, EnumSet.of(FieldFlags.Required, FieldFlags.ReadOnlyEdit))
                .setNullable(false);
        tblTop.addString("Name", 96, null, null, EnumSet.of(FieldFlags.Required)).setNullable(false);
        var select = module.selectList().getFirst();
        select.addFilter("Name", "Name", DataFieldType.String);
        select.addFilter("Code", "Code", DataFieldType.String);
        select.columnTypes().put("Id", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("Code", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("Name", EnumSet.of(DataColumnType.Text));
    }
    /** Registers business tax groups. */
    static void registerTaxBusinessGroup() {
        registerGroup("TaxBusinessGroup");
    }
    /** Registers tax jurisdictions and their parent and country references. */
    static void registerTaxJurisdiction() {
        String sql = """
                select
                   TaxJurisdiction.Id,
                   TaxJurisdiction.ParentId,
                   TaxJurisdiction.CountryId,
                   TaxJurisdiction.Code,
                   TaxJurisdiction.Name,
                   TaxJurisdiction.JurisdictionTypeId,
                   case
                      when TaxJurisdiction.JurisdictionTypeId = 0 then 'None'
                      when TaxJurisdiction.JurisdictionTypeId = 1 then 'Country'
                      when TaxJurisdiction.JurisdictionTypeId = 2 then 'State'
                      when TaxJurisdiction.JurisdictionTypeId = 3 then 'County'
                      when TaxJurisdiction.JurisdictionTypeId = 4 then 'City'
                      when TaxJurisdiction.JurisdictionTypeId = 5 then 'Special'
                      when TaxJurisdiction.JurisdictionTypeId = 6 then 'TaxZone'
                      else ''
                   end as TaxJurisdictionType,
                   TaxJurisdiction.RegionCode,
                   TaxJurisdiction.PostalCodePattern,
                   TaxJurisdiction.IsActive,
                   COALESCE(Country.Code, '') as Country__Code,
                   COALESCE(Country.Name, '') as Country__Name,
                   COALESCE(ParentTaxJurisdiction.Code, '') as Parent__Code,
                   COALESCE(ParentTaxJurisdiction.Name, '') as Parent__Name
                from
                  TaxJurisdiction
                    left join TaxJurisdiction ParentTaxJurisdiction on ParentTaxJurisdiction.Id = TaxJurisdiction.ParentId
                    left join Country Country on Country.Id = TaxJurisdiction.CountryId
                """;
        var module = DataRegistry.addOrUpdateModule("TaxJurisdiction", null, null, sql);
        if (!module.table().fields().isEmpty()) {
            return;
        }
        var tblTop = module.table();
        tblTop.setName("TaxJurisdiction");
        tblTop.setKeyField("Id");
        tblTop.addId("Id").setNullable(false);
        tblTop.addString("ParentId", 40).setNullable(true).setLookupSource("TaxJurisdiction");
        tblTop.addString("CountryId", 40).setNullable(true).setLookupSource("Country");
        tblTop.addString("Code", 40, null, null, EnumSet.of(FieldFlags.Required, FieldFlags.ReadOnlyEdit))
                .setNullable(false);
        tblTop.addString("Name", 96, null, null, EnumSet.of(FieldFlags.Required)).setNullable(false);
        tblTop.addInteger("JurisdictionTypeId", null, null, EnumSet.of(FieldFlags.Required))
                .setNullable(false).setDefaultValue("1").setLookupSource(TaxJurisdictionType.class.getSimpleName());
        tblTop.addString("RegionCode", 40).setNullable(true);
        tblTop.addString("PostalCodePattern", 40).setNullable(true);
        tblTop.addBoolean("IsActive", null, null, EnumSet.of(FieldFlags.Required))
                .setNullable(false).setDefaultValue("true");
        tblTop.addTextBlob("Remarks").setNullable(true).setLargeMemo();
        var select = module.selectList().getFirst();
        select.addFilter("Name", "Name", DataFieldType.String);
        select.addFilter("Code", "Code", DataFieldType.String);
        select.addFilter("Country__Code", "Country__Code", DataFieldType.String);
        select.addFilter("Country__Name", "Country__Name", DataFieldType.String);
        select.addFilter("IsActive", "IsActive", DataFieldType.Boolean);
        select.addFilter("PostalCodePattern", "PostalCodePattern", DataFieldType.String);
        select.addFilter("RegionCode", "RegionCode", DataFieldType.String);
        select.addFilter("TaxJurisdictionType", "TaxJurisdictionType", DataFieldType.String);
        select.addFilter("Parent__Code", "Parent__Code", DataFieldType.String);
        select.addFilter("Parent__Name", "Parent__Name", DataFieldType.String);
        select.columnTypes().put("Id", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("ParentId", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("Parent__Code", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("Parent__Name", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("CountryId", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("Code", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("Name", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("JurisdictionTypeId", EnumSet.of(DataColumnType.Integer));
        select.columnTypes().put("TaxJurisdictionType", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("RegionCode", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("PostalCodePattern", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("IsActive", EnumSet.of(DataColumnType.Boolean));
        select.columnTypes().put("Country__Code", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("Country__Name", EnumSet.of(DataColumnType.Text));
    }
}
