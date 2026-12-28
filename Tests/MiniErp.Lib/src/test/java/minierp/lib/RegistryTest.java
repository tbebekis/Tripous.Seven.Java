/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package minierp.lib;

import java.util.HashSet;
import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import tripous.TypeStore;
import tripous.data.*;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises the complete registry without database setup or fixture reference updates. */
class RegistryTest {
    //  ● Fixture
    /** Releases the descriptors installed by the application entry point. */
    @AfterEach
    void release() {
        DataRegistry.modules().clear();
        DataRegistry.locators().clear();
        DataRegistry.lookups().clear();
        DataRegistry.codeProviders().clear();
        DataRegistry.selectViews().clear();
        DataRegistry.configProperties().clear();
    }

    //  ● Registration
    /** Checks version order, system modules and runtime links immediately after startup. */
    @Test
    void descriptors() {
        Registry.registerDescriptors();
        var modules = DataRegistry.modules();
        var system = List.of("SysAppUsers", "SysLang", "SysLog", "SysNumberSeries");
        var names = modules.stream().map(ModuleDef::name).toList();
        assertEquals(72, names.size());
        assertEquals(41, names.indexOf("SalesOrder"));
        assertEquals(system, names.subList(68, 72));
        assertSame(ProductDataModule.class, TypeStore.get(modules.get("Product").className()));
        assertNotNull(DataRegistry.configProperties().get(AppSettings.DefaultFinancePaymentMethod));
        assertNotNull(DataRegistry.codeProviders().get("DRAFT-PurchaseInvoice"));
        assertEquals(16, DataRegistry.locators().size());
        for (var locator : DataRegistry.locators()) {
            locator.fields().forEach(field -> assertSame(locator, field.locatorDef()));
            locator.checkDescriptor();
        }
        for (var module : modules) {
            assertSame(module, module.table().moduleDef(), module.name());
            module.selectList().forEach(select -> assertSame(module, select.owner()));
            module.stocks().forEach(select -> assertSame(module, select.owner()));
            module.checkDescriptor();
            var box = module.factBoxes().find("Structure");
            if (!system.contains(module.name())) {
                assertNotNull(box, module.name());
                assertEquals("Structure", box.titleKey());
                assertInstanceOf(DataModuleStructureFactBoxProvider.class, box.createProvider());
            } else {
                assertNull(box, module.name());
            }
        }
        assertEquals(List.of("SalesByCustomer", "SalesByMonth", "PurchasesBySupplier", "PurchasesByMonth"),
                DataRegistry.selectViews().stream().map(SelectViewDef::name).toList());
        var sales = DataRegistry.selectViews().get("SalesByMonth");
        RegistrySelectViews.registerSelectViews();
        assertSame(sales, DataRegistry.selectViews().get("SalesByMonth"));
        assertEquals(4, DataRegistry.selectViews().size());
    }
    /** Retains the host's own Structure definition even when its spelling differs. */
    @Test
    void existingStructure() {
        var module = DataRegistry.addModule("Custom");
        var box = new ItemFactBoxDef();
        box.setName("structure");
        box.setTitleKey("Custom structure");
        box.setProviderClassName(ItemInfoFactBoxProvider.class.getName());
        module.factBoxes().add(box);
        Registry.registerDescriptors();
        assertEquals(1, module.factBoxes().size());
        assertSame(box, module.factBoxes().get("Structure"));
        assertEquals("Custom structure", box.titleKey());
        assertEquals(ItemInfoFactBoxProvider.class.getName(), box.providerClassName());
    }
    /** Covers every registered module exactly once with the shared form catalog. */
    @Test
    void forms() {
        Registry.registerDescriptors();
        var forms = MiniErpForms.create();
        var names = forms.stream().map(MiniErpForms.Entry::name).toList();
        assertEquals(72, names.size());
        assertEquals(names.size(), new HashSet<>(names).size());
        assertEquals(DataRegistry.modules().stream().map(ModuleDef::name).sorted().toList(), names.stream().sorted().toList());
        assertEquals(List.of("System", "Setup", "Sales", "Finance", "Purchases", "Inventory", "Accounting",
                "Assets", "People", "Company", "Projects"), forms.stream().map(MiniErpForms.Entry::group).distinct().toList());
        assertEquals(List.of("SysLog", "StockBalance", "StockMovement", "StockReservation", "FinanceBalance", "FinanceMovement"),
                forms.stream().filter(MiniErpForms.Entry::isReadOnly).map(MiniErpForms.Entry::name).toList());
        assertEquals(new MiniErpForms.Entry("SysAppUsers", "System", false), forms.getFirst());
        assertEquals(new MiniErpForms.Entry("CashAccount", "Finance", false), forms.getLast());
    }
}
