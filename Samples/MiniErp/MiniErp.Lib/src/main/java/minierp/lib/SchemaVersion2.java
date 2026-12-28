/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package minierp.lib;

import java.util.Locale;
import java.util.Objects;
import java.util.UUID;

import minierp.common.TradeType;
import tripous.data.*;
import tripous.samples.SessionSchema;

/** Adds document workflows, session storage and commercial unit defaults. */
public class SchemaVersion2 extends SchemaVersionDef {
    // These identifiers belong to SalesOrderDataModule once it is available.
    private static final String salesOrderTypeId = "44dc0c77-aea4-4559-b1c2-315399dcb4ca";
    private static final String salesOrderDraftSeriesId = "b47ee15c-c4bf-4c62-9db0-00e7474c5f6c";
    private static final String salesOrderFinalSeriesId = "8eec502d-4c8f-463c-b1eb-1b9cbb02edc5";
    private final SqlProvider provider;

    //  ● Commercial units
    /** Matches quoted changes to the unquoted names in version one. */
    private String storageName(String name) {
        if (provider instanceof SqlProviderPostgreSql)
            return name.toLowerCase(Locale.ROOT);
        if (provider instanceof SqlProviderOracle || provider instanceof SqlProviderFirebird)
            return name.toUpperCase(Locale.ROOT);
        return name;
    }
    /** Copies the first eligible default by link ID before retiring its flag. */
    private void migrateUnit(SchemaVersion version, String field, String flag) {
        var statements = version.statementsAfter();
        // Firebird exposes added columns to DML only after the structural commit.
        var additions = provider instanceof SqlProviderFirebird ? version.statements() : statements;
        additions.add(provider.addColumnSql(storageName("Product"),
                provider.quoteName(storageName(field)) + " @NVARCHAR(40) @NULL"));
        statements.add("""
                update Product
                set %s = (
                    select U.UnitId from ProductUnitOfMeasure U
                    where U.Id = (
                        select min(D.Id) from ProductUnitOfMeasure D
                        where D.ProductId = Product.Id and D.%s <> 0 and D.IsActive <> 0 and D.Ratio > 0
                    )
                )
                """.formatted(field, flag));
        if (provider instanceof SqlProviderMsSql)
            statements.add(provider.dropColumnDefaultSql("ProductUnitOfMeasure", flag));
        statements.add(provider.dropColumnSql(storageName("ProductUnitOfMeasure"), storageName(flag)));
    }

