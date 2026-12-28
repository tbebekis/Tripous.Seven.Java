/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package minierp.desktop;

import minierp.lib.MiniErpForms;
import tripous.TypeStore;
import tripous.UserLevel;
import tripous.data.DataRegistry;
import tripous.data.ModuleDef;
import tripous.desktop.fx.DataForm;
import tripous.desktop.fx.DesktopRegistry;
import tripous.desktop.fx.SystemFormDefs;

/** Registers the desktop forms shared by the Mini ERP clients. */
public final class DesktopFormRegistry {
    //  ● Desktop definitions
    /** Supplies the desktop titles where the module uses its name as the title key. */
    private static String titleKey(ModuleDef module) {
        return switch (module.name()) {
            case "Country" -> "Countries";
            case "Currency" -> "Currencies";
            case "CustomerCategory" -> "Customer Categories";
            case "TaxProductGroup" -> "Product Tax Groups";
            case "Category" -> "Product Categories";
            case "UnitOfMeasure" -> "Units of Measure";
            case "ProductAttributeGroup" -> "Product Attribute Groups";
            case "ProductGroup" -> "Product Groups";
            case "Product" -> "Products";
            case "TaxOffice" -> "Tax Offices";
            case "TaxBusinessGroup" -> "Business Tax Groups";
            case "PersonRoleType" -> "Person Role Types";
            case "ContactType" -> "Contact Types";
            case "Person" -> "People";
            case "Bank" -> "Banks";
            case "Company" -> "Companies";
            case "Warehouse" -> "Warehouses";
            case "PaymentTerm" -> "Payment Terms";
            case "PaymentMethod" -> "Payment Methods";
            case "CostCenter" -> "Cost Centers";
            case "Project" -> "Projects";
            case "PriceListType" -> "Price List Types";
            case "TaxJurisdiction" -> "Tax Jurisdictions";
            default -> module.titleKey();
        };
    }
    /** Selects a specialized editor or the standard data form. */
    private static Class<? extends DataForm> formType(String name) {
        return switch (name) {
            case "Product" -> ProductForm.class;
            case "StockTrade" -> StockTradeForm.class;
            case "StockCount" -> StockCountForm.class;
            case "JournalEntry" -> JournalEntryForm.class;
            case "SalesOrder" -> SalesOrderForm.class;
            case "PurchaseOrder" -> PurchaseOrderForm.class;
            case "PurchaseDeliveryNote" -> PurchaseDeliveryNoteForm.class;
            case "PurchaseInvoice" -> PurchaseInvoiceForm.class;
            case "PurchaseCreditNote" -> PurchaseCreditNoteForm.class;
            case "PurchaseCancellation" -> PurchaseCancellationForm.class;
            case "PurchaseReturn" -> PurchaseReturnForm.class;
            case "SalesDeliveryNote" -> SalesDeliveryNoteForm.class;
            case "SalesInvoice" -> SalesInvoiceForm.class;
            case "CustomerReceipt" -> CustomerReceiptForm.class;
            case "SupplierPayment" -> SupplierPaymentForm.class;
            case "SupplierPaymentCancellation" -> SupplierPaymentCancellationForm.class;
            case "CustomerReceiptCancellation" -> CustomerReceiptCancellationForm.class;
            case "SalesCreditNote" -> SalesCreditNoteForm.class;
            case "SalesCancellation" -> SalesCancellationForm.class;
            case "SalesReturn" -> SalesReturnForm.class;
            default -> DataForm.class;
        };
    }

    //  ● Construction
    /** Prevents construction of this utility class. */
    private DesktopFormRegistry() {
    }

    //  ● Registration
    /** Registers the forms once after the application has registered its data descriptors. */
    public static void registerForms() {
        for (var entry : MiniErpForms.create()) {
            var module = DataRegistry.modules().get(entry.name());
            switch (entry.name()) {
                case "SysAppUsers" -> SystemFormDefs.registerAppUsers(module);
                case "SysLang" -> SystemFormDefs.registerLanguages(module);
                case "SysLog" -> SystemFormDefs.registerSysLog(module);
                case "SysNumberSeries" -> SystemFormDefs.registerNumberSeries(module);
                default -> {
                    var type = formType(entry.name());
                    if (type != DataForm.class) {
                        TypeStore.register(type);
                    }
                    DesktopRegistry.addForm(entry.name(), titleKey(module), module.name(), type.getName(),
                            entry.group(), null, entry.isReadOnly(), UserLevel.None);
                }
            }
        }
        DesktopRegistry.forms().updateReferences();
    }
}
