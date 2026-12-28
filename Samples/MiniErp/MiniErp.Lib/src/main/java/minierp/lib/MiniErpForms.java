/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package minierp.lib;

import java.util.List;

/** Defines the forms shared by Mini ERP desktop and web clients. */
public final class MiniErpForms {
    /** Identifies a module, its navigation group and whether its form is read-only. */
    public record Entry(String name, String group, boolean isReadOnly) {
    }

    //  ● Construction
    /** Prevents construction of this utility class. */
    private MiniErpForms() {
    }

    //  ● Forms
    /** Returns the form catalog in registration order. */
    public static List<Entry> create() {
        return List.of(
                new Entry("SysAppUsers", "System", false),
                new Entry("SysLang", "System", false),
                new Entry("SysLog", "System", true),
                new Entry("SysNumberSeries", "Setup", false),
                new Entry("SalesOrder", "Sales", false),
                new Entry("SalesDeliveryNote", "Sales", false),
                new Entry("SalesInvoice", "Sales", false),
                new Entry("CustomerReceipt", "Finance", false),
                new Entry("SalesReturn", "Sales", false),
                new Entry("SalesCreditNote", "Sales", false),
                new Entry("SalesCancellation", "Sales", false),
                new Entry("CustomerReceiptCancellation", "Finance", false),
                new Entry("PurchaseOrder", "Purchases", false),
                new Entry("PurchaseDeliveryNote", "Purchases", false),
                new Entry("PurchaseInvoice", "Purchases", false),
                new Entry("SupplierPayment", "Finance", false),
                new Entry("PurchaseReturn", "Purchases", false),
                new Entry("PurchaseCreditNote", "Purchases", false),
                new Entry("PurchaseCancellation", "Purchases", false),
                new Entry("SupplierPaymentCancellation", "Finance", false),
                new Entry("StockTrade", "Inventory", false),
                new Entry("StockCount", "Inventory", false),
                new Entry("StockBalance", "Inventory", true),
                new Entry("StockMovement", "Inventory", true),
                new Entry("StockReservation", "Inventory", true),
                new Entry("JournalEntry", "Accounting", false),
                new Entry("Account", "Accounting", false),
                new Entry("FinanceBalance", "Finance", true),
                new Entry("FinanceMovement", "Finance", true),
                new Entry("Asset", "Assets", false),
                new Entry("FixedAsset", "Assets", false),
                new Entry("Person", "People", false),
                new Entry("Product", "Inventory", false),
                new Entry("Warehouse", "Inventory", false),
                new Entry("Category", "Inventory", false),
                new Entry("ProductGroup", "Inventory", false),
                new Entry("UnitOfMeasure", "Inventory", false),
                new Entry("PersonRoleType", "People", false),
                new Entry("ContactType", "Setup", false),
                new Entry("AssetCategory", "Assets", false),
                new Entry("AssetLocation", "Assets", false),
                new Entry("AssetDepreciationMethod", "Assets", false),
                new Entry("DocumentType", "Setup", false),
                new Entry("Country", "Setup", false),
                new Entry("Currency", "Setup", false),
                new Entry("TaxOffice", "Setup", false),
                new Entry("TaxRate", "Setup", false),
                new Entry("Bank", "Setup", false),
                new Entry("Company", "Company", false),
                new Entry("FiscalYear", "Company", false),
                new Entry("CostCenter", "Company", false),
                new Entry("Project", "Projects", false),
                new Entry("CustomerCategory", "Sales", false),
                new Entry("DiscountCategory", "Sales", false),
                new Entry("SalesPerson", "Sales", false),
                new Entry("PaymentTerm", "Sales", false),
                new Entry("PaymentMethod", "Sales", false),
                new Entry("PriceListType", "Sales", false),
                new Entry("PriceList", "Sales", false),
                new Entry("SupplierCategory", "Purchases", false),
                new Entry("Carrier", "Purchases", false),
                new Entry("ProductAttributeGroup", "Inventory", false),
                new Entry("ProductBrand", "Inventory", false),
                new Entry("ProductDimension", "Inventory", false),
                new Entry("StockReason", "Inventory", false),
                new Entry("TaxProductGroup", "Accounting", false),
                new Entry("TaxBusinessGroup", "Accounting", false),
                new Entry("TaxJurisdiction", "Accounting", false),
                new Entry("TaxClause", "Accounting", false),
                new Entry("TaxRule", "Accounting", false),
                new Entry("ExpenseCategory", "Accounting", false),
                new Entry("CashAccount", "Finance", false));
    }
}
