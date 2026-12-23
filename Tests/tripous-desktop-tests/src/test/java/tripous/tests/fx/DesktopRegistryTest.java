/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.tests.fx;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import tripous.AppUser;
import tripous.Json;
import tripous.UserLevel;
import tripous.desktop.fx.DesktopRegistry;
import tripous.desktop.fx.FormDef;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises desktop descriptors without creating a JavaFX window. */
class DesktopRegistryTest {
    //  ● Fixtures
    /** Reads JSON emitted by Tripous.Seven C# with explicit application class names. */
    private String fixture(String name) throws IOException {
        try (var stream = getClass().getResourceAsStream("/csharp/" + name + ".json")) {
            assertNotNull(stream);
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
    /** Releases only registrations created by this test. */
    @AfterEach
    void cleanup() {
        for (String name : List.of("OrderCategory", "Orders", "Lines", "Invoices", "Payments")) {
            var form = DesktopRegistry.forms().find(name);
            if (form != null) {
                DesktopRegistry.forms().remove(form);
            }
        }
    }

    //  ● Descriptors
    /** Checks title generation, class names and name-based module fallback after copying. */
    @Test
    void defaults() {
        var form = new FormDef();
        assertThrows(IllegalStateException.class, form::checkDescriptor);
        form.setName("OrderCategory");
        form.checkDescriptor();
        assertEquals("Order Categories", form.titleKey());
        assertEquals("OrderCategory", form.module());
        assertEquals("General Forms", form.group());
        assertEquals("tripous.desktop.fx.DataForm", form.className());
        assertEquals("tripous.desktop.fx.ItemPage", form.itemClassName());
        assertEquals("tripous.desktop.fx.ReferenceContextMenu", form.referenceMenuClassName());
        assertFalse(form.isReadOnly());
        assertTrue(form.factBoxes().isEmpty());
        assertTrue(form.canAccess(null));
        assertNull(form.createShowCommand().imageFileName());
        var copy = form.clone();
        copy.setName("SalesOrder");
        assertEquals("SalesOrder", copy.module());
        assertEquals("Sales Orders", copy.titleKey());
        copy.setModule("Custom").setReadOnly(true).setSecurityLevel(UserLevel.Admin);
        copy.clear();
        copy.setName("Lines");
        assertEquals("Lines", copy.module());
        assertFalse(copy.isReadOnly());
        assertEquals(UserLevel.None, copy.securityLevel());
    }
    /** Group changes must never be reported as module changes. */
    @Test
    void notifications() {
        var form = DesktopRegistry.addForm("Orders", "Order", "Sales");
        var changes = new ArrayList<String>();
        form.addPropertyChangedListener(event -> changes.add(event.propertyName()));
        form.setGroup("Archive").setGroup("Archive");
        assertEquals(List.of("group"), changes);
        assertEquals("Order", form.module());
        form.setClassName("Custom").setItemClassName("Item").setReferenceMenuClassName("Menu")
                .setModule("Other").setReadOnly(true).setSecurityLevel(UserLevel.Service);
        assertEquals(List.of("group", "className", "itemClassName", "referenceMenuClassName",
                "module", "isReadOnly", "securityLevel"), changes);
    }
    /** Applies the same seven-level rule to the form and the command that opens it. */
    @Test
    void access() {
        var form = DesktopRegistry.addForm("Orders");
        for (var required : UserLevel.values()) {
            form.setSecurityLevel(required);
            var command = form.createShowCommand();
            assertEquals(required, command.securityLevel());
            assertEquals(required == UserLevel.None, form.canAccess(null));
            for (var assigned : UserLevel.values()) {
                var user = AppUser.builder().userLevel(assigned).build();
                assertEquals(UserLevel.canAccess(user, required), form.canAccess(user));
            }
        }
        assertThrows(RuntimeException.class, () -> Json.deserialize("{\"SecurityLevel\":6}", FormDef.class));
    }
    /** Checks both JSON contracts, including the nested FactBox and command defaults. */
    @Test
    void matchesCSharp() throws IOException {
        String text = fixture("form-def");
        var form = DesktopRegistry.addForm("OrderCategory", "SalesOrder", "Sales", "example.Sales",
                "Orders", "example.Page", true, UserLevel.Admin);
        form.setReferenceMenuClassName("example.Menu");
        form.factBoxes().findOrAdd("Summary").setProviderClassName("example.Provider");
        assertEquals(Json.deserialize(text, Map.class), Json.deserialize(Json.serialize(form), Map.class));
        assertEquals(Json.deserialize(fixture("show-command"), Map.class),
                Json.deserialize(Json.serialize(form.createShowCommand("sales.png")), Map.class));
        var loaded = Json.deserialize(text, FormDef.class);
        assertEquals("example.Provider", loaded.factBoxes().get("summary").providerClassName());
        var copy = loaded.clone();
        assertNotSame(loaded.factBoxes().getFirst(), copy.factBoxes().getFirst());
        copy.factBoxes().clear();
        assertEquals(1, loaded.factBoxes().size());
    }
    /** Keeps the effective title and FactBox contents stable across repeated session transfers. */
    @Test
    void repeatedTransfers() throws IOException {
        String text = fixture("form-def");
        var expected = Json.deserialize(text, Map.class);
        for (int i = 0; i < 3; i++) {
            var form = Json.deserialize(text, FormDef.class);
            assertEquals("Sales Orders", form.titleKey());
            assertEquals("Sales Orders", form.createShowCommand().titleKey());
            assertEquals(1, form.factBoxes().size());
            text = Json.serialize(form);
            assertEquals(expected, Json.deserialize(text, Map.class));
        }
    }

    //  ● Registration
    /** Resolves each positional overload and prevents duplicate registration regardless of case. */
    @Test
    void registration() {
        assertThrows(IllegalArgumentException.class, () -> DesktopRegistry.addForm("  "));
        assertThrows(IllegalArgumentException.class, () -> DesktopRegistry.addOrUpdateForm(null));
        var orders = DesktopRegistry.addForm("Orders", "PurchaseOrder");
        assertEquals("Purchase Orders", orders.titleKey());
        assertEquals("Orders", orders.module());
        assertSame(orders, DesktopRegistry.forms().get("orders"));
        assertThrows(IllegalStateException.class, () -> DesktopRegistry.addForm("ORDERS"));
        assertSame(orders, DesktopRegistry.forms().get("Orders"));
        var lines = DesktopRegistry.addForm("Lines", "Line", "Custom", "Sales");
        assertEquals("Custom", lines.className());
        assertEquals("Sales", lines.group());
        var invoices = DesktopRegistry.addForm("Invoices", "Invoice", "Custom", "TaxInvoice", "Billing");
        assertEquals("Invoice", invoices.module());
        assertEquals("Custom", invoices.className());
        assertEquals("Tax Invoices", invoices.titleKey());
        assertEquals("Billing", invoices.group());
    }
    /** Preserves existing data for omitted arguments and accepts explicit false and None. */
    @Test
    void partialUpdates() {
        var form = DesktopRegistry.addOrUpdateForm("Payments", "Receipt", "Payment", "Example",
                "Billing", "Page", true, UserLevel.Admin);
        var box = form.factBoxes().findOrAdd("Notes");
        assertSame(form, DesktopRegistry.addOrUpdateForm("payments"));
        assertSame(form, DesktopRegistry.addOrUpdateForm("PAYMENTS", "Transfer"));
        assertEquals("Payments", form.name());
        assertEquals("Transfers", form.titleKey());
        assertEquals("Payment", form.module());
        assertEquals("Example", form.className());
        assertEquals("Billing", form.group());
        assertEquals("Page", form.itemClassName());
        assertTrue(form.isReadOnly());
        assertEquals(UserLevel.Admin, form.securityLevel());
        DesktopRegistry.addOrUpdateForm("payments", null, "", " ", "", "", false, UserLevel.None);
        assertEquals("Payments", form.module());
        assertEquals("General Forms", form.group());
        assertEquals("tripous.desktop.fx.DataForm", form.className());
        assertEquals("tripous.desktop.fx.ItemPage", form.itemClassName());
        assertFalse(form.isReadOnly());
        assertEquals(UserLevel.None, form.securityLevel());
        assertSame(box, form.factBoxes().get("Notes"));
    }
}
