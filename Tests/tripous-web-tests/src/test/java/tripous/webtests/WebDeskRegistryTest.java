/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.webtests;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.NoSuchElementException;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import tripous.AppUser;
import tripous.CommandDef;
import tripous.CommandDisplayMode;
import tripous.CommandPlace;
import tripous.Json;
import tripous.UserLevel;
import tripous.data.DataRegistry;
import tripous.webdesk.WebDeskRegistry;
import tripous.webdesk.WebFormDef;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises WebDesk registration and validation without a database or servlet host. */
class WebDeskRegistryTest {
    //  ● Fixture
    /** Removes test definitions after each startup scenario. */
    @AfterEach
    void reset() {
        WebDeskRegistry.commands().clear();
        WebDeskRegistry.forms().clear();
    }

    //  ● Forms
    /** Checks name-based defaults, plural titles and deferred module validation. */
    @Test
    void checksStandardForm() {
        assertThrows(IllegalStateException.class, new WebFormDef()::checkDescriptor);
        var form = WebDeskRegistry.addForm("ProductCategory");
        assertEquals("Product Categories", form.titleKey());
        assertEquals("ProductCategory", form.module());
        assertEquals("WebDataForm", form.viewName());
        assertEquals("WebItemPage", form.itemViewName());
        assertEquals("General Forms", form.group());
        assertEquals(CommandDisplayMode.TabPage, form.defaultDisplayMode());
        assertFalse(form.isReadOnly());
        assertFalse(form.isCustom());
        assertTrue(form.canAccess(null));
        assertThrows(IllegalStateException.class, form::checkDescriptor);
        var module = DataRegistry.addModule("WebDeskTestModule");
        try {
            form.setModule("webdesktestmodule");
            form.setTitleKey("SalesOrder");
            assertEquals("Sales Orders", form.titleKey());
            WebDeskRegistry.forms().checkDescriptors();
        } finally {
            DataRegistry.modules().remove(module);
        }
    }
    /** Custom forms may omit the module and item template but must specify their own view. */
    @Test
    void checksCustomForm() {
        var form = WebDeskRegistry.addForm("Report", "DailyReport").setCustom(true);
        assertEquals("DailyReport", form.titleKey());
        assertEquals("", form.module());
        assertEquals("", form.itemViewName());
        assertThrows(IllegalStateException.class, form::checkDescriptor);
        form.setViewName("reports/daily").checkDescriptor();
        form.setModule("Missing");
        assertThrows(IllegalStateException.class, form::checkDescriptor);
        form.setModule(null).setViewName(" ");
        assertThrows(IllegalStateException.class, form::checkDescriptor);
        assertThrows(IllegalStateException.class, form.clone()::checkDescriptor);
    }
    /** Verifies access levels and change events for actual changes only. */
    @Test
    void checksAccessAndNotifications() {
        var form = new WebFormDef();
        var changes = new ArrayList<String>();
        form.addPropertyChangedListener(event -> changes.add(event.propertyName()));
        form.setSecurityLevel(UserLevel.User).setReadOnly(true).setReadOnly(true);
        assertEquals(List.of("securityLevel", "isReadOnly"), changes);
        assertFalse(form.canAccess(null));
        assertFalse(form.canAccess(AppUser.builder().userLevel(UserLevel.Guest).build()));
        assertTrue(form.canAccess(AppUser.builder().userLevel(UserLevel.Admin).build()));
        assertThrows(NullPointerException.class, () -> form.setSecurityLevel(null));
        assertThrows(NullPointerException.class, () -> form.setDefaultDisplayMode(null));
    }
    /** Preserves browser metadata, ordered assets and independent FactBoxes across copies. */
    @Test
    void copiesResources() {
        var form = WebDeskRegistry.addForm("Order").setJsFormClassType("App.Order")
                .setJsDataModuleClassType("App.Data").setReadOnly(true);
        form.cssFiles().add("order.css");
        form.javaScriptFiles().addAll(List.of("base.js", "order.js"));
        form.factBoxes().findOrAdd("Details").setWebViewName("details");
        var copy = form.clone();
        copy.setName("Invoice");
        assertEquals("Invoice", copy.module());
        assertEquals("Invoices", copy.titleKey());
        assertNotSame(form.factBoxes().get(0), copy.factBoxes().get(0));
        assertEquals("details", copy.factBoxes().get("details").webViewName());
        assertEquals(form.cssFiles(), copy.cssFiles());
        assertEquals(form.javaScriptFiles(), copy.javaScriptFiles());
        copy.setCustom(true);
        assertEquals("", copy.itemViewName());
        var loaded = Json.deserialize(Json.serialize(copy), WebFormDef.class);
        assertTrue(loaded.isCustom());
        assertTrue(loaded.isReadOnly());
        assertEquals("App.Order", loaded.jsFormClassType());
        assertEquals("App.Data", loaded.jsDataModuleClassType());
        copy.clear();
        assertTrue(copy.javaScriptFiles().isEmpty());
        assertTrue(copy.cssFiles().isEmpty());
        assertTrue(copy.factBoxes().isEmpty());
        assertEquals(2, form.javaScriptFiles().size());
    }

    //  ● Registry
    /** Preserves spelling while rejecting duplicate and empty names. */
    @Test
    void looksUpForms() {
        var form = WebDeskRegistry.addForm("Customer");
        assertSame(form, WebDeskRegistry.findForm("customer"));
        assertSame(form, WebDeskRegistry.getForm("CUSTOMER"));
        assertEquals("Customer", form.name());
        assertThrows(IllegalStateException.class, () -> WebDeskRegistry.addForm("CUSTOMER"));
        assertThrows(IllegalArgumentException.class, () -> WebDeskRegistry.addForm(" "));
        assertNull(WebDeskRegistry.findForm("unknown"));
        assertThrows(NoSuchElementException.class, () -> WebDeskRegistry.getForm("unknown"));
    }
    /** Generates only missing form commands, preserving explicit command targets. */
    @Test
    void addsFormCommandsOnce() {
        WebDeskRegistry.addForm("Order");
        var explicit = new CommandDef().setForm("order");
        explicit.setName("BrowseOrders");
        WebDeskRegistry.commands().add(explicit);
        var form = WebDeskRegistry.addForm("Product", "StockItem", "Inventory", "List", "Item",
                "Stock", true, UserLevel.Admin).setDefaultDisplayMode(CommandDisplayMode.Dialog);
        WebDeskRegistry.addFormCommands();
        WebDeskRegistry.addFormCommands();
        WebDeskRegistry.checkCommands();
        assertEquals(2, WebDeskRegistry.commands().size());
        assertSame(explicit, WebDeskRegistry.commands().get(0));
        var command = WebDeskRegistry.commands().get("product");
        assertEquals(form.name(), command.form());
        assertEquals("Stock Items", command.titleKey());
        assertEquals("Stock", command.group());
        assertEquals(UserLevel.Admin, command.securityLevel());
        assertEquals(CommandDisplayMode.Dialog, command.displayMode());
        assertEquals(EnumSet.of(CommandPlace.TreeView), command.placeIn());
        assertTrue(command.isAsync());
        assertFalse(command.isSync());
    }
    /** Allows standalone commands and rejects invalid definitions and dangling targets. */
    @Test
    void validatesCommands() {
        var command = new CommandDef();
        WebDeskRegistry.commands().add(command);
        assertThrows(IllegalStateException.class, WebDeskRegistry::checkCommands);
        command.setName("About");
        WebDeskRegistry.checkCommands();
        command.setForm("Missing");
        assertThrows(IllegalStateException.class, WebDeskRegistry::checkCommands);
    }
}
