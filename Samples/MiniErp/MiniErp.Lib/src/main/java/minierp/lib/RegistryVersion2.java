/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package minierp.lib;

import tripous.TypeStore;

/** Defines version 2 of the Mini ERP descriptor registry. */
public class RegistryVersion2 extends RegistryVersion {
    //  ● Construction
    /** Creates the version 2 descriptor registrar. */
    public RegistryVersion2() {
    }

    //  ● Registration
    /** Registers the number series providers for version 2. */
    @Override
    public void registerCodeProviders() {
        RegistryCodeProviders.registerVersion2();
    }
    /** Registers the lookup definitions for version 2. */
    @Override
    public void registerLookups() {
        RegistryLookups.registerVersion2();
    }
    /** Registers the source used by the document module lookup. */
    @Override
    public void registerLookupSources() {
        TypeStore.register(DocumentModuleLookupSource.class);
    }
    /** Registers the locators for version 2. */
    @Override
    public void registerLocators() {
        RegistryLocators.registerVersion2();
    }
    /** Registers the version-two modules in descriptor order. */
    @Override
    public void registerModules() {
        RegistryTrade.registerSales();
        RegistryTrade.registerPurchases();
        RegistryPayment.registerPayments();
        RegistryStockTrade.registerStockTrade();
        RegistryStockCount.registerStockCount();
        RegistryDocumentType.registerDocumentType();
        RegistryAccount.registerAccount();
        RegistryAsset.registerAsset();
        RegistryJournalEntry.registerJournalEntry();
        RegistryFinanceInquiries.registerFinanceBalance();
        RegistryFinanceInquiries.registerFinanceMovement();
        RegistryStockInquiries.registerStockBalance();
        RegistryStockInquiries.registerStockMovement();
        RegistryStockInquiries.registerStockReservation();
    }

    //  ● Version
    /** Returns the descriptor version number. */
    @Override
    public int versionNumber() {
        return 2;
    }
}
