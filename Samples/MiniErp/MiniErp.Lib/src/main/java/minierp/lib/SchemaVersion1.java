/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package minierp.lib;

import java.util.UUID;

import tripous.data.*;

/** Creates the original master tables and reference data. */
public class SchemaVersion1 extends SchemaVersionDef {
    private final SqlProvider provider;

    //  ● Tables
    /** Adds a table in dependency order. */
    private static void addTable(SchemaVersion version, String name, String sql) {
        var tbl = new SchemaItem();
        tbl.setName(name);
        tbl.setSqlText(sql);
        version.tables().add(tbl);
    }
    /** Registers the tables before their seed rows. */
    private void registerTables(SchemaVersion version) {
        addTable(version, "CustomerCategory", """
                CREATE TABLE CustomerCategory (
                    Id  @NVARCHAR(40)  @NOT_NULL primary key,
                    Name @NVARCHAR(96) @NOT_NULL,
                    CONSTRAINT UQ_CustomerCategory_Name UNIQUE (Name)
                    )
                """);
        addTable(version, "SupplierCategory", """
                CREATE TABLE SupplierCategory (
                    Id  @NVARCHAR(40)  @NOT_NULL primary key,
                    Name @NVARCHAR(96) @NOT_NULL,
                    CONSTRAINT UQ_SupplierCategory_Name UNIQUE (Name)
                    )
                """);
        addTable(version, "ProductBrand", """
                CREATE TABLE ProductBrand (
                    Id  @NVARCHAR(40)  @NOT_NULL primary key,
                    Name @NVARCHAR(96) @NOT_NULL,
                    CONSTRAINT UQ_ProductBrand_Name UNIQUE (Name)
                    )
                """);
        addTable(version, "DiscountCategory", """
                CREATE TABLE DiscountCategory (
                    Id  @NVARCHAR(40)  @NOT_NULL primary key,
                    Name @NVARCHAR(96) @NOT_NULL,
                    CONSTRAINT UQ_DiscountCategory_Name UNIQUE (Name)
                    )
                """);
        addTable(version, "UnitOfMeasure", """
                CREATE TABLE UnitOfMeasure (
                    Id  @NVARCHAR(40)  @NOT_NULL primary key,
                    Code @NVARCHAR(40) @NOT_NULL,
                    Name @NVARCHAR(96) @NOT_NULL,
                    CONSTRAINT UQ_UnitOfMeasure_Name UNIQUE (Name),
                    CONSTRAINT UQ_UnitOfMeasure_Code UNIQUE (Code)
                    )
                """);
        addTable(version, "TaxOffice", """
                CREATE TABLE TaxOffice (
                    Id  @NVARCHAR(40)  @NOT_NULL primary key,
                    Code @NVARCHAR(40) @NOT_NULL,
                    Name @NVARCHAR(96) @NOT_NULL,
                    CONSTRAINT UQ_TaxOffice_Name UNIQUE (Name),
                    CONSTRAINT UQ_TaxOffice_Code UNIQUE (Code)
                    )
                """);
        addTable(version, "Bank", """
                CREATE TABLE Bank (
                    Id  @NVARCHAR(40)  @NOT_NULL primary key,
                    Code @NVARCHAR(40) @NOT_NULL,
                    Name @NVARCHAR(96) @NOT_NULL,
                    CONSTRAINT UQ_Bank_Name UNIQUE (Name),
                    CONSTRAINT UQ_Bank_Code UNIQUE (Code)
                    )
                """);
        addTable(version, "ExpenseCategory", """
                CREATE TABLE ExpenseCategory (
                    Id  @NVARCHAR(40)  @NOT_NULL primary key,
                    Code @NVARCHAR(40) @NOT_NULL,
                    Name @NVARCHAR(96) @NOT_NULL,
                    CONSTRAINT UQ_ExpenseCategory_Name UNIQUE (Name),
                    CONSTRAINT UQ_ExpenseCategory_Code UNIQUE (Code)
                    )
                """);
        addTable(version, "PaymentMethod", """
                CREATE TABLE PaymentMethod (
                    Id  @NVARCHAR(40)  @NOT_NULL primary key,
                    Code @NVARCHAR(40) @NOT_NULL,
                    Name @NVARCHAR(96) @NOT_NULL,
                    IsActive @BOOL default 1 @NOT_NULL,
                    CONSTRAINT UQ_PaymentMethod_Name UNIQUE (Name),
                    CONSTRAINT UQ_PaymentMethod_Code UNIQUE (Code)
                    )
                """);
        addTable(version, "SalesPerson", """
                CREATE TABLE SalesPerson (
                    Id  @NVARCHAR(40)  @NOT_NULL primary key,
                    Code @NVARCHAR(40) @NOT_NULL,
                    Name @NVARCHAR(96) @NOT_NULL,
                    IsActive @BOOL default 1 @NOT_NULL,
                    CONSTRAINT UQ_SalesPerson_Name UNIQUE (Name),
                    CONSTRAINT UQ_SalesPerson_Code UNIQUE (Code)
                    )
                """);
        addTable(version, "Carrier", """
                CREATE TABLE Carrier (
                    Id  @NVARCHAR(40)  @NOT_NULL primary key,
                    Code @NVARCHAR(40) @NOT_NULL,
                    Name @NVARCHAR(96) @NOT_NULL,
                    IsActive @BOOL default 1 @NOT_NULL,
                    CONSTRAINT UQ_Carrier_Name UNIQUE (Name),
                    CONSTRAINT UQ_Carrier_Code UNIQUE (Code)
                    )
                """);
        addTable(version, "Country", """
                CREATE TABLE Country (
                    Id  @NVARCHAR(40)  @NOT_NULL primary key,
                    Code @NVARCHAR(40) @NOT_NULL,
                    Iso2 @NVARCHAR(2) @NOT_NULL,
                    Iso3 @NVARCHAR(3) @NULL,
                    Name @NVARCHAR(96) @NOT_NULL,
                    CONSTRAINT UQ_Country_Name UNIQUE (Name),
                    CONSTRAINT UQ_Country_Code UNIQUE (Code)
                    )
                """);
        addTable(version, "Currency", """
                CREATE TABLE Currency (
                    Id  @NVARCHAR(40)  @NOT_NULL primary key,
                    Code @NVARCHAR(40) @NOT_NULL,
                    Name @NVARCHAR(96) @NOT_NULL,
                    Symbol @NVARCHAR(8) @NOT_NULL,
                    Decimals int default 2 @NOT_NULL,
                    CONSTRAINT UQ_Currency_Name UNIQUE (Name),
                    CONSTRAINT UQ_Currency_Code UNIQUE (Code)
                    )
                """);
        addTable(version, "TaxRate", """
                CREATE TABLE TaxRate (
                    Id @NVARCHAR(40) @NOT_NULL primary key,
                    Code @NVARCHAR(40) @NOT_NULL,
                    Name @NVARCHAR(96) @NOT_NULL,
                    TaxTypeId int default 1 @NOT_NULL,
                    %s @DECIMAL_(9,4) @NOT_NULL,
                    IsActive @BOOL default 1 @NOT_NULL,
                    Remarks @NBLOB_TEXT @NULL,
                    CONSTRAINT UQ_TaxRate_Name UNIQUE (Name),
                    CONSTRAINT UQ_TaxRate_Code UNIQUE (Code)
                    )
                """.formatted(provider instanceof SqlProviderMsSql ? provider.quoteName("Percent") : "Percent"));
        addTable(version, "PaymentTerm", """
                CREATE TABLE PaymentTerm (
                    Id @NVARCHAR(40) @NOT_NULL primary key,
                    Code @NVARCHAR(40) @NOT_NULL,
                    Name @NVARCHAR(96) @NOT_NULL,
                    Days integer @NOT_NULL,
                    IsActive @BOOL default 1 @NOT_NULL,
                    Remarks @NBLOB_TEXT @NULL,
                    CONSTRAINT UQ_PaymentTerm_Name UNIQUE (Name),
                    CONSTRAINT UQ_PaymentTerm_Code UNIQUE (Code)
                    )
                """);
        addTable(version, "ProductGroup", """
                CREATE TABLE ProductGroup (
                    Id @NVARCHAR(40) @NOT_NULL primary key,
                    Code @NVARCHAR(40) @NOT_NULL,
                    Name @NVARCHAR(96) @NOT_NULL,
                    IsSystem @BOOL default 0 @NOT_NULL,
                    IsActive @BOOL default 1 @NOT_NULL,
                    Remarks @NBLOB_TEXT @NULL,
                    CONSTRAINT UQ_ProductGroup_Code UNIQUE (Code),
                    CONSTRAINT UQ_ProductGroup_Name UNIQUE (Name)
                    )
                """);
        addTable(version, "TaxBusinessGroup", """
                CREATE TABLE TaxBusinessGroup (
                    Id @NVARCHAR(40) @NOT_NULL primary key,
                    Code @NVARCHAR(40) @NOT_NULL,
                    Name @NVARCHAR(96) @NOT_NULL,
                    IsActive @BOOL default 1 @NOT_NULL,
                    Remarks @NBLOB_TEXT @NULL,
                    CONSTRAINT UQ_TaxBusinessGroup_Code UNIQUE (Code),
                    CONSTRAINT UQ_TaxBusinessGroup_Name UNIQUE (Name)
                    )
                """);
        addTable(version, "TaxProductGroup", """
                CREATE TABLE TaxProductGroup (
                    Id @NVARCHAR(40) @NOT_NULL primary key,
                    Code @NVARCHAR(40) @NOT_NULL,
                    Name @NVARCHAR(96) @NOT_NULL,
                    IsActive @BOOL default 1 @NOT_NULL,
                    Remarks @NBLOB_TEXT @NULL,
                    CONSTRAINT UQ_TaxProductGroup_Code UNIQUE (Code),
                    CONSTRAINT UQ_TaxProductGroup_Name UNIQUE (Name)
                    )
                """);
        addTable(version, "TaxClause", """
                CREATE TABLE TaxClause (
                    Id @NVARCHAR(40) @NOT_NULL primary key,
                    Code @NVARCHAR(40) @NOT_NULL,
                    Name @NVARCHAR(96) @NOT_NULL,
                    ClauseText @NVARCHAR(512) @NOT_NULL,
                    IsActive @BOOL default 1 @NOT_NULL,
                    Remarks @NBLOB_TEXT @NULL,
                    CONSTRAINT UQ_TaxClause_Code UNIQUE (Code),
                    CONSTRAINT UQ_TaxClause_Name UNIQUE (Name)
                    )
                """);
        addTable(version, "FiscalYear", """
                CREATE TABLE FiscalYear (
                    Id @NVARCHAR(40) @NOT_NULL primary key,
                    Code @NVARCHAR(40) @NOT_NULL,
                    Name @NVARCHAR(96) @NOT_NULL,
                    StartDate @DATE @NOT_NULL,
                    EndDate @DATE @NOT_NULL,
                    IsActive @BOOL default 1 @NOT_NULL,
                    IsClosed @BOOL default 0 @NOT_NULL,
                    Remarks @NBLOB_TEXT @NULL,
                    CONSTRAINT UQ_FiscalYear_Code UNIQUE (Code),
                    CONSTRAINT UQ_FiscalYear_Name UNIQUE (Name)
                    )
                """);
        addTable(version, "PersonRoleType", """
                CREATE TABLE PersonRoleType (
                    Id @NVARCHAR(40) @NOT_NULL primary key,
                    Code @NVARCHAR(40) @NOT_NULL,
                    Name @NVARCHAR(96) @NOT_NULL,
                    Remarks @NBLOB_TEXT @NULL,
                    CONSTRAINT UQ_PersonRoleType_Code UNIQUE (Code),
                    CONSTRAINT UQ_PersonRoleType_Name UNIQUE (Name)
                    )
                """);
        addTable(version, "StockReason", """
                CREATE TABLE StockReason (
                    Id @NVARCHAR(40) @NOT_NULL primary key,
                    Code @NVARCHAR(40) @NOT_NULL,
                    Name @NVARCHAR(96) @NOT_NULL,
                    StockDirection integer default 0 @NOT_NULL,
                    AffectsCost @BOOL default 0 @NOT_NULL,
                    RequiresRemarks @BOOL default 0 @NOT_NULL,
                    IsSystem @BOOL default 0 @NOT_NULL,
                    IsActive @BOOL default 1 @NOT_NULL,
                    Remarks @NBLOB_TEXT @NULL,
                    CONSTRAINT UQ_StockReason_Code UNIQUE (Code),
                    CONSTRAINT UQ_StockReason_Name UNIQUE (Name)
                    )
                """);
        addTable(version, "ContactType", """
                CREATE TABLE ContactType
                (
                    Id                  @NVARCHAR(40) @NOT_NULL primary key,
                    Name                @NVARCHAR(96) @NOT_NULL,
                    IsActive            @BOOL default 1 @NOT_NULL
                )
                """);
        addTable(version, "AssetCategory", """
                CREATE TABLE AssetCategory
                (
                    Id                  @NVARCHAR(40) @NOT_NULL primary key,
                    Name                @NVARCHAR(96) @NOT_NULL,
                    IsActive            @BOOL default 1 @NOT_NULL
                )
                """);
        addTable(version, "AssetLocation", """
                CREATE TABLE AssetLocation
                (
                    Id                  @NVARCHAR(40) @NOT_NULL primary key,
                    Name                @NVARCHAR(96) @NOT_NULL,
                    IsActive            @BOOL default 1 @NOT_NULL
                )
                """);
        addTable(version, "AssetDepreciationMethod", """
                CREATE TABLE AssetDepreciationMethod
                (
                    Id                  @NVARCHAR(40) @NOT_NULL primary key,
                    Name                @NVARCHAR(96) @NOT_NULL,
                    IsActive            @BOOL default 1 @NOT_NULL
                )
                """);
        addTable(version, "ProductDimension", """
                CREATE TABLE ProductDimension (
                    Id @NVARCHAR(40) @NOT_NULL primary key,
                    Name @NVARCHAR(96) @NOT_NULL,
                    IsActive @BOOL default 1 @NOT_NULL
                    )
                """);
        addTable(version, "ProductAttributeGroup", """
                CREATE TABLE ProductAttributeGroup (
                    Id @NVARCHAR(40) @NOT_NULL primary key,
                    Name @NVARCHAR(96) @NOT_NULL,
                    DisplayOrder int default 0 @NOT_NULL,
                    IsActive @BOOL default 1 @NOT_NULL,
                    CONSTRAINT UQ_ProductAttributeGroup_Name UNIQUE (Name)
                    )
                """);
        addTable(version, "PriceListType", """
                CREATE TABLE PriceListType (
                     Id @NVARCHAR(40) @NOT_NULL primary key,
                    Code @NVARCHAR(40) @NOT_NULL,
                    Name @NVARCHAR(96) @NOT_NULL,
                    CurrencyId @NVARCHAR(40) @NOT_NULL,
                    IsTaxIncluded @BOOL default 1 @NOT_NULL,
                    IsDefault @BOOL default 0 @NOT_NULL,
                    IsActive @BOOL default 1 @NOT_NULL,
                    Remarks @NBLOB_TEXT @NULL,
                    CONSTRAINT UQ_PriceListType_Name UNIQUE (Name),
                    CONSTRAINT UQ_PriceListType_Code UNIQUE (Code),
                    FOREIGN KEY (CurrencyId) REFERENCES Currency(Id)
                    )
                """);
        addTable(version, "Company", """
                CREATE TABLE Company (
                    Id  @NVARCHAR(40)  @NOT_NULL primary key,
                    Code @NVARCHAR(40) @NOT_NULL,
                    Name @NVARCHAR(96) @NOT_NULL,
                    Title @NVARCHAR(160) @NULL,
                    TaxNumber @NVARCHAR(32) @NOT_NULL,
                    TaxOfficeId @NVARCHAR(40) @NULL,
                    CountryId @NVARCHAR(40) @NULL,
                    CurrencyId @NVARCHAR(40) @NULL,
                    AddressLine1 @NVARCHAR(160) @NULL,
                    AddressLine2 @NVARCHAR(160) @NULL,
                    City @NVARCHAR(96) @NULL,
                    PostalCode @NVARCHAR(16) @NULL,
                    Phone @NVARCHAR(32) @NULL,
                    Email @NVARCHAR(96) @NULL,
                    Website @NVARCHAR(96) @NULL,
                    CONSTRAINT UQ_Company_Code UNIQUE (Code),
                    CONSTRAINT UQ_Company_Name UNIQUE (Name),
                    FOREIGN KEY (TaxOfficeId) REFERENCES TaxOffice(Id),
                    FOREIGN KEY (CountryId) REFERENCES Country(Id),
                    FOREIGN KEY (CurrencyId) REFERENCES Currency(Id)
                    )
                """);
        addTable(version, "TaxJurisdiction", """
                CREATE TABLE TaxJurisdiction (
                    Id @NVARCHAR(40) @NOT_NULL primary key,
                    ParentId @NVARCHAR(40) @NULL,
                    CountryId @NVARCHAR(40) @NULL,
                    Code @NVARCHAR(40) @NOT_NULL,
                    Name @NVARCHAR(96) @NOT_NULL,
                    JurisdictionTypeId int default 1 @NOT_NULL,
                    RegionCode @NVARCHAR(40) @NULL,
                    PostalCodePattern @NVARCHAR(40) @NULL,
                    IsActive @BOOL default 1 @NOT_NULL,
                    Remarks @NBLOB_TEXT @NULL,
                    CONSTRAINT UQ_TaxJurisdiction_Code UNIQUE (Code),
                    FOREIGN KEY (ParentId) REFERENCES TaxJurisdiction(Id),
                    FOREIGN KEY (CountryId) REFERENCES Country(Id)
                    )
                """);
        addTable(version, "FiscalPeriod", """
                CREATE TABLE FiscalPeriod (
                    Id @NVARCHAR(40) @NOT_NULL primary key,
                    YearId  @NVARCHAR(40) @NOT_NULL,
                    Code @NVARCHAR(40) @NOT_NULL,
                    Name @NVARCHAR(96) @NOT_NULL,
                    PeriodNo integer @NOT_NULL,
                    StartDate @DATE @NOT_NULL,
                    EndDate @DATE @NOT_NULL,
                    IsClosed @BOOL default 0 @NOT_NULL,
                    Remarks @NBLOB_TEXT @NULL,
                    CONSTRAINT UQ_FiscalPeriod_Code UNIQUE (Code),
                    CONSTRAINT UQ_FiscalPeriod_FiscalYear_PeriodNo UNIQUE (YearId, PeriodNo),
                    FOREIGN KEY (YearId) REFERENCES FiscalYear(Id)
                    )
                """);
        addTable(version, "Person", """
                CREATE TABLE Person (
                    Id @NVARCHAR(40) @NOT_NULL primary key,
                    Code @NVARCHAR(40) @NOT_NULL,
                    Name @NVARCHAR(96) @NOT_NULL,
                    Title @NVARCHAR(160) @NULL,
                    TaxNumber @NVARCHAR(32) @NULL,
                    TaxOfficeId @NVARCHAR(40) @NULL,
                    TaxBusinessGroupId @NVARCHAR(40) @NULL,
                    CountryId @NVARCHAR(40) @NULL,
                    CurrencyId @NVARCHAR(40) @NULL,
                    LanguageId @NVARCHAR(40) @NULL,
                    AddressLine1 @NVARCHAR(160) @NULL,
                    AddressLine2 @NVARCHAR(160) @NULL,
                    City @NVARCHAR(96) @NULL,
                    PostalCode @NVARCHAR(16) @NULL,
                    Phone @NVARCHAR(32) @NULL,
                    Mobile @NVARCHAR(32) @NULL,
                    Email @NVARCHAR(96) @NULL,
                    Website @NVARCHAR(96) @NULL,
                    ContactPerson @NVARCHAR(96) @NULL,
                    Notes @NBLOB_TEXT @NULL,
                    IsCompany @BOOL default 1 @NOT_NULL,
                    IsActive @BOOL default 1 @NOT_NULL,
                    CONSTRAINT UQ_Person_Code UNIQUE (Code),
                    CONSTRAINT UQ_Person_Name UNIQUE (Name),
                    FOREIGN KEY (TaxOfficeId) REFERENCES TaxOffice(Id),
                    FOREIGN KEY (TaxBusinessGroupId) REFERENCES TaxBusinessGroup(Id),
                    FOREIGN KEY (CountryId) REFERENCES Country(Id),
                    FOREIGN KEY (CurrencyId) REFERENCES Currency(Id),
                    FOREIGN KEY (LanguageId) REFERENCES %s(Id)
                    )
                """.formatted(DbConfig.sysLangTableName()));
        addTable(version, "Category", """
                CREATE TABLE Category (
                    Id @NVARCHAR(40) @NOT_NULL primary key,
                    ParentId @NVARCHAR(40) @NULL,
                    Code @NVARCHAR(40) @NOT_NULL,
                    Name @NVARCHAR(96) @NOT_NULL,
                    LevelNo integer default 0 @NOT_NULL,
                    SortNo integer default 0 @NOT_NULL,
                    TaxProductGroupId @NVARCHAR(40) @NULL,
                    RevenueAccount @NVARCHAR(40) @NULL,
                    ExpenseAccount @NVARCHAR(40) @NULL,
                    IsSystem @BOOL default 0 @NOT_NULL,
                    IsActive @BOOL default 1 @NOT_NULL,
                    Remarks @NBLOB_TEXT @NULL,
                    CONSTRAINT UQ_Category_Code UNIQUE (Code),
                    CONSTRAINT UQ_Category_Name UNIQUE (Name),
                    FOREIGN KEY (ParentId) REFERENCES Category(Id),
                    FOREIGN KEY (TaxProductGroupId) REFERENCES TaxProductGroup(Id)
                    )
                """);
        addTable(version, "FixedAsset", """
                CREATE TABLE FixedAsset
                (
                    Id                  @NVARCHAR(40) @NOT_NULL primary key,
                    Code                @NVARCHAR(40) @NOT_NULL,
                    Name                @NVARCHAR(96) @NOT_NULL,
                    AssetCategoryId     @NVARCHAR(40) @NOT_NULL,
                    AssetLocationId     @NVARCHAR(40) @NOT_NULL,
                    AssetDepreciationMethodId   @NVARCHAR(40) @NULL,
                    PurchaseDate           @DATE @NULL,
                    PurchaseValue          @DECIMAL_(18, 4) @NULL,
                    UsefulLifeMonths       int @NULL,
                    DepreciationRate       @DECIMAL_(18, 4) @NULL,
                    SerialNumber        @NVARCHAR(96) @NULL,
                    Manufacturer        @NVARCHAR(96) @NULL,
                    Model               @NVARCHAR(96) @NULL,
                    IsActive            @BOOL default 1 @NOT_NULL,
                    Notes               @NBLOB_TEXT @NULL,
                    FOREIGN KEY (AssetCategoryId) REFERENCES AssetCategory(Id),
                    FOREIGN KEY (AssetLocationId) REFERENCES AssetLocation(Id),
                    FOREIGN KEY (AssetDepreciationMethodId) REFERENCES AssetDepreciationMethod(Id)
                )
                """);
        addTable(version, "ProductDimensionValue", """
                CREATE TABLE ProductDimensionValue (
                    Id @NVARCHAR(40) @NOT_NULL primary key,
                    ProductDimensionId @NVARCHAR(40) @NOT_NULL,
                    Name @NVARCHAR(96) @NOT_NULL,
                    IsActive @BOOL default 1 @NOT_NULL,
                    FOREIGN KEY (ProductDimensionId) REFERENCES ProductDimension(Id)
                    )
                """);
        addTable(version, "CompanyBranch", """
                CREATE TABLE CompanyBranch (
                    Id  @NVARCHAR(40)  @NOT_NULL primary key,
                    CompanyId @NVARCHAR(40) @NOT_NULL,
                    Code @NVARCHAR(40) @NOT_NULL,
                    Name @NVARCHAR(96) @NOT_NULL,
                    AddressLine1 @NVARCHAR(160) @NULL,
                    AddressLine2 @NVARCHAR(160) @NULL,
                    City @NVARCHAR(96) @NULL,
                    PostalCode @NVARCHAR(16) @NULL,
                    CountryId @NVARCHAR(40) @NOT_NULL,
                    Phone @NVARCHAR(32) @NULL,
                    Email @NVARCHAR(96) @NULL,
                    IsPrimary int default 0 @NOT_NULL,
                    IsActive int default 1 @NOT_NULL,
                    CONSTRAINT UQ_CompanyBranch_Code UNIQUE (Code),
                    CONSTRAINT UQ_CompanyBranch_Name UNIQUE (Name),
                    FOREIGN KEY (CompanyId) REFERENCES Company(Id),
                    FOREIGN KEY (CountryId) REFERENCES Country(Id),
                    CONSTRAINT UQ_CompanyBranch_CompanyId_Code UNIQUE (CompanyId, Code)
                    )
                """);
        addTable(version, "CompanyBankAccount", """
                CREATE TABLE CompanyBankAccount (
                    Id  @NVARCHAR(40)  @NOT_NULL primary key,
                    CompanyId @NVARCHAR(40) @NOT_NULL,
                    Code @NVARCHAR(40) @NOT_NULL,
                    Name @NVARCHAR(96) @NOT_NULL,
                    BankName @NVARCHAR(96) @NOT_NULL,
                    Iban @NVARCHAR(40) @NOT_NULL,
                    SwiftBic @NVARCHAR(16) @NULL,
                    CurrencyId @NVARCHAR(40) @NOT_NULL,
                    IsDefault int default 0 @NOT_NULL,
                    IsActive int default 1 @NOT_NULL,
                    CONSTRAINT UQ_CompanyBankAccount_Code UNIQUE (Code),
                    CONSTRAINT UQ_CompanyBankAccount_Name UNIQUE (Name),
                    FOREIGN KEY (CompanyId) REFERENCES Company(Id),
                    FOREIGN KEY (CurrencyId) REFERENCES Currency(Id),
                    CONSTRAINT UQ_CompanyBankAccount_CompanyId_Code UNIQUE (CompanyId, Code)
                    )
                """);
        addTable(version, "TaxRule", """
                CREATE TABLE TaxRule (
                    Id @NVARCHAR(40) @NOT_NULL primary key,
                    Code @NVARCHAR(40) @NOT_NULL,
                    Name @NVARCHAR(96) @NOT_NULL,
                    TaxBusinessGroupId @NVARCHAR(40) @NOT_NULL,
                    TaxProductGroupId @NVARCHAR(40) @NOT_NULL,
                    OriginTaxJurisdictionId @NVARCHAR(40) @NULL,
                    DestinationTaxJurisdictionId @NVARCHAR(40) @NULL,
                    TaxRateId @NVARCHAR(40) @NOT_NULL,
                    TaxClauseId @NVARCHAR(40) @NULL,
                    TradeTypeId int default 0 @NOT_NULL,
                    TaxCalculationTypeId int default 1 @NOT_NULL,
                    Priority int default 0 @NOT_NULL,
                    IsExempt @BOOL default 0 @NOT_NULL,
                    IsReverseCharge @BOOL default 0 @NOT_NULL,
                    ValidFrom @DATE @NULL,
                    ValidTo @DATE @NULL,
                    IsActive @BOOL default 1 @NOT_NULL,
                    Remarks @NBLOB_TEXT @NULL,
                    CONSTRAINT UQ_TaxRule_Code UNIQUE (Code),
                    CONSTRAINT UQ_TaxRule_Name UNIQUE (Name),
                    FOREIGN KEY (TaxBusinessGroupId) REFERENCES TaxBusinessGroup(Id),
                    FOREIGN KEY (TaxProductGroupId) REFERENCES TaxProductGroup(Id),
                    FOREIGN KEY (OriginTaxJurisdictionId) REFERENCES TaxJurisdiction(Id),
                    FOREIGN KEY (DestinationTaxJurisdictionId) REFERENCES TaxJurisdiction(Id),
                    FOREIGN KEY (TaxRateId) REFERENCES TaxRate(Id),
                    FOREIGN KEY (TaxClauseId) REFERENCES TaxClause(Id)
                    )
                """);
        addTable(version, "PersonRole", """
                CREATE TABLE PersonRole (
                    Id @NVARCHAR(40) @NOT_NULL primary key,
                    PersonId @NVARCHAR(40) @NOT_NULL,
                    RoleTypeId @NVARCHAR(40) @NOT_NULL,
                    Remarks @NBLOB_TEXT @NULL,
                    FOREIGN KEY (PersonId) REFERENCES Person(Id),
                    FOREIGN KEY (RoleTypeId) REFERENCES PersonRoleType(Id),
                    CONSTRAINT UQ_PersonRole_Person_Role UNIQUE (PersonId, RoleTypeId)
                    )
                """);
        addTable(version, "CostCenter", """
                CREATE TABLE CostCenter (
                    Id @NVARCHAR(40) @NOT_NULL primary key,
                    Code @NVARCHAR(40) @NOT_NULL,
                    Name @NVARCHAR(96) @NOT_NULL,
                    ParentCostCenterId @NVARCHAR(40) @NULL,
                    ManagerPersonId @NVARCHAR(40) @NULL,
                    StartDate @DATE @NULL,
                    EndDate @DATE @NULL,
                    IsActive @BOOL default 1 @NOT_NULL,
                    Remarks @NBLOB_TEXT @NULL,
                    CONSTRAINT UQ_CostCenter_Code UNIQUE (Code),
                    CONSTRAINT UQ_CostCenter_Name UNIQUE (Name),
                    FOREIGN KEY (ParentCostCenterId) REFERENCES CostCenter(Id),
                    FOREIGN KEY (ManagerPersonId) REFERENCES Person(Id)
                    )
                """);
        addTable(version, "Product", """
                CREATE TABLE Product (
                    Id @NVARCHAR(40) @NOT_NULL primary key,
                    Code @NVARCHAR(40) @NOT_NULL,
                    Name @NVARCHAR(96) @NOT_NULL,
                    ProductTypeId integer @NOT_NULL,
                    CategoryId @NVARCHAR(40) @NULL,
                    TaxProductGroupId @NVARCHAR(40) @NULL,
                    PrimaryUnitOfMeasureId @NVARCHAR(40) @NOT_NULL,
                    Barcode @NVARCHAR(64) @NULL,
                    Weight @DECIMAL @NULL,
                    Volume @DECIMAL @NULL,
                    IsActive @BOOL default 1 @NOT_NULL,
                    Remarks @NBLOB_TEXT @NULL,
                    CONSTRAINT UQ_Product_Code UNIQUE (Code),
                    CONSTRAINT UQ_Product_Name UNIQUE (Name),
                    FOREIGN KEY (CategoryId) REFERENCES Category(Id),
                    FOREIGN KEY (TaxProductGroupId) REFERENCES TaxProductGroup(Id),
                    FOREIGN KEY (PrimaryUnitOfMeasureId) REFERENCES UnitOfMeasure(Id)
                    )
                """);
        addTable(version, "PersonAddress", """
                CREATE TABLE PersonAddress
                (
                    Id                  @NVARCHAR(40) @NOT_NULL primary key,
                    PersonId            @NVARCHAR(40) @NOT_NULL,
                    AddressTypeId       int @NOT_NULL,
                    Name                @NVARCHAR(96) @NULL,
                    CountryId           @NVARCHAR(40) @NULL,
                    Region              @NVARCHAR(96) @NULL,
                    City                @NVARCHAR(96) @NULL,
                    PostalCode          @NVARCHAR(40) @NULL,
                    AddressLine1        @NVARCHAR(96) @NULL,
                    AddressLine2        @NVARCHAR(96) @NULL,
                    IsDefault           @BOOL default 0 @NOT_NULL,
                    Notes               @NBLOB_TEXT @NULL,
                    FOREIGN KEY (PersonId) REFERENCES Person(Id),
                    FOREIGN KEY (CountryId) REFERENCES Country(Id)
                )
                """);
        addTable(version, "PersonContact", """
                CREATE TABLE PersonContact
                (
                    Id                  @NVARCHAR(40) @NOT_NULL primary key,
                    PersonId            @NVARCHAR(40) @NOT_NULL,
                    ContactTypeId       @NVARCHAR(40) @NOT_NULL,
                    Name                @NVARCHAR(96) @NOT_NULL,
                    JobTitle            @NVARCHAR(96) @NULL,
                    Phone               @NVARCHAR(40) @NULL,
                    Mobile              @NVARCHAR(40) @NULL,
                    Email               @NVARCHAR(96) @NULL,
                    IsDefault           @BOOL default 0 @NOT_NULL,
                    Notes               @NBLOB_TEXT @NULL,
                    FOREIGN KEY (PersonId) REFERENCES Person(Id),
                    FOREIGN KEY (ContactTypeId) REFERENCES ContactType(Id)
                )
                """);
        addTable(version, "PersonBankAccount", """
                CREATE TABLE PersonBankAccount
                (
                    Id                  @NVARCHAR(40) @NOT_NULL primary key,
                    PersonId            @NVARCHAR(40) @NOT_NULL,
                    BankId              @NVARCHAR(40) @NOT_NULL,
                    Name                @NVARCHAR(96) @NOT_NULL,
                    Iban                @NVARCHAR(40) @NULL,
                    SwiftCode           @NVARCHAR(40) @NULL,
                    IsDefault           @BOOL default 0 @NOT_NULL,
                    IsActive            @BOOL default 1 @NOT_NULL,
                    Notes               @NBLOB_TEXT @NULL,
                    FOREIGN KEY (PersonId) REFERENCES Person(Id),
                    FOREIGN KEY (BankId) REFERENCES Bank(Id)
                )
                """);
        addTable(version, "AssetAssignment", """
                CREATE TABLE AssetAssignment
                (
                    Id                  @NVARCHAR(40) @NOT_NULL primary key,
                    FixedAssetId        @NVARCHAR(40) @NOT_NULL,
                    PersonId            @NVARCHAR(40) @NULL,
                    AssignmentDate      @DATE @NULL,
                    ReturnDate          @DATE @NULL,
                    Notes               @NBLOB_TEXT @NULL,
                    FOREIGN KEY (FixedAssetId) REFERENCES FixedAsset(Id),
                    FOREIGN KEY (PersonId) REFERENCES Person(Id)
                )
                """);
        addTable(version, "AssetMaintenance", """
                CREATE TABLE AssetMaintenance
                (
                    Id                  @NVARCHAR(40) @NOT_NULL primary key,
                    FixedAssetId        @NVARCHAR(40) @NOT_NULL,
                    %s                  @DATE @NOT_NULL,
                    Description         @NVARCHAR(255) @NOT_NULL,
                    Cost                @DECIMAL_(18, 4) @NULL,
                    Notes               @NBLOB_TEXT @NULL,
                    FOREIGN KEY (FixedAssetId) REFERENCES FixedAsset(Id)
                )
                """.formatted(provider instanceof SqlProviderFirebird || provider instanceof SqlProviderOracle
                        ? provider.quoteName("DATE") : "Date"));
        addTable(version, "AssetDocument", """
                CREATE TABLE AssetDocument
                (
                    Id                  @NVARCHAR(40) @NOT_NULL primary key,
                    FixedAssetId        @NVARCHAR(40) @NOT_NULL,
                    Name                @NVARCHAR(96) @NOT_NULL,
                    FileName            @NVARCHAR(255) @NULL,
                    Description         @NVARCHAR(255) @NULL,
                    BlobText            @NBLOB_TEXT @NULL,
                    FOREIGN KEY (FixedAssetId) REFERENCES FixedAsset(Id)
                )
                """);
        addTable(version, "AssetInsurance", """
                CREATE TABLE AssetInsurance (
                    Id @NVARCHAR(40) @NOT_NULL primary key,
                    FixedAssetId @NVARCHAR(40) @NOT_NULL,
                    PolicyNumber @NVARCHAR(96) @NULL,
                    StartDate @DATE @NULL,
                    EndDate @DATE @NULL,
                    Amount @DECIMAL_(18, 4) @NULL,
                    IsActive @BOOL default 1 @NOT_NULL,
                    Notes @NBLOB_TEXT @NULL,
                    FOREIGN KEY (FixedAssetId) REFERENCES FixedAsset(Id)
                    )
                """);
        addTable(version, "PriceList", """
                CREATE TABLE PriceList (
                   Id @NVARCHAR(40) @NOT_NULL primary key,
                    PriceListTypeId @NVARCHAR(40) @NOT_NULL,
                    DiscountCategoryId @NVARCHAR(40) @NULL,
                    CustomerId @NVARCHAR(40) @NULL,
                    ProductId @NVARCHAR(40) @NOT_NULL,
                    UnitOfMeasureId @NVARCHAR(40) @NOT_NULL,
                    MinQuantity @DECIMAL_(18, 4) default 0 @NOT_NULL,
                    UnitPrice @DECIMAL_(18, 4) @NOT_NULL,
                    ValidFrom @DATE @NULL,
                    ValidTo @DATE @NULL,
                    IsActive @BOOL default 1 @NOT_NULL,
                    Remarks @NBLOB_TEXT @NULL,
                    FOREIGN KEY (PriceListTypeId) REFERENCES PriceListType(Id),
                    FOREIGN KEY (DiscountCategoryId) REFERENCES DiscountCategory(Id),
                    FOREIGN KEY (CustomerId) REFERENCES Person(Id),
                    FOREIGN KEY (ProductId) REFERENCES Product(Id),
                    FOREIGN KEY (UnitOfMeasureId) REFERENCES UnitOfMeasure(Id)
                    )
                """);
        addTable(version, "ProductGroups", """
                CREATE TABLE ProductGroups (
                    Id @NVARCHAR(40) @NOT_NULL primary key,
                    ProductId @NVARCHAR(40) @NOT_NULL,
                    GroupId @NVARCHAR(40) @NOT_NULL,
                    Remarks @NBLOB_TEXT @NULL,
                    CONSTRAINT UQ_ProductGroups_Product_Group UNIQUE (ProductId, GroupId),
                    FOREIGN KEY (ProductId) REFERENCES Product(Id),
                    FOREIGN KEY (GroupId) REFERENCES ProductGroup(Id)
                    )
                """);
        addTable(version, "Warehouse", """
                CREATE TABLE Warehouse (
                                             Id @NVARCHAR(40) @NOT_NULL primary key,
                    Code @NVARCHAR(40) @NOT_NULL,
                    Name @NVARCHAR(96) @NOT_NULL,
                    CompanyId @NVARCHAR(40) @NOT_NULL,
                    BranchId @NVARCHAR(40) @NULL,
                    WarehouseTypeId integer default 0 @NOT_NULL,
                    AddressLine1 @NVARCHAR(160) @NULL,
                    AddressLine2 @NVARCHAR(160) @NULL,
                    City @NVARCHAR(96) @NULL,
                    PostalCode @NVARCHAR(16) @NULL,
                    CountryId @NVARCHAR(40) @NULL,
                    Phone @NVARCHAR(32) @NULL,
                    Email @NVARCHAR(96) @NULL,
                    ResponsiblePersonId @NVARCHAR(40) @NULL,
                    IsActive @BOOL default 1 @NOT_NULL,
                    IsVirtual @BOOL default 0 @NOT_NULL,
                    AllowNegativeStock @BOOL default 0 @NOT_NULL,
                    AffectsAvailability @BOOL default 1 @NOT_NULL,
                    Remarks @NBLOB_TEXT @NULL,
                    CONSTRAINT UQ_Warehouse_Code UNIQUE (Code),
                    CONSTRAINT UQ_Warehouse_Name UNIQUE (Name),
                    FOREIGN KEY (CompanyId) REFERENCES Company(Id),
                    FOREIGN KEY (BranchId) REFERENCES CompanyBranch(Id),
                    FOREIGN KEY (CountryId) REFERENCES Country(Id),
                    FOREIGN KEY (ResponsiblePersonId) REFERENCES Person(Id)
                    )
                """);
        addTable(version, "Project", """
                CREATE TABLE Project (
                    Id @NVARCHAR(40) @NOT_NULL primary key,
                    Code @NVARCHAR(40) @NOT_NULL,
                    Name @NVARCHAR(96) @NOT_NULL,
                    CustomerId @NVARCHAR(40) @NULL,
                    ProjectStatusId integer default 0 @NOT_NULL,
                    StartDate @DATE @NULL,
                    EndDate @DATE @NULL,
                    CostCenterId @NVARCHAR(40) @NULL,
                    ManagerPersonId @NVARCHAR(40) @NULL,
                    IsActive @BOOL default 1 @NOT_NULL,
                    Remarks @NBLOB_TEXT @NULL,
                    CONSTRAINT UQ_Project_Code UNIQUE (Code),
                    CONSTRAINT UQ_Project_Name UNIQUE (Name),
                    FOREIGN KEY (CustomerId) REFERENCES Person(Id),
                    FOREIGN KEY (CostCenterId) REFERENCES CostCenter(Id),
                    FOREIGN KEY (ManagerPersonId) REFERENCES Person(Id)
                    )
                """);
        addTable(version, "ProductCategory", """
                CREATE TABLE ProductCategory (
                    Id @NVARCHAR(40) @NOT_NULL primary key,
                    ProductId @NVARCHAR(40) @NOT_NULL,
                    CategoryId @NVARCHAR(40) @NOT_NULL,
                    IsActive @BOOL default 1 @NOT_NULL,
                    FOREIGN KEY (ProductId) REFERENCES Product(Id),
                    FOREIGN KEY (CategoryId) REFERENCES Category(Id),
                    CONSTRAINT UQ_ProductCategory_Product_Category UNIQUE (ProductId, CategoryId)
                    )
                """);
        addTable(version, "ProductUnitOfMeasure", """
                CREATE TABLE ProductUnitOfMeasure (
                    Id @NVARCHAR(40) @NOT_NULL primary key,
                    ProductId @NVARCHAR(40) @NOT_NULL,
                    UnitId @NVARCHAR(40) @NOT_NULL,
                    Ratio @DECIMAL @NOT_NULL,
                    Barcode @NVARCHAR(64) @NULL,
                    IsSalesDefault @BOOL default 0 @NOT_NULL,
                    IsPurchaseDefault @BOOL default 0 @NOT_NULL,
                    IsActive @BOOL default 1 @NOT_NULL,
                    Remarks @NBLOB_TEXT @NULL,
                    CONSTRAINT UQ_ProductUnitOfMeasure_Product_Unit UNIQUE (ProductId, UnitId),
                    FOREIGN KEY (ProductId) REFERENCES Product(Id),
                    FOREIGN KEY (UnitId) REFERENCES UnitOfMeasure(Id)
                    )
                """);
        addTable(version, "ProductBarcode", """
                CREATE TABLE ProductBarcode
                (
                    Id                  @NVARCHAR(40) @NOT_NULL primary key,
                    ProductId           @NVARCHAR(40) @NOT_NULL,
                    Barcode             @NVARCHAR(512) @NOT_NULL,
                    Name                @NVARCHAR(96) @NULL,
                    IsDefault           @BOOL default 0 @NOT_NULL,
                    IsActive            @BOOL default 1 @NOT_NULL,
                    Notes               @NBLOB_TEXT @NULL,
                    FOREIGN KEY (ProductId) REFERENCES Product(Id)
                )
                """);
        addTable(version, "ProductSupplier", """
                CREATE TABLE ProductSupplier
                (
                    Id                  @NVARCHAR(40) @NOT_NULL primary key,
                    ProductId           @NVARCHAR(40) @NOT_NULL,
                    SupplierId          @NVARCHAR(40) @NOT_NULL,
                    SupplierCode        @NVARCHAR(96) @NULL,
                    LeadDays            int @NULL,
                    LastCost            @DECIMAL_(18, 4) @NULL,
                    IsDefault           @BOOL default 0 @NOT_NULL,
                    IsActive            @BOOL default 1 @NOT_NULL,
                    Notes               @NBLOB_TEXT @NULL,
                    FOREIGN KEY (ProductId) REFERENCES Product(Id),
                    FOREIGN KEY (SupplierId) REFERENCES Person(Id)
                )
                """);
        addTable(version, "BillOfMaterial", """
                CREATE TABLE BillOfMaterial
                (
                    Id                  @NVARCHAR(40) @NOT_NULL primary key,
                    ProductId           @NVARCHAR(40) @NOT_NULL,
                    Name                @NVARCHAR(96) @NOT_NULL,
                    Quantity            @DECIMAL_(18, 4) @NOT_NULL,
                    IsDefault           @BOOL default 0 @NOT_NULL,
                    IsActive            @BOOL default 1 @NOT_NULL,
                    Notes               @NBLOB_TEXT @NULL,
                    FOREIGN KEY (ProductId) REFERENCES Product(Id)
                )
                """);
        addTable(version, "CashAccount", """
                CREATE TABLE CashAccount
                (
                    Id                  @NVARCHAR(40) @NOT_NULL primary key,
                    Code                @NVARCHAR(40) @NOT_NULL,
                    Name                @NVARCHAR(96) @NOT_NULL,
                    CurrencyId          @NVARCHAR(40) @NOT_NULL,
                    CompanyBranchId     @NVARCHAR(40) @NULL,
                    Balance             @DECIMAL_(18, 4) @NULL,
                    IsActive            @BOOL default 1 @NOT_NULL,
                    Notes               @NBLOB_TEXT @NULL,
                    FOREIGN KEY (CurrencyId) REFERENCES Currency(Id),
                    FOREIGN KEY (CompanyBranchId) REFERENCES CompanyBranch(Id)
                )
                """);
        addTable(version, "ProductImage", """
                CREATE TABLE ProductImage (
                    Id @NVARCHAR(40) @NOT_NULL primary key,
                    ProductId @NVARCHAR(40) @NOT_NULL,
                    Name @NVARCHAR(96) @NOT_NULL,
                    ImageBlob @BLOB @NULL,
                    IsDefault @BOOL default 0 @NOT_NULL,
                    IsActive @BOOL default 1 @NOT_NULL,
                    DisplayOrder int default 0 @NOT_NULL,
                    Remarks @NBLOB_TEXT @NULL,
                    FOREIGN KEY (ProductId) REFERENCES Product(Id)
                    )
                """);
        addTable(version, "ProductAttribute", """
                CREATE TABLE ProductAttribute (
                    Id @NVARCHAR(40) @NOT_NULL primary key,
                    ProductId @NVARCHAR(40) @NOT_NULL,
                    ProductAttributeGroupId @NVARCHAR(40) @NULL,
                    Name @NVARCHAR(96) @NOT_NULL,
                    TypeId int @NOT_NULL,
                    TextValue @NVARCHAR(512) @NOT_NULL,
                    UnitOfMeasure @NVARCHAR(30) @NULL,
                    DisplayOrder int default 0 @NOT_NULL,
                    IsSpec @BOOL default 1 @NOT_NULL,
                    IsFilter @BOOL default 0 @NOT_NULL,
                    IsActive @BOOL default 1 @NOT_NULL,
                    CONSTRAINT UQ_ProductAttribute_Product_Name UNIQUE (ProductId, Name),
                    FOREIGN KEY (ProductId) REFERENCES Product(Id),
                    FOREIGN KEY (ProductAttributeGroupId) REFERENCES ProductAttributeGroup(Id)
                    )
                """);
        addTable(version, "ProductWarehouse", """
                CREATE TABLE ProductWarehouse
                (
                    Id                  @NVARCHAR(40) @NOT_NULL primary key,
                    ProductId           @NVARCHAR(40) @NOT_NULL,
                    WarehouseId         @NVARCHAR(40) @NOT_NULL,
                    MinStock            @DECIMAL_(18, 4) @NULL,
                    MaxStock            @DECIMAL_(18, 4) @NULL,
                    ReorderPoint        @DECIMAL_(18, 4) @NULL,
                    IsDefault           @BOOL default 0 @NOT_NULL,
                    IsActive            @BOOL default 1 @NOT_NULL,
                    Notes               @NBLOB_TEXT @NULL,
                    FOREIGN KEY (ProductId) REFERENCES Product(Id),
                    FOREIGN KEY (WarehouseId) REFERENCES Warehouse(Id)
                )
                """);
        addTable(version, "WarehouseLocation", """
                CREATE TABLE WarehouseLocation
                (
                    Id                  @NVARCHAR(40) @NOT_NULL primary key,
                    WarehouseId         @NVARCHAR(40) @NOT_NULL,
                    Name                @NVARCHAR(96) @NOT_NULL,
                    Zone                @NVARCHAR(40) @NULL,
                    Aisle               @NVARCHAR(40) @NULL,
                    Rack                @NVARCHAR(40) @NULL,
                    Shelf               @NVARCHAR(40) @NULL,
                    Bin                 @NVARCHAR(40) @NULL,
                    IsActive            @BOOL default 1 @NOT_NULL,
                    Notes               @NBLOB_TEXT @NULL,
                    FOREIGN KEY (WarehouseId) REFERENCES Warehouse(Id)
                )
                """);
        addTable(version, "BillOfMaterialLine", """
                CREATE TABLE BillOfMaterialLine
                (
                    Id                  @NVARCHAR(40) @NOT_NULL primary key,
                    BillOfMaterialId    @NVARCHAR(40) @NOT_NULL,
                    ProductId           @NVARCHAR(40) @NOT_NULL,
                    Quantity            @DECIMAL_(18, 4) @NOT_NULL,
                    Notes               @NBLOB_TEXT @NULL,
                    FOREIGN KEY (BillOfMaterialId) REFERENCES BillOfMaterial(Id),
                    FOREIGN KEY (ProductId) REFERENCES Product(Id)
                )
                """);
    }

