/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package minierp.lib;

/** Defines version 1 of the Mini ERP descriptor registry. */
public class RegistryVersion1 extends RegistryVersion {
    //  ● Construction
    /** Creates the version 1 descriptor registrar. */
    public RegistryVersion1() {
    }

    //  ● Registration
    /** Registers the number series providers for version 1. */
    @Override
    public void registerCodeProviders() {
        RegistryCodeProviders.registerVersion1();
    }
    /** Registers the lookup definitions for version 1. */
    @Override
    public void registerLookups() {
        RegistryLookups.registerVersion1();
    }
    /** Registers the locators for version 1. */
    @Override
    public void registerLocators() {
        RegistryLocators.registerVersion1();
    }
    /** Registers the initial Mini ERP modules in descriptor order. */
    @Override
    public void registerModules() {
        RegistryReferences.registerAssetReferences();
        RegistryFixedAsset.registerFixedAsset();
        RegistryReferences.registerBusinessReferences();
        RegistryStockReason.registerStockReason();
        RegistryFinanceSetup.registerCashAccount();
        RegistryFinanceSetup.registerFiscalYear();
        RegistryPriceList.registerPriceList();
        RegistryReferences.registerProductDimension();
        RegistryTaxSetup.registerTaxClause();
        RegistryTaxSetup.registerTaxRate();
        RegistryTaxSetup.registerTaxRule();
        RegistryGeneralSetup.registerCountry();
        RegistryGeneralSetup.registerCurrency();
        RegistryGeneralSetup.registerCustomerCategory();
        RegistryTaxSetup.registerTaxProductGroup();
        RegistryProductSetup.registerCategory();
        RegistryProductSetup.registerUnitOfMeasure();
        RegistryProductSetup.registerProductGroup();
        RegistryProductSetup.registerProductAttributeGroup();
        RegistryProduct.registerProduct();
        RegistryTaxSetup.registerTaxOffice();
        RegistryTaxSetup.registerTaxBusinessGroup();
        RegistryGeneralSetup.registerPersonRoleType();
        RegistryGeneralSetup.registerContactType();
        RegistryPerson.registerPerson();
        RegistryGeneralSetup.registerBank();
        RegistryCompany.registerCompany();
        RegistryWarehouse.registerWarehouse();
        RegistryPaymentSetup.registerPaymentTerm();
        RegistryPaymentSetup.registerPaymentMethod();
        RegistryProjects.registerCostCenter();
        RegistryProjects.registerProject();
        RegistryPaymentSetup.registerPriceListType();
        RegistryTaxSetup.registerTaxJurisdiction();
    }

    //  ● Version
    /** Returns the descriptor version number. */
    @Override
    public int versionNumber() {
        return 1;
    }
}
