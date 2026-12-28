/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package minierp.lib;

import minierp.common.*;
import tripous.TypeStore;
import tripous.data.DataRegistry;
import tripous.data.DbConfig;
import tripous.data.LookupDef;

/** Registers table, enum and query lookups for the Mini ERP descriptor versions. */
final class RegistryLookups {
    //  ● Lookup definitions
    /** Uses the matching table and form with the standard Id and Name fields. */
    private static LookupDef registerTableLookup(String name) {
        return DataRegistry.addLookup(name).setTableName(name).setForm(name);
    }
    /** Registers the Java type independently of database schema initialization. */
    private static void registerEnumLookup(Class<? extends Enum<?>> type) {
        TypeStore.register(type);
        DataRegistry.addLookup(type.getSimpleName()).setEnumTypeName(type.getName());
    }

    //  ● Construction
    /** Prevents construction of this utility class. */
    private RegistryLookups() {
    }

    //  ● Registration
    /** Registers master data and business classifications in declaration order. */
    static void registerVersion1() {
        registerTableLookup("Country");
        registerTableLookup("Currency");
        registerTableLookup("ProductDimension");
        registerTableLookup("TaxClause");
        registerTableLookup("TaxRate");
        registerTableLookup("TaxRule");
        registerEnumLookup(TradeType.class);
        registerEnumLookup(TaxType.class);
        registerEnumLookup(TaxCalculationType.class);
        registerTableLookup("Carrier");
        registerTableLookup("DiscountCategory");
        registerTableLookup("ExpenseCategory");
        registerTableLookup("ProductBrand");
        registerTableLookup("SalesPerson");
        registerTableLookup("SupplierCategory");
        registerTableLookup("AssetCategory");
        registerTableLookup("AssetLocation");
        registerTableLookup("AssetDepreciationMethod");
        registerTableLookup("CustomerCategory");
        registerTableLookup("TaxProductGroup");
        registerTableLookup("Category");
        registerTableLookup("UnitOfMeasure");
        registerEnumLookup(ProductType.class);
        registerTableLookup("TaxOffice");
        registerTableLookup("TaxBusinessGroup");
        registerTableLookup("PersonRoleType");
        registerTableLookup("ContactType");
        registerTableLookup("Person");
        registerTableLookup(DbConfig.sysLangTableName()).setForm("SysLang");
        registerEnumLookup(AddressType.class);
        registerTableLookup("Bank");
        registerTableLookup("ProductGroup");
        registerTableLookup("ProductAttributeGroup");
        registerEnumLookup(ProductAttributeType.class);
        registerTableLookup("Company");
        registerTableLookup("CompanyBranch").setForm("");
        registerTableLookup("Warehouse");
        registerTableLookup("PaymentTerm");
        registerTableLookup("PaymentMethod");
        registerTableLookup("CostCenter");
        registerTableLookup("Project");
        registerTableLookup("PriceListType");
        registerTableLookup("TaxJurisdiction");
        registerEnumLookup(ProjectStatus.class);
        registerEnumLookup(TaxJurisdictionType.class);
        registerEnumLookup(WarehouseType.class);
    }
    /** Registers document, inventory and finance choices. */
    static void registerVersion2() {
        registerEnumLookup(TradeStatus.class);
        registerEnumLookup(TradeLineType.class);
        registerTableLookup(DbConfig.sysAppUserTableName()).setDisplayField("UserName");
        registerEnumLookup(StockTradeOperation.class);
        registerEnumLookup(AccountType.class);
        registerEnumLookup(NormalBalance.class);
        registerTableLookup("DocumentType");
        registerTableLookup(DbConfig.sysNumberSeriesTableName()).setForm("SysNumberSeries");
        DataRegistry.addLookup("ModuleName").setClassName(DocumentModuleLookupSource.class.getName());
        registerEnumLookup(AssetStatus.class);
        DataRegistry.addLookup("AssetProductSupplier").setDisplayField("DisplayName").setSqlText("""
                select S.Id, coalesce(S.SupplierCode, Product.Name) as DisplayName
                from ProductSupplier S
                join Person P on P.Id = S.SupplierId
                join Product on Product.Id = S.ProductId
                order by P.Name, Product.Name
                """);
        registerTableLookup("JournalEntry").setDisplayField("Code");
        DataRegistry.addLookup("AccountParent").setForm("Account").setSqlText("select Id, Name from Account order by Code");
        DataRegistry.addLookup("Account").setSqlText("""
                select Id, Code, Name
                from Account
                where IsActive <> 0 and IsPosting <> 0
                order by Code
                """);
        DataRegistry.addLookup("CashAccount").setForm("CashAccount").setSqlText("""
                select Id, Name from CashAccount where IsActive <> 0 order by Name
                """);
        DataRegistry.addLookup("CompanyBankAccount").setSqlText("""
                select Id, Name from CompanyBankAccount where IsActive <> 0 order by Name
                """);
    }
}