    //  ● Initial data
    /** Keeps the original series patterns and starting numbers. */
    private static void registerNumberSeries(SchemaVersion version) {
        String table = DbConfig.sysNumberSeriesTableName();
        DataTableDef.validateIdentifier(table);
        addSeries(version, table, UUID.randomUUID(), "CashAccount", "CashAccount", "CASH-{XXXXXX}", 1);
        addSeries(version, table, UUID.randomUUID(), "Company", "Company", "{XXXXXX}", 2);
        addSeries(version, table, UUID.randomUUID(), "FixedAsset", "FixedAsset", "AST-{XXXXXX}", 1);
        addSeries(version, table, UUID.randomUUID(), "Product", "Product", "{XXXXXX}", 1);
        addSeries(version, table, UUID.randomUUID(), "Project", "Project", "{YYYY}-{XXXX}", 1);
        addSeries(version, table, UUID.randomUUID(), "SalesPerson", "SalesPerson", "{XXXX}", 1);
        addSeries(version, table, UUID.randomUUID(), "Warehouse", "Warehouse", "WH-{XXXXXX}", 1);
    }
    /** Creates a fresh numbering sequence for a known application series. */
    private static void addSeries(SchemaVersion version, String table, Object id, String code, String name,
                                  String pattern, int next) {
        version.statementsAfter().add("""
                insert into %s (Id, Code, Name, Pattern, ResetPeriodId, NextNumber, LastResetValue, IsActive)
                values ('%s', '%s', '%s', '%s', 0, %d, null, 1)
                """.formatted(table, id, code, name, pattern, next));
    }
    /** Registers the initial party and contact types. */
    private static void registerTypes(SchemaVersion version) {
        version.statementsAfter().add("""
                insert into PersonRoleType (Id, Code, Name)
                values ('d5db7266-37e2-41c6-841b-21e416d2d640', 'CUS', 'Customer')
                """);
        version.statementsAfter().add("""
                insert into PersonRoleType (Id, Code, Name)
                values ('bd07b0c5-ccf3-4b71-8ee0-4dd67a1fa5f9', 'SUP', 'Supplier')
                """);
        version.statementsAfter().add("""
                insert into PersonRoleType (Id, Code, Name)
                values ('7fa7d45c-8b04-432d-8d82-253161fc42c8', 'CAR', 'Carrier')
                """);
        version.statementsAfter().add("""
                insert into PersonRoleType (Id, Code, Name)
                values ('f0ed43b4-2bab-422b-9270-672922825314', 'EMP', 'Employee')
                """);
        version.statementsAfter().add("""
                insert into PersonRoleType (Id, Code, Name)
                values ('f5e560a0-e442-4135-af13-608ef93e8896', 'MGR', 'Manager')
                """);
        version.statementsAfter().add("""
                insert into ContactType (Id, Name, IsActive)
                values ('7d6681fc-0a07-465d-8532-be8d5402b549', 'Sales', 1)
                """);
        version.statementsAfter().add("""
                insert into ContactType (Id, Name, IsActive)
                values ('4538603f-979d-445a-95bc-037ca4c7c767', 'Accounting', 1)
                """);
        version.statementsAfter().add("""
                insert into ContactType (Id, Name, IsActive)
                values ('be1d9202-d8a4-4762-8949-5a875a517186', 'Technical', 1)
                """);
        version.statementsAfter().add("""
                insert into ContactType (Id, Name, IsActive)
                values ('a25dcdde-a1d7-4d99-87d8-a8ebbe680007', 'Logistics', 1)
                """);
        version.statementsAfter().add("""
                insert into Company (Id, Code, Name, Title, TaxNumber)
                values ('%s', '000001', 'Tripous Demo SA', 'Tripous Demo Company', '0123456789')
                """.formatted(SystemSchema.DEFAULT_COMPANY_ID));
    }

    //  ● Construction
    /** Preserves the original descriptor for callers that use the default dialect. */
    public SchemaVersion1() {
        this(null);
    }
    /** Quotes reserved column names for the target provider. */
    public SchemaVersion1(SqlProvider provider) {
        this.provider = provider;
    }

    //  ● Registration
    /** Registers all changes for this version. */
    @Override
    protected void registerInternal(SchemaVersion version) {
        DataTableDef.validateIdentifier(DbConfig.sysLangTableName());
        registerTables(version);
        registerNumberSeries(version);
        registerTypes(version);
    }
    /** Returns the schema version. */
    @Override
    public int versionNumber() {
        return 1;
    }
}