    //  ● Tables
    /** Adds a table in dependency order. */
    private static void addTable(SchemaVersion version, String name, String sql) {
        var tbl = new SchemaItem();
        tbl.setName(name);
        tbl.setSqlText(sql);
        version.tables().add(tbl);
    }
    /** Registers the tables before their seed rows. */
    private static void registerTables(SchemaVersion version) {
        addTable(version, "DocumentType", """
                CREATE TABLE DocumentType (
                    Id @NVARCHAR(40) @NOT_NULL primary key,
                    Code @NVARCHAR(40) @NOT_NULL,
                    Name @NVARCHAR(96) @NOT_NULL,
                    TradeTypeId int @NOT_NULL,
                    NumberSeriesId @NVARCHAR(40) @NOT_NULL,
                    ModuleName @NVARCHAR(96) @NOT_NULL,
                    IsActive @BOOL default 1 @NOT_NULL,
                    IsSystem @BOOL default 0 @NOT_NULL,
                    AllowManualNumber @BOOL default 0 @NOT_NULL,
                    AutoComplete @BOOL default 0 @NOT_NULL,
                    AffectsStock @BOOL default 0 @NOT_NULL,
                    AffectsFinancial @BOOL default 0 @NOT_NULL,
                    AffectsAccounting @BOOL default 0 @NOT_NULL,
                    StockDirection int default 0 @NOT_NULL,
                    FinancialDirection int default 0 @NOT_NULL,
                    AccountingDirection int default 0 @NOT_NULL,
                    IsCancellation @BOOL default 0 @NOT_NULL,
                    CancellationTargetId @NVARCHAR(40) @NULL,
                    PrintTemplate @NVARCHAR(96) @NULL,
                    ReportName @NVARCHAR(96) @NULL,
                    DisplayOrder int default 0 @NOT_NULL,
                    Remarks @NBLOB_TEXT @NULL,
                    CONSTRAINT UQ_DocumentType_Code UNIQUE (Code),
                    CONSTRAINT UQ_DocumentType_Name UNIQUE (Name),
                    FOREIGN KEY (NumberSeriesId) REFERENCES %s(Id),
                    FOREIGN KEY (CancellationTargetId) REFERENCES DocumentType(Id)
                    )
                """.formatted(DbConfig.sysNumberSeriesTableName()));
        addTable(version, "StockReservation", """
                CREATE TABLE StockReservation (
                    Id @NVARCHAR(40) @NOT_NULL PRIMARY KEY,
                    ProductId @NVARCHAR(40) @NOT_NULL,
                    WarehouseId @NVARCHAR(40) @NOT_NULL,
                    ReservedQuantity @DECIMAL DEFAULT 0 @NOT_NULL,
                    ExecutedQuantity @DECIMAL DEFAULT 0 @NOT_NULL,
                    SourceModule @NVARCHAR(96) @NOT_NULL,
                    SourceTable @NVARCHAR(96) @NOT_NULL,
                    SourceId @NVARCHAR(40) @NOT_NULL,
                    SourceLineId @NVARCHAR(40) @NOT_NULL,
                    CreatedAt @DATE_TIME @NOT_NULL,
                    FOREIGN KEY (ProductId) REFERENCES Product(Id),
                    FOREIGN KEY (WarehouseId) REFERENCES Warehouse(Id),
                    CONSTRAINT UQ_StockReservation_SourceLine UNIQUE (SourceLineId)
                    )
                """);
        addTable(version, "Account", """
                CREATE TABLE Account (
                    Id @NVARCHAR(40) @NOT_NULL PRIMARY KEY,
                    Code @NVARCHAR(40) @NOT_NULL,
                    Name @NVARCHAR(96) @NOT_NULL,
                    ParentAccountId @NVARCHAR(40) @NULL,
                    AccountTypeId int @NOT_NULL,
                    NormalBalanceId int @NOT_NULL,
                    IsPosting @BOOL DEFAULT 1 @NOT_NULL,
                    IsActive @BOOL DEFAULT 1 @NOT_NULL,
                    Remarks @NBLOB_TEXT @NULL,
                    CONSTRAINT UQ_Account_Code UNIQUE (Code),
                    CONSTRAINT UQ_Account_Name UNIQUE (Name),
                    FOREIGN KEY (ParentAccountId) REFERENCES Account(Id)
                    )
                """);
        addTable(version, "Asset", """
                CREATE TABLE Asset (
                    Id @NVARCHAR(40) @NOT_NULL PRIMARY KEY,
                    Code @NVARCHAR(40) @NOT_NULL,
                    Name @NVARCHAR(96) @NOT_NULL,
                    AssetCategoryId @NVARCHAR(40) @NOT_NULL,
                    AssetLocationId @NVARCHAR(40) @NULL,
                    StatusId int DEFAULT 1 @NOT_NULL,
                    AcquisitionDate @DATE @NOT_NULL,
                    InServiceDate @DATE @NULL,
                    AcquisitionCost @DECIMAL @NOT_NULL,
                    DepreciationMethodId @NVARCHAR(40) @NOT_NULL,
                    UsefulLifeMonths int @NOT_NULL,
                    SalvageValue @DECIMAL DEFAULT 0 @NOT_NULL,
                    AccumulatedDepreciation @DECIMAL DEFAULT 0 @NOT_NULL,
                    BookValue @DECIMAL DEFAULT 0 @NOT_NULL,
                    SerialNumber @NVARCHAR(96) @NULL,
                    SupplierId @NVARCHAR(40) @NULL,
                    Remarks @NBLOB_TEXT @NULL,
                    CreatedAt @DATE_TIME @NOT_NULL,
                    CreatedBy @NVARCHAR(40) @NOT_NULL,
                    ModifiedAt @DATE_TIME @NULL,
                    ModifiedBy @NVARCHAR(40) @NULL,
                    CONSTRAINT UQ_Asset_Code UNIQUE (Code),
                    FOREIGN KEY (AssetCategoryId) REFERENCES AssetCategory(Id),
                    FOREIGN KEY (AssetLocationId) REFERENCES AssetLocation(Id),
                    FOREIGN KEY (DepreciationMethodId) REFERENCES AssetDepreciationMethod(Id),
                    FOREIGN KEY (SupplierId) REFERENCES ProductSupplier(Id),
                    FOREIGN KEY (CreatedBy) REFERENCES  %s(Id),
                    FOREIGN KEY (ModifiedBy) REFERENCES  %s(Id)
                    )
                """.formatted(DbConfig.sysAppUserTableName(), DbConfig.sysAppUserTableName()));
        addTable(version, "Trade", """
                CREATE TABLE Trade (
                    Id @NVARCHAR(40) @NOT_NULL primary key,
                    DocumentTypeId @NVARCHAR(40) @NOT_NULL,
                    Code @NVARCHAR(40) @NOT_NULL,
                    TradeTypeId int default 0 @NOT_NULL,
                    TradeStatusId int default 1 @NOT_NULL,
                    PersonId @NVARCHAR(40) @NOT_NULL,
                    WarehouseId @NVARCHAR(40) @NULL,
                    PriceListTypeId @NVARCHAR(40) @NULL,
                    CurrencyId @NVARCHAR(40) @NOT_NULL,
                    ExchangeRate @DECIMAL default 1 @NOT_NULL,
                    TradeDate @DATE @NOT_NULL,
                    PostingDate @DATE @NULL,
                    DeliveryDate @DATE @NULL,
                    DueDate @DATE @NULL,
                    TaxBusinessGroupId @NVARCHAR(40) @NULL,
                    OriginTaxJurisdictionId @NVARCHAR(40) @NULL,
                    DestinationTaxJurisdictionId @NVARCHAR(40) @NULL,
                    ExternalRef @NVARCHAR(96) @NULL,
                    SalesPersonId @NVARCHAR(40) @NULL,
                    ProjectId @NVARCHAR(40) @NULL,
                    CostCenterId @NVARCHAR(40) @NULL,
                    BranchId @NVARCHAR(40) @NULL,
                    PaymentMethodId @NVARCHAR(40) @NULL,
                    PaymentTermId @NVARCHAR(40) @NULL,
                    IsLocked @BOOL default 0 @NOT_NULL,
                    IsCancelled @BOOL default 0 @NOT_NULL,
                    BillingName @NVARCHAR(96) @NULL,
                    BillingAddressLine1 @NVARCHAR(128) @NULL,
                    BillingAddressLine2 @NVARCHAR(128) @NULL,
                    BillingCity @NVARCHAR(64) @NULL,
                    BillingRegion @NVARCHAR(64) @NULL,
                    BillingPostalCode @NVARCHAR(20) @NULL,
                    BillingCountryId @NVARCHAR(40) @NULL,
                    ShippingName @NVARCHAR(96) @NULL,
                    ShippingAddressLine1 @NVARCHAR(128) @NULL,
                    ShippingAddressLine2 @NVARCHAR(128) @NULL,
                    ShippingCity @NVARCHAR(64) @NULL,
                    ShippingRegion @NVARCHAR(64) @NULL,
                    ShippingPostalCode @NVARCHAR(20) @NULL,
                    ShippingCountryId @NVARCHAR(40) @NULL,
                    SourceId @NVARCHAR(40) @NULL,
                    CancelsTradeId @NVARCHAR(40) @NULL,
                    CancelledByTradeId @NVARCHAR(40) @NULL,
                    LinesAmount @DECIMAL default 0 @NOT_NULL,
                    DiscountPercent @DECIMAL default 0 @NOT_NULL,
                    DiscountAmount @DECIMAL default 0 @NOT_NULL,
                    DiscountReason @NVARCHAR(256) @NULL,
                    ChargesAmount @DECIMAL default 0 @NOT_NULL,
                    NetAmount @DECIMAL default 0 @NOT_NULL,
                    TaxAmount @DECIMAL default 0 @NOT_NULL,
                    TotalAmount @DECIMAL default 0 @NOT_NULL,
                    CreatedAt @DATE_TIME @NOT_NULL,
                    CreatedBy @NVARCHAR(40) @NOT_NULL,
                    ModifiedAt @DATE_TIME @NULL,
                    ModifiedBy @NVARCHAR(40) @NULL,
                    PostedAt @DATE_TIME @NULL,
                    PostedBy @NVARCHAR(40) @NULL,
                    CancelledAt @DATE_TIME @NULL,
                    CancelledBy @NVARCHAR(40) @NULL,
                    Remarks @NVARCHAR(512) @NULL,
                    Comments @NVARCHAR(512) @NULL,
                    CONSTRAINT UQ_Trade_DocumentType_Code UNIQUE (DocumentTypeId, Code),
                    FOREIGN KEY (DocumentTypeId) REFERENCES DocumentType(Id),
                    FOREIGN KEY (PersonId) REFERENCES Person(Id),
                    FOREIGN KEY (TaxBusinessGroupId) REFERENCES TaxBusinessGroup(Id),
                    FOREIGN KEY (OriginTaxJurisdictionId) REFERENCES TaxJurisdiction(Id),
                    FOREIGN KEY (DestinationTaxJurisdictionId) REFERENCES TaxJurisdiction(Id),
                    FOREIGN KEY (WarehouseId) REFERENCES Warehouse(Id),
                    FOREIGN KEY (SalesPersonId) REFERENCES Person(Id),
                    FOREIGN KEY (ProjectId) REFERENCES Project(Id),
                    FOREIGN KEY (CostCenterId) REFERENCES CostCenter(Id),
                    FOREIGN KEY (BranchId) REFERENCES CompanyBranch(Id),
                    FOREIGN KEY (PriceListTypeId) REFERENCES PriceListType(Id),
                    FOREIGN KEY (CurrencyId) REFERENCES Currency(Id),
                    FOREIGN KEY (PaymentMethodId) REFERENCES PaymentMethod(Id),
                    FOREIGN KEY (PaymentTermId) REFERENCES PaymentTerm(Id),
                    FOREIGN KEY (BillingCountryId) REFERENCES Country(Id),
                    FOREIGN KEY (ShippingCountryId) REFERENCES Country(Id),
                    FOREIGN KEY (SourceId) REFERENCES Trade(Id),
                    FOREIGN KEY (CancelsTradeId) REFERENCES Trade(Id),
                    FOREIGN KEY (CancelledByTradeId) REFERENCES Trade(Id),
                    FOREIGN KEY (CreatedBy) REFERENCES %s(Id),
                    FOREIGN KEY (ModifiedBy) REFERENCES %s(Id),
                    FOREIGN KEY (PostedBy) REFERENCES %s(Id),
                    FOREIGN KEY (CancelledBy) REFERENCES %s(Id)
                    )
                """.formatted(DbConfig.sysAppUserTableName(), DbConfig.sysAppUserTableName(), DbConfig.sysAppUserTableName(), DbConfig.sysAppUserTableName()));
        addTable(version, "StockTrade", """
                CREATE TABLE StockTrade (
                    Id @NVARCHAR(40) @NOT_NULL PRIMARY KEY,
                    DocumentTypeId @NVARCHAR(40) @NOT_NULL,
                    Code @NVARCHAR(40) @NOT_NULL,
                    TradeTypeId int default 0 @NOT_NULL,
                    OperationTypeId int default 1 @NOT_NULL,
                    StatusId int default 1 @NOT_NULL,
                    WarehouseId @NVARCHAR(40) @NOT_NULL,
                    ToWarehouseId @NVARCHAR(40) @NULL,
                    DocumentDate @DATE @NOT_NULL,
                    PostingDate @DATE @NULL,
                    IsLocked @BOOL DEFAULT 0 @NOT_NULL,
                    IsCancelled @BOOL DEFAULT 0 @NOT_NULL,
                    TotalCostAmount @DECIMAL DEFAULT 0 @NOT_NULL,
                    Remarks @NVARCHAR(512) @NULL,
                    CancelsStockTradeId @NVARCHAR(40) @NULL,
                    CancelledByStockTradeId @NVARCHAR(40) @NULL,
                    CreatedAt @DATE_TIME @NOT_NULL,
                    CreatedBy @NVARCHAR(40) @NOT_NULL,
                    ModifiedAt @DATE_TIME @NULL,
                    ModifiedBy @NVARCHAR(40) @NULL,
                    PostedAt @DATE_TIME @NULL,
                    PostedBy @NVARCHAR(40) @NULL,
                    CancelledAt @DATE_TIME @NULL,
                    CancelledBy @NVARCHAR(40) @NULL,
                    CONSTRAINT UQ_StockTrade_DocumentType_Code UNIQUE (DocumentTypeId, Code),
                    FOREIGN KEY (DocumentTypeId) REFERENCES DocumentType(Id),
                    FOREIGN KEY (WarehouseId) REFERENCES Warehouse(Id),
                    FOREIGN KEY (ToWarehouseId) REFERENCES Warehouse(Id),
                    FOREIGN KEY (CancelsStockTradeId) REFERENCES StockTrade(Id),
                    FOREIGN KEY (CancelledByStockTradeId) REFERENCES StockTrade(Id),
                    FOREIGN KEY (CreatedBy) REFERENCES  %s(Id),
                    FOREIGN KEY (ModifiedBy) REFERENCES  %s(Id),
                    FOREIGN KEY (PostedBy) REFERENCES  %s(Id),
                    FOREIGN KEY (CancelledBy) REFERENCES  %s(Id)
                    )
                """.formatted(DbConfig.sysAppUserTableName(), DbConfig.sysAppUserTableName(), DbConfig.sysAppUserTableName(), DbConfig.sysAppUserTableName()));
        addTable(version, "StockMovement", """
                CREATE TABLE StockMovement (
                    Id @NVARCHAR(40) @NOT_NULL PRIMARY KEY,
                    TradeTypeId int default 0 @NOT_NULL,
                    ProductId @NVARCHAR(40) @NOT_NULL,
                    WarehouseId @NVARCHAR(40) @NOT_NULL,
                    MovementDate @DATE @NOT_NULL,
                    Direction int @NOT_NULL,
                    Quantity @DECIMAL DEFAULT 0 @NOT_NULL,
                    PrimaryQuantity @DECIMAL DEFAULT 0 @NOT_NULL,
                    UnitOfMeasureId @NVARCHAR(40) @NOT_NULL,
                    UnitOfMeasureName @NVARCHAR(40) @NOT_NULL,
                    UnitRatio @DECIMAL DEFAULT 1 @NOT_NULL,
                    UnitCost @DECIMAL DEFAULT 0 @NOT_NULL,
                    CostAmount @DECIMAL DEFAULT 0 @NOT_NULL,
                    SourceModule @NVARCHAR(64) @NOT_NULL,
                    SourceTable @NVARCHAR(64) @NOT_NULL,
                    SourceId @NVARCHAR(40) @NOT_NULL,
                    DocumentTypeId @NVARCHAR(40) @NOT_NULL,
                    DocumentCode @NVARCHAR(40) @NOT_NULL,
                    DocumentDate @DATE @NOT_NULL,
                    CreatedAt @DATE_TIME @NOT_NULL,
                    CreatedBy @NVARCHAR(40) @NOT_NULL,
                    CONSTRAINT CHK_StockMovement_Direction CHECK (Direction IN (1, -1)),
                    CONSTRAINT CHK_StockMovement_Quantity CHECK (Quantity >= 0),
                    CONSTRAINT CHK_StockMovement_PrimaryQuantity CHECK (PrimaryQuantity >= 0),
                    FOREIGN KEY (ProductId) REFERENCES Product(Id),
                    FOREIGN KEY (WarehouseId) REFERENCES Warehouse(Id),
                    FOREIGN KEY (UnitOfMeasureId) REFERENCES UnitOfMeasure(Id),
                    FOREIGN KEY (DocumentTypeId) REFERENCES DocumentType(Id),
                    FOREIGN KEY (CreatedBy) REFERENCES  %s(Id)
                    )
                """.formatted(DbConfig.sysAppUserTableName()));
        addTable(version, "StockCount", """
                CREATE TABLE StockCount (
                    Id @NVARCHAR(40) @NOT_NULL PRIMARY KEY,
                    DocumentTypeId @NVARCHAR(40) @NOT_NULL,
                    Code @NVARCHAR(40) @NOT_NULL,
                    TradeTypeId int default 0 @NOT_NULL,
                    StatusId int DEFAULT 1 @NOT_NULL,
                    WarehouseId @NVARCHAR(40) @NOT_NULL,
                    CountDate @DATE @NOT_NULL,
                    Remarks @NBLOB_TEXT @NULL,
                    CancelledDocumentId @NVARCHAR(40) @NULL,
                    CancellationDocumentId @NVARCHAR(40) @NULL,
                    CreatedAt @DATE_TIME @NOT_NULL,
                    CreatedBy @NVARCHAR(40) @NOT_NULL,
                    ModifiedAt @DATE_TIME @NULL,
                    ModifiedBy @NVARCHAR(40) @NULL,
                    FOREIGN KEY (DocumentTypeId) REFERENCES DocumentType(Id),
                    FOREIGN KEY (WarehouseId) REFERENCES Warehouse(Id),
                    FOREIGN KEY (CancelledDocumentId) REFERENCES StockCount(Id),
                    FOREIGN KEY (CancellationDocumentId) REFERENCES StockCount(Id),
                    FOREIGN KEY (CreatedBy) REFERENCES  %s(Id),
                    FOREIGN KEY (ModifiedBy) REFERENCES  %s(Id)
                    )
                """.formatted(DbConfig.sysAppUserTableName(), DbConfig.sysAppUserTableName()));
        addTable(version, "FinanceMovement", """
                CREATE TABLE FinanceMovement (
                    Id @NVARCHAR(40) @NOT_NULL PRIMARY KEY,
                    TradeTypeId int default 0 @NOT_NULL,
                    DocumentTypeId @NVARCHAR(40) @NOT_NULL,
                    DocumentCode @NVARCHAR(40) @NOT_NULL,
                    PersonId @NVARCHAR(40) @NULL,
                    CashAccountId @NVARCHAR(40) @NULL,
                    CompanyBankAccountId @NVARCHAR(40) @NULL,
                    CurrencyId @NVARCHAR(40) @NOT_NULL,
                    ExchangeRate @DECIMAL DEFAULT 1 @NOT_NULL,
                    MovementDate @DATE @NOT_NULL,
                    DocumentDate @DATE @NOT_NULL,
                    Direction int @NOT_NULL,
                    Amount @DECIMAL DEFAULT 0 @NOT_NULL,
                    SourceModule @NVARCHAR(64) @NOT_NULL,
                    SourceTable @NVARCHAR(64) @NOT_NULL,
                    SourceId @NVARCHAR(40) @NOT_NULL,
                    CancelledMovementId @NVARCHAR(40) @NULL,
                    CancellationMovementId @NVARCHAR(40) @NULL,
                    Remarks @NVARCHAR(512) @NULL,
                    CreatedAt @DATE_TIME @NOT_NULL,
                    CreatedBy @NVARCHAR(40) @NOT_NULL,
                    CONSTRAINT CHK_FinanceMovement_Direction CHECK (Direction IN (1, -1)),
                    CONSTRAINT CHK_FinanceMovement_Amount CHECK (Amount >= 0),
                    CONSTRAINT CHK_FinanceMovement_Owner CHECK (
                        (PersonId IS NOT NULL AND CashAccountId IS NULL AND CompanyBankAccountId IS NULL)
                        OR (PersonId IS NULL AND CashAccountId IS NOT NULL AND CompanyBankAccountId IS NULL)
                        OR (PersonId IS NULL AND CashAccountId IS NULL AND CompanyBankAccountId IS NOT NULL)
                    ),
                    FOREIGN KEY (PersonId) REFERENCES Person(Id),
                    FOREIGN KEY (CashAccountId) REFERENCES CashAccount(Id),
                    FOREIGN KEY (CompanyBankAccountId) REFERENCES CompanyBankAccount(Id),
                    FOREIGN KEY (CurrencyId) REFERENCES Currency(Id),
                    FOREIGN KEY (DocumentTypeId) REFERENCES DocumentType(Id),
                    FOREIGN KEY (CancelledMovementId) REFERENCES FinanceMovement(Id),
                    FOREIGN KEY (CancellationMovementId) REFERENCES FinanceMovement(Id),
                    FOREIGN KEY (CreatedBy) REFERENCES  %s(Id)
                    )
                """.formatted(DbConfig.sysAppUserTableName()));
        addTable(version, "Payment", """
                CREATE TABLE Payment (
                    Id @NVARCHAR(40) @NOT_NULL PRIMARY KEY,
                    DocumentTypeId @NVARCHAR(40) @NOT_NULL,
                    Code @NVARCHAR(40) @NOT_NULL,
                    TradeTypeId int DEFAULT 4 @NOT_NULL,
                    PartnerTradeTypeId int DEFAULT 0 @NOT_NULL,
                    StatusId int DEFAULT 1 @NOT_NULL,
                    PersonId @NVARCHAR(40) @NOT_NULL,
                    PaymentMethodId @NVARCHAR(40) @NULL,
                    CashAccountId @NVARCHAR(40) @NULL,
                    CompanyBankAccountId @NVARCHAR(40) @NULL,
                    CurrencyId @NVARCHAR(40) @NOT_NULL,
                    ExchangeRate @DECIMAL DEFAULT 1 @NOT_NULL,
                    PaymentDate @DATE @NOT_NULL,
                    PostingDate @DATE @NULL,
                    Amount @DECIMAL DEFAULT 0 @NOT_NULL,
                    IsLocked @BOOL DEFAULT 0 @NOT_NULL,
                    IsCancelled @BOOL DEFAULT 0 @NOT_NULL,
                    SettledAmount @DECIMAL DEFAULT 0 @NOT_NULL,
                    UnappliedAmount @DECIMAL DEFAULT 0 @NOT_NULL,
                    ExternalRef @NVARCHAR(96) @NULL,
                    Remarks @NBLOB_TEXT @NULL,
                    CancelledPaymentId @NVARCHAR(40) @NULL,
                    CancellationPaymentId @NVARCHAR(40) @NULL,
                    CreatedAt @DATE_TIME @NOT_NULL,
                    CreatedBy @NVARCHAR(40) @NOT_NULL,
                    ModifiedAt @DATE_TIME @NULL,
                    ModifiedBy @NVARCHAR(40) @NULL,
                    PostedAt @DATE_TIME @NULL,
                    PostedBy @NVARCHAR(40) @NULL,
                    CancelledAt @DATE_TIME @NULL,
                    CancelledBy @NVARCHAR(40) @NULL,
                    CONSTRAINT UQ_Payment_Code UNIQUE (Code),
                    CONSTRAINT CHK_Payment_Amount CHECK (Amount >= 0),
                    CONSTRAINT CHK_Payment_Totals CHECK (Amount = SettledAmount + UnappliedAmount),
                    CONSTRAINT CHK_Payment_Account CHECK (
                        (CashAccountId IS NOT NULL AND CompanyBankAccountId IS NULL)
                        OR (CashAccountId IS NULL AND CompanyBankAccountId IS NOT NULL)
                    ),
                    FOREIGN KEY (DocumentTypeId) REFERENCES DocumentType(Id),
                    FOREIGN KEY (PersonId) REFERENCES Person(Id),
                    FOREIGN KEY (PaymentMethodId) REFERENCES PaymentMethod(Id),
                    FOREIGN KEY (CashAccountId) REFERENCES CashAccount(Id),
                    FOREIGN KEY (CompanyBankAccountId) REFERENCES CompanyBankAccount(Id),
                    FOREIGN KEY (CurrencyId) REFERENCES Currency(Id),
                    FOREIGN KEY (CancelledPaymentId) REFERENCES Payment(Id),
                    FOREIGN KEY (CancellationPaymentId) REFERENCES Payment(Id),
                    FOREIGN KEY (CreatedBy) REFERENCES  %s(Id),
                    FOREIGN KEY (ModifiedBy) REFERENCES  %s(Id),
                    FOREIGN KEY (PostedBy) REFERENCES  %s(Id),
                    FOREIGN KEY (CancelledBy) REFERENCES  %s(Id)
                    )
                """.formatted(DbConfig.sysAppUserTableName(), DbConfig.sysAppUserTableName(), DbConfig.sysAppUserTableName(), DbConfig.sysAppUserTableName()));
        addTable(version, "JournalEntry", """
                CREATE TABLE JournalEntry (
                    Id @NVARCHAR(40) @NOT_NULL PRIMARY KEY,
                    Code @NVARCHAR(40) @NOT_NULL,
                    DocumentTypeId @NVARCHAR(40) @NULL,
                    TradeTypeId int default 0 @NOT_NULL,
                    StatusId int DEFAULT 1 @NOT_NULL,
                    EntryDate @DATE @NOT_NULL,
                    DocumentDate @DATE @NULL,
                    IsLocked @BOOL DEFAULT 0 @NOT_NULL,
                    IsCancelled @BOOL DEFAULT 0 @NOT_NULL,
                    TotalDebit @DECIMAL DEFAULT 0 @NOT_NULL,
                    TotalCredit @DECIMAL DEFAULT 0 @NOT_NULL,
                    SourceModule @NVARCHAR(64) @NULL,
                    SourceTable @NVARCHAR(64) @NULL,
                    SourceId @NVARCHAR(40) @NULL,
                    DocumentCode @NVARCHAR(40) @NULL,
                    Remarks @NBLOB_TEXT @NULL,
                    CancelledDocumentId @NVARCHAR(40) @NULL,
                    CancellationDocumentId @NVARCHAR(40) @NULL,
                    CreatedAt @DATE_TIME @NOT_NULL,
                    CreatedBy @NVARCHAR(40) @NOT_NULL,
                    ModifiedAt @DATE_TIME @NULL,
                    ModifiedBy @NVARCHAR(40) @NULL,
                    PostedAt @DATE_TIME @NULL,
                    PostedBy @NVARCHAR(40) @NULL,
                    CancelledAt @DATE_TIME @NULL,
                    CancelledBy @NVARCHAR(40) @NULL,
                    CONSTRAINT UQ_JournalEntry_Code UNIQUE (Code),
                    CONSTRAINT CHK_JournalEntry_Totals CHECK (TotalDebit = TotalCredit),
                    FOREIGN KEY (DocumentTypeId) REFERENCES DocumentType(Id),
                    FOREIGN KEY (CancelledDocumentId) REFERENCES JournalEntry(Id),
                    FOREIGN KEY (CancellationDocumentId) REFERENCES JournalEntry(Id),
                    FOREIGN KEY (CreatedBy) REFERENCES  %s(Id),
                    FOREIGN KEY (ModifiedBy) REFERENCES  %s(Id),
                    FOREIGN KEY (PostedBy) REFERENCES  %s(Id),
                    FOREIGN KEY (CancelledBy) REFERENCES  %s(Id)
                    )
                """.formatted(DbConfig.sysAppUserTableName(), DbConfig.sysAppUserTableName(), DbConfig.sysAppUserTableName(), DbConfig.sysAppUserTableName()));
        addTable(version, "TradeTax", """
                CREATE TABLE TradeTax (
                    Id @NVARCHAR(40) @NOT_NULL primary key,
                    TradeId @NVARCHAR(40) @NOT_NULL,
                    TaxRuleId @NVARCHAR(40) @NOT_NULL,
                    TaxRateId @NVARCHAR(40) @NOT_NULL,
                    TaxRatePercent @DECIMAL_(9,4) default 0 @NOT_NULL,
                    TaxableAmount @DECIMAL default 0 @NOT_NULL,
                    TaxAmount @DECIMAL default 0 @NOT_NULL,
                    TotalAmount @DECIMAL default 0 @NOT_NULL,
                    CONSTRAINT UQ_TradeTax_Trade_TaxRule UNIQUE (TradeId, TaxRuleId),
                    FOREIGN KEY (TradeId) REFERENCES Trade(Id),
                    FOREIGN KEY (TaxRuleId) REFERENCES TaxRule(Id),
                    FOREIGN KEY (TaxRateId) REFERENCES TaxRate(Id)
                    )
                """);
        addTable(version, "TradeLine", """
                CREATE TABLE TradeLine (
                    Id @NVARCHAR(40) @NOT_NULL primary key,
                    TradeId @NVARCHAR(40) @NOT_NULL,
                    DisplayOrder int @NOT_NULL,
                    LineTypeId int default 1 @NOT_NULL,
                    ProductId @NVARCHAR(40) @NULL,
                    ProductCode @NVARCHAR(40) @NULL,
                    ProductName @NVARCHAR(128) @NULL,
                    TaxProductGroupId @NVARCHAR(40) @NULL,
                    Description @NVARCHAR(256) @NULL,
                    WarehouseId @NVARCHAR(40) @NULL,
                    UnitOfMeasureId @NVARCHAR(40) @NULL,
                    UnitOfMeasureName @NVARCHAR(40) @NULL,
                    UnitRatio @DECIMAL default 1 @NOT_NULL,
                    Quantity @DECIMAL default 0 @NOT_NULL,
                    PrimaryUnitQuantity @DECIMAL default 0 @NOT_NULL,
                    ReservedQuantity @DECIMAL default 0 @NOT_NULL,
                    ExecutedQuantity @DECIMAL default 0 @NOT_NULL,
                    InvoicedQuantity @DECIMAL default 0 @NOT_NULL,
                    ReturnedQuantity @DECIMAL default 0 @NOT_NULL,
                    CreditedQuantity @DECIMAL default 0 @NOT_NULL,
                    TaxPercent @DECIMAL_(9,4) default 0 @NOT_NULL,
                    IsTaxExempt @BOOL default 0 @NOT_NULL,
                    IsReverseCharge @BOOL default 0 @NOT_NULL,
                    UnitPrice @DECIMAL default 0 @NOT_NULL,
                    GrossAmount @DECIMAL default 0 @NOT_NULL,
                    DiscountPercent @DECIMAL default 0 @NOT_NULL,
                    DiscountAmount @DECIMAL default 0 @NOT_NULL,
                    NetUnitPrice @DECIMAL default 0 @NOT_NULL,
                    NetAmount @DECIMAL default 0 @NOT_NULL,
                    DocumentDiscountAmount @DECIMAL default 0 @NOT_NULL,
                    TaxAmount @DECIMAL default 0 @NOT_NULL,
                    TotalAmount @DECIMAL default 0 @NOT_NULL,
                    SourceTradeLineId @NVARCHAR(40) @NULL,
                    FOREIGN KEY (TradeId) REFERENCES Trade(Id),
                    FOREIGN KEY (ProductId) REFERENCES Product(Id),
                    FOREIGN KEY (TaxProductGroupId) REFERENCES TaxProductGroup(Id),
                    FOREIGN KEY (WarehouseId) REFERENCES Warehouse(Id),
                    FOREIGN KEY (UnitOfMeasureId) REFERENCES UnitOfMeasure(Id),
                    FOREIGN KEY (SourceTradeLineId) REFERENCES TradeLine(Id)
                    )
                """);
        addTable(version, "StockBalance", """
                CREATE TABLE StockBalance (
                    Id @NVARCHAR(40) @NOT_NULL PRIMARY KEY,
                    ProductId @NVARCHAR(40) @NOT_NULL,
                    WarehouseId @NVARCHAR(40) @NOT_NULL,
                    PrimaryQuantity @DECIMAL DEFAULT 0 @NOT_NULL,
                    TotalCostAmount @DECIMAL DEFAULT 0 @NOT_NULL,
                    AverageUnitCost @DECIMAL DEFAULT 0 @NOT_NULL,
                    LastMovementDate @DATE @NULL,
                    LastMovementId @NVARCHAR(40) @NULL,
                    CONSTRAINT UQ_StockBalance_Product_Warehouse UNIQUE (ProductId, WarehouseId),
                    FOREIGN KEY (ProductId) REFERENCES Product(Id),
                    FOREIGN KEY (WarehouseId) REFERENCES Warehouse(Id),
                    FOREIGN KEY (LastMovementId) REFERENCES StockMovement(Id)
                    )
                """);
        addTable(version, "StockCountLine", """
                CREATE TABLE StockCountLine (
                    Id @NVARCHAR(40) @NOT_NULL PRIMARY KEY,
                    StockCountId @NVARCHAR(40) @NOT_NULL,
                    DisplayOrder int @NOT_NULL,
                    ProductId @NVARCHAR(40) @NOT_NULL,
                    ProductCode @NVARCHAR(40) @NOT_NULL,
                    ProductName @NVARCHAR(96) @NOT_NULL,
                    UnitOfMeasureId @NVARCHAR(40) @NOT_NULL,
                    SystemQuantity @DECIMAL DEFAULT 0 @NOT_NULL,
                    CountedQuantity @DECIMAL DEFAULT 0 @NOT_NULL,
                    DifferenceQuantity @DECIMAL DEFAULT 0 @NOT_NULL,
                    UnitCost @DECIMAL DEFAULT 0 @NOT_NULL,
                    DifferenceCostAmount @DECIMAL DEFAULT 0 @NOT_NULL,
                    Remarks @NVARCHAR(512) @NULL,
                    FOREIGN KEY (StockCountId) REFERENCES StockCount(Id),
                    FOREIGN KEY (ProductId) REFERENCES Product(Id),
                    FOREIGN KEY (UnitOfMeasureId) REFERENCES UnitOfMeasure(Id)
                    )
                """);
        addTable(version, "FinanceBalance", """
                CREATE TABLE FinanceBalance (
                    Id @NVARCHAR(40) @NOT_NULL PRIMARY KEY,
                    TradeTypeId int default 0 @NOT_NULL,
                    CurrencyId @NVARCHAR(40) @NOT_NULL,
                    PersonId @NVARCHAR(40) @NULL,
                    CashAccountId @NVARCHAR(40) @NULL,
                    CompanyBankAccountId @NVARCHAR(40) @NULL,
                    Balance @DECIMAL DEFAULT 0 @NOT_NULL,
                    LastMovementDate @DATE @NULL,
                    LastMovementId @NVARCHAR(40) @NULL,
                    CONSTRAINT CHK_FinanceBalance_Owner CHECK (
                        (PersonId IS NOT NULL AND CashAccountId IS NULL AND CompanyBankAccountId IS NULL)
                        OR (PersonId IS NULL AND CashAccountId IS NOT NULL AND CompanyBankAccountId IS NULL)
                        OR (PersonId IS NULL AND CashAccountId IS NULL AND CompanyBankAccountId IS NOT NULL)
                    ),
                    FOREIGN KEY (CurrencyId) REFERENCES Currency(Id),
                    FOREIGN KEY (PersonId) REFERENCES Person(Id),
                    FOREIGN KEY (CashAccountId) REFERENCES CashAccount(Id),
                    FOREIGN KEY (CompanyBankAccountId) REFERENCES CompanyBankAccount(Id),
                    FOREIGN KEY (LastMovementId) REFERENCES FinanceMovement(Id)
                    )
                """);
        addTable(version, "PaymentSettlement", """
                CREATE TABLE PaymentSettlement (
                    Id @NVARCHAR(40) @NOT_NULL PRIMARY KEY,
                    PaymentId @NVARCHAR(40) @NOT_NULL,
                    DisplayOrder int DEFAULT 0 @NOT_NULL,
                    FinanceMovementId @NVARCHAR(40) @NOT_NULL,
                    Amount @DECIMAL DEFAULT 0 @NOT_NULL,
                    Remarks @NVARCHAR(512) @NULL,
                    CONSTRAINT UQ_PaymentSettlement_Payment_Movement UNIQUE (PaymentId, FinanceMovementId),
                    CONSTRAINT CHK_PaymentSettlement_Amount CHECK (Amount > 0),
                    FOREIGN KEY (PaymentId) REFERENCES Payment(Id),
                    FOREIGN KEY (FinanceMovementId) REFERENCES FinanceMovement(Id)
                    )
                """);
        addTable(version, "JournalEntryLine", """
                CREATE TABLE JournalEntryLine (
                    Id @NVARCHAR(40) @NOT_NULL PRIMARY KEY,
                    JournalEntryId @NVARCHAR(40) @NOT_NULL,
                    DisplayOrder int @NOT_NULL,
                    AccountId @NVARCHAR(40) @NOT_NULL,
                    DebitAmount @DECIMAL DEFAULT 0 @NOT_NULL,
                    CreditAmount @DECIMAL DEFAULT 0 @NOT_NULL,
                    CurrencyId @NVARCHAR(40) @NULL,
                    ExchangeRate @DECIMAL DEFAULT 1 @NOT_NULL,
                    ReferenceNo @NVARCHAR(40) @NULL,
                    Remarks @NVARCHAR(512) @NULL,
                    SourceModule @NVARCHAR(64) @NULL,
                    SourceTable @NVARCHAR(64) @NULL,
                    SourceId @NVARCHAR(40) @NULL,
                    CONSTRAINT CHK_JournalEntryLine_DebitAmount CHECK (DebitAmount >= 0),
                    CONSTRAINT CHK_JournalEntryLine_CreditAmount CHECK (CreditAmount >= 0),
                    FOREIGN KEY (JournalEntryId) REFERENCES JournalEntry(Id),
                    FOREIGN KEY (AccountId) REFERENCES Account(Id),
                    FOREIGN KEY (CurrencyId) REFERENCES Currency(Id)
                    )
                """);
        addTable(version, "AssetDepreciationLine", """
                CREATE TABLE AssetDepreciationLine (
                   Id @NVARCHAR(40) @NOT_NULL PRIMARY KEY,
                    AssetId @NVARCHAR(40) @NOT_NULL,
                    DepreciationDate @DATE @NOT_NULL,
                    DepreciationAmount @DECIMAL DEFAULT 0 @NOT_NULL,
                    AccumulatedDepreciation @DECIMAL DEFAULT 0 @NOT_NULL,
                    BookValueAfter @DECIMAL DEFAULT 0 @NOT_NULL,
                    JournalEntryId @NVARCHAR(40) @NULL,
                    Remarks @NVARCHAR(512) @NULL,
                    CreatedAt @DATE_TIME @NOT_NULL,
                    CreatedBy @NVARCHAR(40) @NOT_NULL,
                    FOREIGN KEY (AssetId) REFERENCES Asset(Id),
                    FOREIGN KEY (JournalEntryId) REFERENCES JournalEntry(Id),
                    FOREIGN KEY (CreatedBy) REFERENCES  %s(Id)
                    )
                """.formatted(DbConfig.sysAppUserTableName()));
        addTable(version, "TradeLineTax", """
                CREATE TABLE TradeLineTax (
                    Id @NVARCHAR(40) @NOT_NULL primary key,
                    TradeLineId @NVARCHAR(40) @NOT_NULL,
                    TaxRuleId @NVARCHAR(40) @NOT_NULL,
                    TaxRateId @NVARCHAR(40) @NOT_NULL,
                    TaxJurisdictionId @NVARCHAR(40) @NOT_NULL,
                    TaxClauseId @NVARCHAR(40) @NULL,
                    SequenceNo int default 0 @NOT_NULL,
                    TaxCalculationTypeId int default 1 @NOT_NULL,
                    TaxRatePercent @DECIMAL_(9,4) default 0 @NOT_NULL,
                    TaxableAmount @DECIMAL default 0 @NOT_NULL,
                    TaxAmount @DECIMAL default 0 @NOT_NULL,
                    IsExempt @BOOL default 0 @NOT_NULL,
                    IsReverseCharge @BOOL default 0 @NOT_NULL,
                    TaxClauseText @NVARCHAR(512) @NULL,
                    CONSTRAINT UQ_TradeLineTax_TradeLine_TaxRule UNIQUE (TradeLineId, TaxRuleId),
                    FOREIGN KEY (TradeLineId) REFERENCES TradeLine(Id),
                    FOREIGN KEY (TaxRuleId) REFERENCES TaxRule(Id),
                    FOREIGN KEY (TaxRateId) REFERENCES TaxRate(Id),
                    FOREIGN KEY (TaxJurisdictionId) REFERENCES TaxJurisdiction(Id),
                    FOREIGN KEY (TaxClauseId) REFERENCES TaxClause(Id)
                    )
                """);
        addTable(version, "StockTradeLine", """
                CREATE TABLE StockTradeLine (
                    Id @NVARCHAR(40) @NOT_NULL PRIMARY KEY,
                    StockTradeId @NVARCHAR(40) @NOT_NULL,
                    DisplayOrder int @NOT_NULL,
                    ProductId @NVARCHAR(40) @NOT_NULL,
                    ProductCode @NVARCHAR(40) @NOT_NULL,
                    ProductName @NVARCHAR(128) @NOT_NULL,
                    WarehouseId @NVARCHAR(40) @NULL,
                    UnitOfMeasureId @NVARCHAR(40) @NOT_NULL,
                    UnitOfMeasureName @NVARCHAR(40) @NOT_NULL,
                    UnitRatio @DECIMAL DEFAULT 1 @NOT_NULL,
                    Quantity @DECIMAL DEFAULT 0 @NOT_NULL,
                    PrimaryQuantity @DECIMAL DEFAULT 0 @NOT_NULL,
                    UnitCost @DECIMAL DEFAULT 0 @NOT_NULL,
                    CostAmount @DECIMAL DEFAULT 0 @NOT_NULL,
                    SourceTradeLineId @NVARCHAR(40) @NULL,
                    SourceStockTradeLineId @NVARCHAR(40) @NULL,
                    Remarks @NVARCHAR(512) @NULL,
                    FOREIGN KEY (StockTradeId) REFERENCES StockTrade(Id),
                    FOREIGN KEY (ProductId) REFERENCES Product(Id),
                    FOREIGN KEY (WarehouseId) REFERENCES Warehouse(Id),
                    FOREIGN KEY (UnitOfMeasureId) REFERENCES UnitOfMeasure(Id),
                    FOREIGN KEY (SourceTradeLineId) REFERENCES TradeLine(Id),
                    FOREIGN KEY (SourceStockTradeLineId) REFERENCES StockTradeLine(Id)
                    )
                """);
    }

