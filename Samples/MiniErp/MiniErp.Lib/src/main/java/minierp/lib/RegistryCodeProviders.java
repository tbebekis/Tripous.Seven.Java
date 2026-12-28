/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package minierp.lib;

import tripous.data.DataRegistry;

/** Registers code providers in the order used by each descriptor version. */
final class RegistryCodeProviders {
    //  ● Document numbering
    /** Registers the draft series immediately before the final series. */
    private static void registerDocument(String name) {
        DataRegistry.addOrUpdateCodeProvider("DRAFT-" + name);
        DataRegistry.addOrUpdateCodeProvider(name);
    }

    //  ● Construction
    /** Prevents construction of this utility class. */
    private RegistryCodeProviders() {
    }

    //  ● Registration
    /** Registers the initial master data series. */
    static void registerVersion1() {
        DataRegistry.addOrUpdateCodeProvider("FixedAsset");
        DataRegistry.addOrUpdateCodeProvider("SalesPerson");
        DataRegistry.addOrUpdateCodeProvider("CashAccount");
        DataRegistry.addOrUpdateCodeProvider("Product");
        DataRegistry.addOrUpdateCodeProvider("Company");
        DataRegistry.addOrUpdateCodeProvider("Warehouse");
        DataRegistry.addOrUpdateCodeProvider("Project");
    }
    /** Registers paired document series and the independent asset series. */
    static void registerVersion2() {
        registerDocument("SalesOrder");
        registerDocument("SalesDeliveryNote");
        registerDocument("SalesInvoice");
        registerDocument("SalesCreditNote");
        registerDocument("SalesCancellation");
        registerDocument("SalesReturn");
        registerDocument("CustomerReceipt");
        registerDocument("CustomerReceiptCancellation");
        registerDocument("PurchaseOrder");
        registerDocument("PurchaseDeliveryNote");
        registerDocument("PurchaseInvoice");
        registerDocument("PurchaseReturn");
        registerDocument("PurchaseCreditNote");
        registerDocument("PurchaseCancellation");
        registerDocument("SupplierPayment");
        registerDocument("SupplierPaymentCancellation");
        registerDocument("StockTrade");
        registerDocument("StockCount");
        registerDocument("JournalEntry");
        DataRegistry.addOrUpdateCodeProvider("Asset");
    }
}
