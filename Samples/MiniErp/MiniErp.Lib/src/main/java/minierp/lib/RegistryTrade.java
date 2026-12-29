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

import minierp.common.TaxCalculationType;
import minierp.common.TradeLineType;
import minierp.common.TradeStatus;
import minierp.common.TradeType;
import tripous.TypeStore;
import tripous.data.*;

/** Shared descriptors for sales and purchase documents. */
final class RegistryTrade {
    //  ● List
    /** Defines the shared search criteria and projected column types. */
    private static void configureList(SelectDef select) {
        select.addFilter("Code", "Code", DataFieldType.String);
        select.addFilter("TradeDate", "TradeDate", DataFieldType.Date);
        select.addFilter("Person__Code", "Person__Code", DataFieldType.String);
        select.addFilter("Person__Name", "Person__Name", DataFieldType.String);
        select.addFilter("TradeStatus", "TradeStatus", DataFieldType.String);
        select.addFilter("ExternalRef", "ExternalRef", DataFieldType.String);
        select.addFilter("TotalAmount", "TotalAmount", DataFieldType.Decimal);
        select.addFilter("Source__Code", "Source__Code", DataFieldType.String);
        select.addFilter("CancelsTrade__Code", "CancelsTrade__Code", DataFieldType.String);
        select.addFilter("CancelledByTrade__Code", "CancelledByTrade__Code", DataFieldType.String);
        select.addFilter("CreatedBy", "CreatedBy", DataFieldType.String);
        select.addFilter("ModifiedBy", "ModifiedBy", DataFieldType.String);
        select.addFilter("PostedBy", "PostedBy", DataFieldType.String);
        select.addFilter("CancelledBy", "CancelledBy", DataFieldType.String);
        for (String group : List.of("Billing", "Shipping")) {
            select.displayLabels().put(group + "Name", group + " Name");
            select.displayLabels().put(group + "AddressLine1", group + " Address Line 1");
            select.displayLabels().put(group + "AddressLine2", group + " Address Line 2");
            select.displayLabels().put(group + "City", group + " City");
            select.displayLabels().put(group + "Region", group + " Region");
            select.displayLabels().put(group + "PostalCode", group + " Postal Code");
        }
        select.columnTypes().put("Id", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("DocumentTypeId", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("Code", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("TradeTypeId", EnumSet.of(DataColumnType.Integer));
        select.columnTypes().put("TradeType", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("TradeStatusId", EnumSet.of(DataColumnType.Integer));
        select.columnTypes().put("TradeStatus", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("PersonId", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("WarehouseId", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("PriceListTypeId", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("CurrencyId", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("ExchangeRate", EnumSet.of(DataColumnType.Decimal));
        select.columnTypes().put("TradeDate", EnumSet.of(DataColumnType.Date));
        select.columnTypes().put("PostingDate", EnumSet.of(DataColumnType.Date));
        select.columnTypes().put("DeliveryDate", EnumSet.of(DataColumnType.Date));
        select.columnTypes().put("DueDate", EnumSet.of(DataColumnType.Date));
        select.columnTypes().put("TaxBusinessGroupId", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("OriginTaxJurisdictionId", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("DestinationTaxJurisdictionId", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("ExternalRef", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("SalesPersonId", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("ProjectId", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("CostCenterId", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("BranchId", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("PaymentMethodId", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("PaymentTermId", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("IsLocked", EnumSet.of(DataColumnType.Boolean));
        select.columnTypes().put("IsCancelled", EnumSet.of(DataColumnType.Boolean));
        select.columnTypes().put("BillingName", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("BillingAddressLine1", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("BillingAddressLine2", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("BillingCity", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("BillingRegion", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("BillingPostalCode", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("BillingCountryId", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("ShippingName", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("ShippingAddressLine1", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("ShippingAddressLine2", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("ShippingCity", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("ShippingRegion", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("ShippingPostalCode", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("ShippingCountryId", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("SourceId", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("Source__Code", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("CancelsTradeId", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("CancelsTrade__Code", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("CancelledByTradeId", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("CancelledByTrade__Code", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("LinesAmount", EnumSet.of(DataColumnType.Currency));
        select.columnTypes().put("DiscountPercent", EnumSet.of(DataColumnType.Decimal));
        select.columnTypes().put("DiscountAmount", EnumSet.of(DataColumnType.Currency));
        select.columnTypes().put("DiscountReason", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("ChargesAmount", EnumSet.of(DataColumnType.Currency));
        select.columnTypes().put("NetAmount", EnumSet.of(DataColumnType.Currency));
        select.columnTypes().put("TaxAmount", EnumSet.of(DataColumnType.Currency));
        select.columnTypes().put("TotalAmount", EnumSet.of(DataColumnType.Currency));
        select.columnTypes().put("CreatedAt", EnumSet.of(DataColumnType.DateTime));
        select.columnTypes().put("CreatedBy", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("ModifiedAt", EnumSet.of(DataColumnType.DateTime));
        select.columnTypes().put("ModifiedBy", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("PostedAt", EnumSet.of(DataColumnType.DateTime));
        select.columnTypes().put("PostedBy", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("CancelledAt", EnumSet.of(DataColumnType.DateTime));
        select.columnTypes().put("CancelledBy", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("Remarks", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("Comments", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("DocumentType__Code", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("DocumentType__Name", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("Person__Code", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("Person__Name", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("Person__Title", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("TaxBusinessGroup__Code", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("TaxBusinessGroup__Name", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("OriginTaxJurisdiction__Code", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("OriginTaxJurisdiction__Name", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("DestinationTaxJurisdiction__Code", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("DestinationTaxJurisdiction__Name", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("Warehouse__Code", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("Warehouse__Name", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("SalesPerson__Code", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("SalesPerson__Name", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("SalesPerson__Title", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("Project__Code", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("Project__Name", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("CostCenter__Code", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("CostCenter__Name", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("Branch__Code", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("Branch__Name", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("PriceListType__Code", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("PriceListType__Name", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("Currency__Code", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("Currency__Name", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("PaymentMethod__Code", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("PaymentMethod__Name", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("PaymentTerm__Code", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("PaymentTerm__Name", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("BillingCountry__Code", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("BillingCountry__Name", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("ShippingCountry__Code", EnumSet.of(DataColumnType.Text));
        select.columnTypes().put("ShippingCountry__Name", EnumSet.of(DataColumnType.Text));
    }
    /** Limits the list to a single installed document type. */
    private static String listSql(String documentCode) {
        return """
                select
                   Trade.Id,
                   Trade.DocumentTypeId,
                   Trade.Code,
                   Trade.TradeTypeId,
                   case
                      when Trade.TradeTypeId = 0 then 'None'
                      when Trade.TradeTypeId = 1 then 'Sales'
                      when Trade.TradeTypeId = 2 then 'Purchases'
                      when Trade.TradeTypeId = 3 then 'Warehouse'
                      when Trade.TradeTypeId = 4 then 'Financial'
                      when Trade.TradeTypeId = 5 then 'Accounting'
                      else ''
                   end as TradeType,
                   Trade.TradeStatusId,
                   case
                      when Trade.TradeStatusId = 0 then 'None'
                      when Trade.TradeStatusId = 1 then 'Draft'
                      when Trade.TradeStatusId = 2 then 'Posted'
                      when Trade.TradeStatusId = 3 then 'Cancelled'
                      when Trade.TradeStatusId = 4 then 'Completed'
                      else ''
                   end as TradeStatus,
                   Trade.PersonId,
                   Trade.WarehouseId,
                   Trade.PriceListTypeId,
                   Trade.CurrencyId,
                   Trade.ExchangeRate,
                   Trade.TradeDate,
                   Trade.PostingDate,
                   Trade.DeliveryDate,
                   Trade.DueDate,
                   Trade.TaxBusinessGroupId,
                   Trade.OriginTaxJurisdictionId,
                   Trade.DestinationTaxJurisdictionId,
                   Trade.ExternalRef,
                   Trade.SalesPersonId,
                   Trade.ProjectId,
                   Trade.CostCenterId,
                   Trade.BranchId,
                   Trade.PaymentMethodId,
                   Trade.PaymentTermId,
                   Trade.IsLocked,
                   Trade.IsCancelled,
                   Trade.BillingName,
                   Trade.BillingAddressLine1,
                   Trade.BillingAddressLine2,
                   Trade.BillingCity,
                   Trade.BillingRegion,
                   Trade.BillingPostalCode,
                   Trade.BillingCountryId,
                   Trade.ShippingName,
                   Trade.ShippingAddressLine1,
                   Trade.ShippingAddressLine2,
                   Trade.ShippingCity,
                   Trade.ShippingRegion,
                   Trade.ShippingPostalCode,
                   Trade.ShippingCountryId,
                   Trade.SourceId,
                   Trade.CancelsTradeId,
                   Trade.CancelledByTradeId,
                   Trade.LinesAmount,
                   Trade.DiscountPercent,
                   Trade.DiscountAmount,
                   Trade.DiscountReason,
                   Trade.ChargesAmount,
                   Trade.NetAmount,
                   Trade.TaxAmount,
                   Trade.TotalAmount,
                   Trade.CreatedAt,
                   CreatedBy.UserName as CreatedBy,
                   Trade.ModifiedAt,
                   ModifiedBy.UserName as ModifiedBy,
                   Trade.PostedAt,
                   PostedBy.UserName as PostedBy,
                   Trade.CancelledAt,
                   CancelledBy.UserName as CancelledBy,
                   Trade.Remarks,
                   Trade.Comments,
                   COALESCE(DocumentType.Code, '') as DocumentType__Code,
                   COALESCE(DocumentType.Name, '') as DocumentType__Name,
                   COALESCE(Person.Code, '') as Person__Code,
                   COALESCE(Person.Name, '') as Person__Name,
                   COALESCE(Person.Title, '') as Person__Title,
                   COALESCE(TaxBusinessGroup.Code, '') as TaxBusinessGroup__Code,
                   COALESCE(TaxBusinessGroup.Name, '') as TaxBusinessGroup__Name,
                   COALESCE(OriginTaxJurisdiction.Code, '') as OriginTaxJurisdiction__Code,
                   COALESCE(OriginTaxJurisdiction.Name, '') as OriginTaxJurisdiction__Name,
                   COALESCE(DestinationTaxJurisdiction.Code, '') as DestinationTaxJurisdiction__Code,
                   COALESCE(DestinationTaxJurisdiction.Name, '') as DestinationTaxJurisdiction__Name,
                   COALESCE(Warehouse.Code, '') as Warehouse__Code,
                   COALESCE(Warehouse.Name, '') as Warehouse__Name,
                   COALESCE(SalesPerson.Code, '') as SalesPerson__Code,
                   COALESCE(SalesPerson.Name, '') as SalesPerson__Name,
                   COALESCE(SalesPerson.Title, '') as SalesPerson__Title,
                   COALESCE(Project.Code, '') as Project__Code,
                   COALESCE(Project.Name, '') as Project__Name,
                   COALESCE(CostCenter.Code, '') as CostCenter__Code,
                   COALESCE(CostCenter.Name, '') as CostCenter__Name,
                   COALESCE(Branch.Code, '') as Branch__Code,
                   COALESCE(Branch.Name, '') as Branch__Name,
                   COALESCE(PriceListType.Code, '') as PriceListType__Code,
                   COALESCE(PriceListType.Name, '') as PriceListType__Name,
                   COALESCE(Currency.Code, '') as Currency__Code,
                   COALESCE(Currency.Name, '') as Currency__Name,
                   COALESCE(PaymentMethod.Code, '') as PaymentMethod__Code,
                   COALESCE(PaymentMethod.Name, '') as PaymentMethod__Name,
                   COALESCE(PaymentTerm.Code, '') as PaymentTerm__Code,
                   COALESCE(PaymentTerm.Name, '') as PaymentTerm__Name,
                   COALESCE(BillingCountry.Code, '') as BillingCountry__Code,
                   COALESCE(BillingCountry.Name, '') as BillingCountry__Name,
                   COALESCE(ShippingCountry.Code, '') as ShippingCountry__Code,
                   COALESCE(ShippingCountry.Name, '') as ShippingCountry__Name,
                   COALESCE(SourceTrade.Code, '') as Source__Code,
                   COALESCE(CancelsTrade.Code, '') as CancelsTrade__Code,
                   COALESCE(CancelledByTrade.Code, '') as CancelledByTrade__Code
                from
                  Trade
                    left join Trade SourceTrade on SourceTrade.Id = Trade.SourceId
                    left join Trade CancelsTrade on CancelsTrade.Id = Trade.CancelsTradeId
                    left join Trade CancelledByTrade on CancelledByTrade.Id = Trade.CancelledByTradeId
                    left join DocumentType DocumentType on DocumentType.Id = Trade.DocumentTypeId
                    left join Person Person on Person.Id = Trade.PersonId
                    left join TaxBusinessGroup TaxBusinessGroup on TaxBusinessGroup.Id = Trade.TaxBusinessGroupId
                    left join TaxJurisdiction OriginTaxJurisdiction on OriginTaxJurisdiction.Id = Trade.OriginTaxJurisdictionId
                    left join TaxJurisdiction DestinationTaxJurisdiction on DestinationTaxJurisdiction.Id = Trade.DestinationTaxJurisdictionId
                    left join Warehouse Warehouse on Warehouse.Id = Trade.WarehouseId
                    left join Person SalesPerson on SalesPerson.Id = Trade.SalesPersonId
                    left join Project Project on Project.Id = Trade.ProjectId
                    left join CostCenter CostCenter on CostCenter.Id = Trade.CostCenterId
                    left join CompanyBranch Branch on Branch.Id = Trade.BranchId
                    left join PriceListType PriceListType on PriceListType.Id = Trade.PriceListTypeId
                    left join Currency Currency on Currency.Id = Trade.CurrencyId
                    left join PaymentMethod PaymentMethod on PaymentMethod.Id = Trade.PaymentMethodId
                    left join PaymentTerm PaymentTerm on PaymentTerm.Id = Trade.PaymentTermId
                    left join Country BillingCountry on BillingCountry.Id = Trade.BillingCountryId
                    left join Country ShippingCountry on ShippingCountry.Id = Trade.ShippingCountryId
                    left join %1$s CreatedBy on CreatedBy.Id = Trade.CreatedBy
                    left join %1$s ModifiedBy on ModifiedBy.Id = Trade.ModifiedBy
                    left join %1$s PostedBy on PostedBy.Id = Trade.PostedBy
                    left join %1$s CancelledBy on CancelledBy.Id = Trade.CancelledBy
                where DocumentType.Code = '%2$s'
                """.formatted(DbConfig.sysAppUserTableName(), documentCode.replace("'", "''"));
    }

    //  ● Item tree
    /** Adds the document summary and the tax components of individual lines. */
    private static void registerTaxDetails(TableDef tbl, TableDef tblLines) {
        var required = EnumSet.of(FieldFlags.Required);
        var tblSummary = tbl.addDetail("TradeTax", "Id", "TradeId");
        tblSummary.setTitleKey("Tax Summary");
        tblSummary.setUiVisible(false);
        tblSummary.addId();
        tblSummary.addString("TradeId", 40, null, null, required);
        tblSummary.addString("TaxRuleId", 40, null, null, required).setLookupSource("TaxRule");
        tblSummary.addString("TaxRateId", 40, null, null, required).setLookupSource("TaxRate");
        tblSummary.addDecimal("TaxRatePercent", null, 4).setSnapshotOf("TaxRate.TaxPercent");
        tblSummary.addDecimal("TaxableAmount", null, 4);
        tblSummary.addDecimal("TaxAmount", null, 4);
        tblSummary.addDecimal("TotalAmount", null, 4);

        var tblComponents = tblLines.addDetail("TradeLineTax", "Id", "TradeLineId");
        tblComponents.setUiVisible(false);
        tblComponents.addId();
        tblComponents.addString("TradeLineId", 40, null, null, required);
        tblComponents.addString("TaxRuleId", 40, null, null, required).setLookupSource("TaxRule");
        tblComponents.addString("TaxRateId", 40, null, null, required).setLookupSource("TaxRate");
        tblComponents.addString("TaxJurisdictionId", 40, null, null, required).setLookupSource("TaxJurisdiction");
        tblComponents.addString("TaxClauseId", 40).setLookupSource("TaxClause");
        tblComponents.addInteger("SequenceNo");
        tblComponents.addInteger("TaxCalculationTypeId").setLookupSource(TaxCalculationType.class.getSimpleName());
        tblComponents.addDecimal("TaxRatePercent", null, 4).setSnapshotOf("TaxRate.TaxPercent");
        tblComponents.addDecimal("TaxableAmount", null, 4);
        tblComponents.addDecimal("TaxAmount", null, 4);
        tblComponents.addBoolean("IsExempt");
        tblComponents.addBoolean("IsReverseCharge");
        tblComponents.addString("TaxClauseText", 512);
    }
    /** Exposes executed quantity on orders and keeps transformation quantities on every line. */
    private static void addLines(TableDef tbl, boolean order) {
        var required = EnumSet.of(FieldFlags.Required);
        var readOnly = EnumSet.of(FieldFlags.ReadOnlyUI);
        var requiredReadOnly = EnumSet.of(FieldFlags.Required, FieldFlags.ReadOnlyUI);
        var hidden = EnumSet.of(FieldFlags.Hidden);
        var tblLines = tbl.addDetail("TradeLine", "Id", "TradeId");
        tblLines.addId();
        tblLines.addString("TradeId", 40, null, null, required);
        tblLines.addInteger("DisplayOrder", null, null, requiredReadOnly).setDefaultValue("0");
        tblLines.addInteger("LineTypeId", null, "Line Type", required).setDefaultValue("1").setLookupSource(TradeLineType.class.getSimpleName());
        tblLines.addString("ProductId", 40, null, "Product", required).setLocator("Product");
        var tblProduct = tblLines.addJoin("ProductId", "Product", "Product", "Id");
        tblProduct.addString("Code", 40);
        tblProduct.addString("Name", 96);
        tblLines.addString("ProductCode", 40).setSnapshotOf("Product.Code");
        tblLines.addString("ProductName", 128).setSnapshotOf("Product.Name");
        tblLines.addString("UnitOfMeasureId", 40, null, "Unit of Measure").setLookupSource("UnitOfMeasure");
        tblLines.addString("UnitOfMeasureName", 40, null, null, hidden).setSnapshotOf("UnitOfMeasure.Name");
        tblLines.addDecimal("Quantity", null, 4, null, required).setDefaultValue("1");
        tblLines.addDecimal("UnitPrice", null, 4, null, required).setDefaultValue("0");
        tblLines.addDecimal("GrossAmount", null, 4, null, readOnly);
        tblLines.addDecimal("DiscountPercent", null, 4).setDefaultValue("0");
        tblLines.addDecimal("DiscountAmount", null, 4).setDefaultValue("0");
        tblLines.addDecimal("DocumentDiscountAmount", null, 4, null, readOnly).setDefaultValue("0");
        tblLines.addDecimal("NetAmount", null, 4, null, readOnly);
        tblLines.addDecimal("TaxPercent", null, 4, null, readOnly);
        tblLines.addDecimal("TaxAmount", null, 4, null, readOnly);
        tblLines.addDecimal("TotalAmount", null, 4, null, readOnly);
        tblLines.addString("TaxProductGroupId", 40).setLookupSource("TaxProductGroup");
        tblLines.addString("WarehouseId", 40).setLookupSource("Warehouse");
        tblLines.addString("Description", 256);
        tblLines.addDecimal("ExecutedQuantity", null, 4, null, order ? readOnly : hidden).setDefaultValue("0");
        tblLines.addDecimal("ReservedQuantity", null, 4, null, hidden).setDefaultValue("0");
        tblLines.addDecimal("UnitRatio", null, -1, null, hidden).setDefaultValue("1");
        tblLines.addDecimal("PrimaryUnitQuantity", null, -1, null, hidden).setDefaultValue("0");
        tblLines.addDecimal("CreditedQuantity", null, 4, null, hidden).setDefaultValue("0");
        tblLines.addDecimal("ReturnedQuantity", null, 4, null, hidden).setDefaultValue("0");
        tblLines.addDecimal("InvoicedQuantity", null, 4, null, hidden).setDefaultValue("0");
        tblLines.addDecimal("NetUnitPrice", null, -1, null, hidden);
        tblLines.addBoolean("IsTaxExempt", null, null, hidden);
        tblLines.addBoolean("IsReverseCharge", null, null, hidden);
        tblLines.addString("SourceTradeLineId", 40, null, null, readOnly).setLocator("TradeLine");
        var tblSource = tblLines.addJoin("SourceTradeLineId", "TradeLine", "SourceTradeLine", "Id");
        tblSource.addString("ProductCode", 40);
        tblSource.addString("ProductName", 128);
        tblSource.addString("UnitOfMeasureName", 40);
        registerTaxDetails(tbl, tblLines);
    }
    /** Displays a related trade document by code under its role in the current document. */
    private static void addRelation(TableDef tbl, String alias, String title) {
        tbl.addString(alias + "Id", 40, "Relations", title, EnumSet.of(FieldFlags.ReadOnlyUI)).setLocator("Trade");
        tbl.addJoin(alias + "Id", "Trade", alias, "Id").addString("Code", 40);
    }
    /** Defines the shared header and the customer or supplier reference. */
    private static void addHeader(TableDef tbl, String partner) {
        tbl.setName("Trade");
        tbl.fieldGroups().addAll(List.of("Totals", "Billing", "Shipping", "Organization", "Relations", "Audit", "Notes"));
        var required = EnumSet.of(FieldFlags.Required);
        var readOnly = EnumSet.of(FieldFlags.ReadOnlyUI);
        var requiredReadOnly = EnumSet.of(FieldFlags.Required, FieldFlags.ReadOnlyUI);
        var memo = EnumSet.of(FieldFlags.Memo);
        tbl.addId();
        tbl.addString("DocumentTypeId", 40, null, "Document Type", requiredReadOnly).setLookupSource("DocumentType");
        tbl.addString("Code", 40, null, null, requiredReadOnly);
        tbl.addInteger("TradeTypeId", null, "Trade Type", requiredReadOnly).setLookupSource(TradeType.class.getSimpleName());
        tbl.addInteger("TradeStatusId", null, "Trade Status", requiredReadOnly).setLookupSource(TradeStatus.class.getSimpleName());
        tbl.addString("PersonId", 40, null, partner, required).setLocator(partner);
        var tblPartner = tbl.addJoin("PersonId", "Person", partner, "Id");
        tblPartner.addString("Code", 40);
        tblPartner.addString("Name", 96);
        tbl.addString("WarehouseId", 40).setLookupSource("Warehouse");
        tbl.addString("PriceListTypeId", 40).setLookupSource("PriceListType");
        tbl.addString("CurrencyId", 40, null, null, required).setLookupSource("Currency");
        tbl.addDecimal("ExchangeRate", null, 4, null, required).setDefaultValue("1");
        tbl.addDate("TradeDate", null, null, required);
        tbl.addDate("PostingDate", null, null, readOnly);
        tbl.addDate("DeliveryDate");
        tbl.addDate("DueDate");
        tbl.addString("TaxBusinessGroupId", 40).setLookupSource("TaxBusinessGroup");
        tbl.addString("OriginTaxJurisdictionId", 40).setLookupSource("TaxJurisdiction");
        tbl.addString("DestinationTaxJurisdictionId", 40).setLookupSource("TaxJurisdiction");
        tbl.addString("ExternalRef", 96);
        tbl.addString("SalesPersonId", 40, "Organization", "Sales Person").setLookupSource("Person");
        tbl.addString("ProjectId", 40, "Organization").setLookupSource("Project");
        tbl.addString("CostCenterId", 40, "Organization").setLookupSource("CostCenter");
        tbl.addString("BranchId", 40, "Organization").setLookupSource("CompanyBranch");
        tbl.addString("PaymentMethodId", 40).setLookupSource("PaymentMethod");
        tbl.addString("PaymentTermId", 40).setLookupSource("PaymentTerm");
        tbl.addBoolean("IsLocked", null, null, readOnly).setDefaultValue("false");
        tbl.addBoolean("IsCancelled", null, null, readOnly).setDefaultValue("false");
        for (String group : List.of("Billing", "Shipping")) {
            tbl.addString(group + "Name", 96, group, "Name");
            tbl.addString(group + "AddressLine1", 128, group, "Address Line 1");
            tbl.addString(group + "AddressLine2", 128, group, "Address Line 2");
            tbl.addString(group + "City", 64, group, "City");
            tbl.addString(group + "Region", 64, group, "Region");
            tbl.addString(group + "PostalCode", 20, group, "Postal Code");
            tbl.addString(group + "CountryId", 40, group, "Country").setLookupSource("Country");
        }
        addRelation(tbl, "Source", "Source Document");
        addRelation(tbl, "CancelsTrade", "Cancels Document");
        addRelation(tbl, "CancelledByTrade", "Cancelled By Document");
        tbl.addDecimal("LinesAmount", "Totals", 4, null, readOnly).setDefaultValue("0");
        tbl.addDecimal("DiscountPercent", "Totals", 4).setDefaultValue("0");
        tbl.addDecimal("DiscountAmount", "Totals", 4).setDefaultValue("0");
        tbl.addString("DiscountReason", 256, "Totals");
        tbl.addDecimal("ChargesAmount", "Totals", 4, null, required).setDefaultValue("0");
        tbl.addDecimal("NetAmount", "Totals", 4, null, readOnly).setDefaultValue("0");
        tbl.addDecimal("TaxAmount", "Totals", 4, null, readOnly).setDefaultValue("0");
        tbl.addDecimal("TotalAmount", "Totals", 4, null, readOnly).setDefaultValue("0");
        tbl.addDateTime("CreatedAt", "Audit", null, requiredReadOnly);
        tbl.addString("CreatedBy", 40, "Audit", null, requiredReadOnly).setLookupSource(DbConfig.sysAppUserTableName());
        tbl.addDateTime("ModifiedAt", "Audit", null, readOnly);
        tbl.addString("ModifiedBy", 40, "Audit", null, readOnly).setLookupSource(DbConfig.sysAppUserTableName());
        tbl.addDateTime("PostedAt", "Audit", null, readOnly);
        tbl.addString("PostedBy", 40, "Audit", null, readOnly).setLookupSource(DbConfig.sysAppUserTableName());
        tbl.addDateTime("CancelledAt", "Audit", null, readOnly);
        tbl.addString("CancelledBy", 40, "Audit", null, readOnly).setLookupSource(DbConfig.sysAppUserTableName());
        tbl.addString("Remarks", 512, "Notes", null, memo);
        tbl.addString("Comments", 512, "Notes", null, memo);
    }

    //  ● Construction
    /** Prevents construction of this utility class. */
    private RegistryTrade() {
    }

    //  ● Registration
    /** Registers sales documents in descriptor order. */
    static void registerSales() {
        registerTradeDocument("SalesOrder", "Sales Orders", SalesOrderDataModule.class, "SAL-ORD", false);
        registerTradeDocument("SalesDeliveryNote", "Sales Delivery Notes", SalesDeliveryNoteDataModule.class, "SAL-DN", false);
        registerTradeDocument("SalesInvoice", "Sales Invoices", SalesInvoiceDataModule.class, "SAL-INV", false);
        registerTradeDocument("SalesCreditNote", "Sales Credit Notes", SalesCreditNoteDataModule.class, "SAL-CN", false);
        registerTradeDocument("SalesCancellation", "Sales Cancellations", SalesCancellationDataModule.class, "SAL-CANCEL", false);
        registerTradeDocument("SalesReturn", "Sales Returns", SalesReturnDataModule.class, "SAL-RET", false);
    }
    /** Registers purchase documents in descriptor order. */
    static void registerPurchases() {
        registerTradeDocument("PurchaseOrder", "Purchase Orders", PurchaseOrderDataModule.class, "PUR-ORD", true);
        registerTradeDocument("PurchaseDeliveryNote", "Purchase Delivery Notes", PurchaseDeliveryNoteDataModule.class, "PUR-DN", true);
        registerTradeDocument("PurchaseInvoice", "Purchase Invoices", PurchaseInvoiceDataModule.class, "PUR-INV", true);
        registerTradeDocument("PurchaseReturn", "Purchase Returns", PurchaseReturnDataModule.class, "PUR-RET", true);
        registerTradeDocument("PurchaseCreditNote", "Purchase Credit Notes", PurchaseCreditNoteDataModule.class, "PUR-CN", true);
        registerTradeDocument("PurchaseCancellation", "Purchase Cancellations", PurchaseCancellationDataModule.class, "PUR-CANCEL", true);
    }
    /** Registers a commercial document with its own draft number series and list. */
    static void registerTradeDocument(String name, String title, Class<? extends TradeDataModule> moduleClass,
                                      String documentCode, boolean purchase) {
        TypeStore.register(moduleClass);
        var module = DataRegistry.addModule(name, title, moduleClass.getName(), listSql(documentCode));
        module.setCodeProvider("DRAFT-" + name);
        addHeader(module.table(), purchase ? "Supplier" : "Customer");
        addLines(module.table(), name.endsWith("Order"));
        configureList(module.selectList().getFirst());
    }
}