    //  ● Initial data
    /** Keeps the original series patterns and starting numbers. */
    private static void registerNumberSeries(SchemaVersion version) {
        String table = DbConfig.sysNumberSeriesTableName();
        DataTableDef.validateIdentifier(table);
        addSeries(version, table, UUID.randomUUID(), "Asset", "Asset", "AST-{XXXXXX}", 1);
        addSeries(version, table, UUID.randomUUID(), "CustomerReceipt", "CustomerReceipt", "CREC-{YYYY}-{XXXXXX}", 1);
        addSeries(version, table, UUID.randomUUID(), "CustomerReceiptCancellation", "CustomerReceiptCancellation", "CREC-CANCEL-{YYYY}-{XXXXXX}", 1);
        addSeries(version, table, UUID.randomUUID(), "DRAFT-CustomerReceipt", "DRAFT-CustomerReceipt", "DRAFT-CREC-{YYYY}-{XXXXXX}", 1);
        addSeries(version, table, UUID.randomUUID(), "DRAFT-CustomerReceiptCancellation", "DRAFT-CustomerReceiptCancellation", "DRAFT-CREC-CANCEL-{YYYY}-{XXXXXX}", 1);
        addSeries(version, table, UUID.randomUUID(), "DRAFT-JournalEntry", "DRAFT-JournalEntry", "DRAFT-JE-{YYYY}-{XXXXXX}", 1);
        addSeries(version, table, UUID.randomUUID(), "DRAFT-PurchaseCancellation", "DRAFT-PurchaseCancellation", "DRAFT-PCAN-{YYYY}-{XXXXXX}", 1);
        addSeries(version, table, UUID.randomUUID(), "DRAFT-PurchaseCreditNote", "DRAFT-PurchaseCreditNote", "DRAFT-PCN-{YYYY}-{XXXXXX}", 1);
        addSeries(version, table, UUID.randomUUID(), "DRAFT-PurchaseDeliveryNote", "DRAFT-PurchaseDeliveryNote", "DRAFT-PDN-{YYYY}-{XXXXXX}", 1);
        addSeries(version, table, UUID.randomUUID(), "DRAFT-PurchaseInvoice", "DRAFT-PurchaseInvoice", "DRAFT-PINV-{YYYY}-{XXXXXX}", 1);
        addSeries(version, table, UUID.randomUUID(), "DRAFT-PurchaseOrder", "DRAFT-PurchaseOrder", "DRAFT-PO-{YYYY}-{XXXXXX}", 1);
        addSeries(version, table, UUID.randomUUID(), "DRAFT-PurchaseReturn", "DRAFT-PurchaseReturn", "DRAFT-PRET-{YYYY}-{XXXXXX}", 1);
        addSeries(version, table, UUID.randomUUID(), "DRAFT-SalesCancellation", "DRAFT-SalesCancellation", "DRAFT-SCAN-{YYYY}-{XXXXXX}", 1);
        addSeries(version, table, UUID.randomUUID(), "DRAFT-SalesCreditNote", "DRAFT-SalesCreditNote", "DRAFT-SCN-{YYYY}-{XXXXXX}", 1);
        addSeries(version, table, UUID.randomUUID(), "DRAFT-SalesDeliveryNote", "DRAFT-SalesDeliveryNote", "DRAFT-SDN-{YYYY}-{XXXXXX}", 1);
        addSeries(version, table, UUID.randomUUID(), "DRAFT-SalesInvoice", "DRAFT-SalesInvoice", "DRAFT-SINV-{YYYY}-{XXXXXX}", 1);
        addSeries(version, table, salesOrderDraftSeriesId, "DRAFT-SalesOrder", "DRAFT-SalesOrder", "DRAFT-SO-{YYYY}-{XXXXXX}", 1);
        addSeries(version, table, UUID.randomUUID(), "DRAFT-SalesReturn", "DRAFT-SalesReturn", "DRAFT-SRET-{YYYY}-{XXXXXX}", 1);
        addSeries(version, table, UUID.randomUUID(), "DRAFT-StockCount", "DRAFT-StockCount", "DRAFT-SC-{YYYY}-{XXXXXX}", 1);
        addSeries(version, table, UUID.randomUUID(), "DRAFT-StockTrade", "DRAFT-StockTrade", "DRAFT-STK-{YYYY}-{XXXXXX}", 1);
        addSeries(version, table, UUID.randomUUID(), "DRAFT-SupplierPayment", "DRAFT-SupplierPayment", "DRAFT-SPAY-{YYYY}-{XXXXXX}", 1);
        addSeries(version, table, UUID.randomUUID(), "DRAFT-SupplierPaymentCancellation", "DRAFT-SupplierPaymentCancellation", "DRAFT-SPAY-CANCEL-{YYYY}-{XXXXXX}", 1);
        addSeries(version, table, UUID.randomUUID(), "JournalEntry", "JournalEntry", "JE-{YYYY}-{XXXXXX}", 1);
        addSeries(version, table, UUID.randomUUID(), "PurchaseCancellation", "PurchaseCancellation", "PCAN-{YYYY}-{XXXXXX}", 1);
        addSeries(version, table, UUID.randomUUID(), "PurchaseCreditNote", "PurchaseCreditNote", "PCN-{YYYY}-{XXXXXX}", 1);
        addSeries(version, table, UUID.randomUUID(), "PurchaseDeliveryNote", "PurchaseDeliveryNote", "PDN-{YYYY}-{XXXXXX}", 1);
        addSeries(version, table, UUID.randomUUID(), "PurchaseInvoice", "PurchaseInvoice", "PINV-{YYYY}-{XXXXXX}", 1);
        addSeries(version, table, UUID.randomUUID(), "PurchaseOrder", "PurchaseOrder", "PO-{YYYY}-{XXXXXX}", 1);
        addSeries(version, table, UUID.randomUUID(), "PurchaseReturn", "PurchaseReturn", "PRET-{YYYY}-{XXXXXX}", 1);
        addSeries(version, table, UUID.randomUUID(), "SalesCancellation", "SalesCancellation", "SCAN-{YYYY}-{XXXXXX}", 1);
        addSeries(version, table, UUID.randomUUID(), "SalesCreditNote", "SalesCreditNote", "SCN-{YYYY}-{XXXXXX}", 1);
        addSeries(version, table, UUID.randomUUID(), "SalesDeliveryNote", "SalesDeliveryNote", "SDN-{YYYY}-{XXXXXX}", 1);
        addSeries(version, table, UUID.randomUUID(), "SalesInvoice", "SalesInvoice", "SINV-{YYYY}-{XXXXXX}", 1);
        addSeries(version, table, salesOrderFinalSeriesId, "SalesOrder", "SalesOrder", "SO-{YYYY}-{XXXXXX}", 1);
        addSeries(version, table, UUID.randomUUID(), "SalesReturn", "SalesReturn", "SRET-{YYYY}-{XXXXXX}", 1);
        addSeries(version, table, UUID.randomUUID(), "StockCount", "StockCount", "SC-{YYYY}-{XXXXXX}", 1);
        addSeries(version, table, UUID.randomUUID(), "StockTrade", "StockTrade", "STK-{YYYY}-{XXXXXX}", 1);
        addSeries(version, table, UUID.randomUUID(), "SupplierPayment", "SupplierPayment", "SPAY-{YYYY}-{XXXXXX}", 1);
        addSeries(version, table, UUID.randomUUID(), "SupplierPaymentCancellation", "SupplierPaymentCancellation", "SPAY-CANCEL-{YYYY}-{XXXXXX}", 1);
    }
    /** Creates a fresh numbering sequence for a known application series. */
    private static void addSeries(SchemaVersion version, String table, Object id, String code, String name,
                                  String pattern, int next) {
        version.statementsAfter().add("""
                insert into %s (Id, Code, Name, Pattern, ResetPeriodId, NextNumber, LastResetValue, IsActive)
                values ('%s', '%s', '%s', '%s', 0, %d, null, 1)
                """.formatted(table, id, code, name, pattern, next));
    }
    /** Registers the initial document types and their numbering series. */
    private static void registerTypes(SchemaVersion version) {
        version.statementsAfter().add("""
                insert into DocumentType (Id, Code, Name, TradeTypeId, NumberSeriesId, ModuleName, IsSystem)
                values ('%s', 'SAL-ORD', 'Sales Order', %s, '%s', 'SalesOrder', 1)
                """.formatted(salesOrderTypeId, TradeType.Sales.value(), salesOrderFinalSeriesId));
        version.statementsAfter().add("""
                insert into DocumentType (Id, Code, Name, TradeTypeId, NumberSeriesId, ModuleName, IsSystem, AffectsStock, StockDirection)
                select '4e2ebfb2-8446-428e-8820-b90f2ccb99f9', 'SAL-DN', 'Sales Delivery Note', %s, Id, 'SalesDeliveryNote', 1, 1, -1
                from %s
                where Code = 'SalesDeliveryNote'
                """.formatted(TradeType.Sales.value(), DbConfig.sysNumberSeriesTableName()));
        version.statementsAfter().add("""
                insert into DocumentType (Id, Code, Name, TradeTypeId, NumberSeriesId, ModuleName,
                    IsSystem, AffectsFinancial, FinancialDirection, AffectsAccounting, AccountingDirection)
                select 'f67f63fe-5a5a-4573-809d-6cf7923e4c49', 'SAL-INV', 'Sales Invoice', %s, Id,
                    'SalesInvoice', 1, 1, 1, 1, 1
                from %s
                where Code = 'SalesInvoice'
                """.formatted(TradeType.Sales.value(), DbConfig.sysNumberSeriesTableName()));
        version.statementsAfter().add("""
                insert into DocumentType (Id, Code, Name, TradeTypeId, NumberSeriesId, ModuleName, IsSystem, AffectsStock, StockDirection)
                select 'bbe524d6-6b50-4a2d-bada-3dfe3160a24f', 'SAL-RET', 'Sales Return', %s, Id, 'SalesReturn', 1, 1, 1
                from %s
                where Code = 'SalesReturn'
                """.formatted(TradeType.Sales.value(), DbConfig.sysNumberSeriesTableName()));
        version.statementsAfter().add("""
                insert into DocumentType (Id, Code, Name, TradeTypeId, NumberSeriesId, ModuleName,
                    IsSystem, AffectsFinancial, FinancialDirection, AffectsAccounting, AccountingDirection)
                select '3d507ade-7f86-45d0-a6f1-b57ec29317be', 'SAL-CN', 'Sales Credit Note', %s, Id,
                    'SalesCreditNote', 1, 1, -1, 1, -1
                from %s
                where Code = 'SalesCreditNote'
                """.formatted(TradeType.Sales.value(), DbConfig.sysNumberSeriesTableName()));
        version.statementsAfter().add("""
                insert into DocumentType (Id, Code, Name, TradeTypeId, NumberSeriesId, ModuleName,
                    IsSystem, AffectsFinancial, FinancialDirection, AffectsAccounting, AccountingDirection, IsCancellation, CancellationTargetId)
                select 'c0d553f5-09cb-4609-ac0d-145ab2a6f98b', 'SAL-CANCEL', 'Sales Cancellation', %s,
                    S.Id, 'SalesCancellation', 1, 1, -1, 1, -1, 1, D.Id
                from %s S
                cross join DocumentType D
                where S.Code = 'SalesCancellation' and D.Code = 'SAL-INV'
                """.formatted(TradeType.Sales.value(), DbConfig.sysNumberSeriesTableName()));
        version.statementsAfter().add("""
                insert into DocumentType (Id, Code, Name, TradeTypeId, NumberSeriesId, ModuleName,
                    IsSystem, AffectsFinancial, FinancialDirection, AffectsAccounting, AccountingDirection)
                select '0136a410-d0df-40fc-aa60-504ac829623a', 'CUS-REC', 'Customer Receipt', %s, Id,
                    'CustomerReceipt', 1, 1, 1, 1, 1
                from %s
                where Code = 'CustomerReceipt'
                """.formatted(TradeType.Financial.value(), DbConfig.sysNumberSeriesTableName()));
        version.statementsAfter().add("""
                insert into DocumentType (Id, Code, Name, TradeTypeId, NumberSeriesId, ModuleName,
                    IsSystem, AffectsFinancial, FinancialDirection, AffectsAccounting, AccountingDirection, IsCancellation, CancellationTargetId)
                select 'ef710bd9-0f38-496b-bbb0-367a33cda5ae', 'CUS-REC-CANCEL', 'Customer Receipt Cancellation',
                    %s, S.Id, 'CustomerReceiptCancellation', 1, 1, -1, 1, -1, 1, D.Id
                from %s S
                cross join DocumentType D
                where S.Code = 'CustomerReceiptCancellation' and D.Code = 'CUS-REC'
                """.formatted(TradeType.Financial.value(), DbConfig.sysNumberSeriesTableName()));
        version.statementsAfter().add("""
                insert into DocumentType (Id, Code, Name, TradeTypeId, NumberSeriesId, ModuleName, IsSystem)
                select 'fc82ddb7-d55e-46ae-b584-cfc3940c747d', 'PUR-ORD', 'Purchase Order', %s, Id, 'PurchaseOrder', 1
                from %s
                where Code = 'PurchaseOrder'
                """.formatted(TradeType.Purchases.value(), DbConfig.sysNumberSeriesTableName()));
        version.statementsAfter().add("""
                insert into DocumentType (Id, Code, Name, TradeTypeId, NumberSeriesId, ModuleName, IsSystem, AffectsStock, StockDirection)
                select '6aebe164-f719-4b2d-92d4-db70d0f0b2f3', 'PUR-DN', 'Purchase Delivery Note', %s,
                    Id, 'PurchaseDeliveryNote', 1, 1, 1
                from %s
                where Code = 'PurchaseDeliveryNote'
                """.formatted(TradeType.Purchases.value(), DbConfig.sysNumberSeriesTableName()));
        version.statementsAfter().add("""
                insert into DocumentType (Id, Code, Name, TradeTypeId, NumberSeriesId, ModuleName,
                    IsSystem, AffectsFinancial, FinancialDirection, AffectsAccounting, AccountingDirection)
                select 'a15fa602-8509-4598-abad-54d5879b87bf', 'PUR-INV', 'Purchase Invoice', %s, Id,
                    'PurchaseInvoice', 1, 1, -1, 1, -1
                from %s
                where Code = 'PurchaseInvoice'
                """.formatted(TradeType.Purchases.value(), DbConfig.sysNumberSeriesTableName()));
        version.statementsAfter().add("""
                insert into DocumentType (Id, Code, Name, TradeTypeId, NumberSeriesId, ModuleName, IsSystem, AffectsStock, StockDirection)
                select '9f16a7c7-d001-4fc7-a527-a55adcde507c', 'PUR-RET', 'Purchase Return', %s,
                    Id, 'PurchaseReturn', 1, 1, -1
                from %s
                where Code = 'PurchaseReturn'
                """.formatted(TradeType.Purchases.value(), DbConfig.sysNumberSeriesTableName()));
        version.statementsAfter().add("""
                insert into DocumentType (Id, Code, Name, TradeTypeId, NumberSeriesId, ModuleName,
                    IsSystem, AffectsFinancial, FinancialDirection, AffectsAccounting, AccountingDirection)
                select '893f1305-c371-4595-9d99-bae1c9f76866', 'PUR-CN', 'Purchase Credit Note', %s, Id,
                    'PurchaseCreditNote', 1, 1, 1, 1, 1
                from %s
                where Code = 'PurchaseCreditNote'
                """.formatted(TradeType.Purchases.value(), DbConfig.sysNumberSeriesTableName()));
        version.statementsAfter().add("""
                insert into DocumentType (Id, Code, Name, TradeTypeId, NumberSeriesId, ModuleName,
                    IsSystem, AffectsFinancial, FinancialDirection, AffectsAccounting, AccountingDirection, IsCancellation, CancellationTargetId)
                select '93e6c1fd-0cfd-43c2-9e45-ecc48b0ea4bf', 'PUR-CANCEL', 'Purchase Cancellation', %s,
                    S.Id, 'PurchaseCancellation', 1, 1, 1, 1, 1, 1, D.Id
                from %s S
                cross join DocumentType D
                where S.Code = 'PurchaseCancellation' and D.Code = 'PUR-INV'
                """.formatted(TradeType.Purchases.value(), DbConfig.sysNumberSeriesTableName()));
        version.statementsAfter().add("""
                insert into DocumentType (Id, Code, Name, TradeTypeId, NumberSeriesId, ModuleName,
                    IsSystem, AffectsFinancial, FinancialDirection, AffectsAccounting, AccountingDirection)
                select '93995263-6b16-41de-ae84-4bfc377130ae', 'SUP-PAY', 'Supplier Payment', %s, Id,
                    'SupplierPayment', 1, 1, -1, 1, -1
                from %s
                where Code = 'SupplierPayment'
                """.formatted(TradeType.Financial.value(), DbConfig.sysNumberSeriesTableName()));
        version.statementsAfter().add("""
                insert into DocumentType (Id, Code, Name, TradeTypeId, NumberSeriesId, ModuleName,
                    IsSystem, AffectsFinancial, FinancialDirection, AffectsAccounting, AccountingDirection, IsCancellation, CancellationTargetId)
                select '48c2872a-bdb4-478e-b213-80c4d01ee372', 'SUP-PAY-CANCEL', 'Supplier Payment Cancellation',
                    %s, S.Id, 'SupplierPaymentCancellation', 1, 1, 1, 1, 1, 1, D.Id
                from %s S
                cross join DocumentType D
                where S.Code = 'SupplierPaymentCancellation' and D.Code = 'SUP-PAY'
                """.formatted(TradeType.Financial.value(), DbConfig.sysNumberSeriesTableName()));
        version.statementsAfter().add("""
                insert into DocumentType (Id, Code, Name, TradeTypeId, NumberSeriesId, ModuleName, IsSystem, AffectsStock)
                select '3d859c85-a0d4-45ee-a313-47b6d67116c4', 'STK-TRD', 'Stock Trade', %s,
                       Id, 'StockTrade', 1, 1
                from %s
                where Code = 'StockTrade'
                """.formatted(TradeType.Warehouse.value(), DbConfig.sysNumberSeriesTableName()));
        version.statementsAfter().add("""
                insert into DocumentType (Id, Code, Name, TradeTypeId, NumberSeriesId, ModuleName, IsSystem, AffectsStock)
                select '39d544d5-936e-4852-9d8d-383b888269c3', 'STK-CNT', 'Stock Count', %s,
                       Id, 'StockCount', 1, 1
                from %s
                where Code = 'StockCount'
                """.formatted(TradeType.Warehouse.value(), DbConfig.sysNumberSeriesTableName()));
    }

    //  ● Construction
    /** Uses the connection dialect to migrate version one identifiers. */
    public SchemaVersion2(SqlProvider provider) {
        this.provider = Objects.requireNonNull(provider, "provider");
    }

    //  ● Registration
    /** Registers all changes for this version. */
    @Override
    protected void registerInternal(SchemaVersion version) {
        DataTableDef.validateIdentifier(DbConfig.sysAppUserTableName());
        DataTableDef.validateIdentifier(DbConfig.sysNumberSeriesTableName());
        registerTables(version);
        SessionSchema.registerSessionTables(version);
        registerNumberSeries(version);
        registerTypes(version);
        migrateUnit(version, "SalesUnitOfMeasureId", "IsSalesDefault");
        migrateUnit(version, "PurchaseUnitOfMeasureId", "IsPurchaseDefault");
    }
    /** Returns the schema version. */
    @Override
    public int versionNumber() {
        return 2;
    }
}
