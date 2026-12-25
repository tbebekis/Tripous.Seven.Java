/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.tests.fx;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;

import org.junit.jupiter.api.Test;
import tripous.Json;
import tripous.data.DataModule;
import tripous.data.DataRegistry;
import tripous.desktop.fx.DataForm;
import tripous.desktop.fx.DataFormContext;
import tripous.desktop.fx.DesktopRegistry;
import tripous.desktop.fx.DesktopRegistryPacket;
import tripous.desktop.fx.DesktopSessionRegistry;
import tripous.desktop.fx.FormDef;

import static org.junit.jupiter.api.Assertions.*;

/** Verifies the desktop startup packet and private session indexes. */
public class DesktopSessionRegistryTest extends FxTest {
    //  ● Fixture
    /** Reads the local export from the Tripous.Seven C# desktop assembly. */
    private static String fixture() throws IOException {
        try (var stream = DesktopSessionRegistryTest.class.getResourceAsStream("/csharp/desktop-registry.json")) {
            assertNotNull(stream);
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    //  ● Loading
    /** Missing collections default to empty and lookup never falls back to local definitions. */
    @Test
    void empty() {
        var session = DesktopSessionRegistry.loadJson("{}");
        assertTrue(session.forms().isEmpty());
        assertNull(session.findForm(null));
        assertNull(session.findModule("\u00a0"));
        assertNull(session.findLookup(""));
        assertNull(session.findLocator("Absent"));
        assertThrows(IllegalStateException.class, () -> DesktopSessionRegistry.loadJson(null));
        assertThrows(IllegalStateException.class, () -> DesktopSessionRegistry.loadJson("null"));
        assertThrows(IllegalStateException.class, () -> DesktopSessionRegistry.loadJson("  "));
        assertThrows(RuntimeException.class, () -> DesktopSessionRegistry.loadJson("{"));
    }
    /** Each index is independent and rejects ambiguous or null entries. */
    @Test
    void invalidPackets() {
        for (String collection : List.of("Forms", "Modules", "Lookups", "Locators")) {
            String prefix = "{\"" + collection + "\":";
            var duplicate = assertThrows(IllegalStateException.class, () -> DesktopSessionRegistry.loadJson(
                    prefix + "[{\"Name\":\"Orders\"},{\"Name\":\"ORDERS\"}]}"));
            assertTrue(duplicate.getMessage().contains(collection));
            assertThrows(IllegalStateException.class, () -> DesktopSessionRegistry.loadJson(prefix + "[null]}"));
            assertThrows(IllegalStateException.class, () -> DesktopSessionRegistry.loadJson(prefix + "null}"));
        }
        var missing = assertThrows(IllegalStateException.class, () -> DesktopSessionRegistry.loadJson(
                "{\"Forms\":[{\"Name\":\"Sales\",\"Module\":\"Order\"}]}"));
        assertTrue(missing.getMessage().contains("Order"));
        assertTrue(missing.getMessage().contains("Sales"));
    }
    /** The C# payload retains the application class names and restores nested references. */
    @Test
    void csharpExport() throws Exception {
        String text = fixture();
        var packet = Json.deserialize(text, DesktopRegistryPacket.class);
        assertEquals(1, packet.forms().length);
        assertEquals(1, packet.modules().length);
        assertEquals(1, packet.lookups().length);
        assertEquals(1, packet.locators().length);
        var session = DesktopSessionRegistry.loadJson(text);
        var form = session.findForm("salesorders");
        assertEquals("Tripous.Avalon.Desktop.DataForm", form.className());
        assertEquals("Sales Orders", form.titleKey());
        assertEquals("Sales", form.group());
        assertEquals("Summary", form.factBoxes().get("summary").name());
        var module = session.findModule("ORDER");
        assertSame(module, module.table().moduleDef());
        assertSame(module.table(), module.table().fields().get("Notes").tableDef());
        assertEquals("City", session.findLookup("CITY").name());
        var locator = session.findLocator("customer");
        assertSame(locator, locator.fields().get("Title").locatorDef());
        var copy = DesktopSessionRegistry.loadJson(Json.serialize(packet));
        assertEquals(form.titleKey(), copy.findForm("SalesOrders").titleKey());
        assertEquals(form.className(), copy.findForm("SalesOrders").className());
    }

    //  ● Form creation
    /** A Java packet supplies the form and module without any local registration. */
    @Test
    void sessionForm() throws Exception {
        var session = DesktopSessionRegistry.loadJson("""
                {"Forms":[{"Name":"SessionEditor","Module":"SessionData"}],
                 "Modules":[{"Name":"SessionData"}]}
                """);
        var form = session.findForm("SESSIONEDITOR");
        var module = session.findModule("sessiondata");
        onFx(() -> {
            try (var source = new DataModule()) {
                var context = DataFormContext.createWithDataSource("SessionEditor", source, null, session);
                assertSame(form, context.formDef());
                assertSame(module, context.moduleDef());
                assertSame(session, context.registryFinder());
                assertSame(source, context.dataSource());
                assertEquals(DataForm.class.getName(), form.className());
                assertInstanceOf(DataForm.class, context.createForm());
            }
            return null;
        });
    }

    //  ● Local startup
    /** Two loads of one export share neither definitions nor runtime links with the application. */
    @Test
    void isolatedSessions() {
        String name = "ZSessionOrders";
        var forms = DesktopRegistry.forms();
        var modules = DataRegistry.modules();
        var lookups = DataRegistry.lookups();
        var locators = DataRegistry.locators();
        var savedForms = List.copyOf(forms);
        var savedModules = List.copyOf(modules);
        var savedLookups = List.copyOf(lookups);
        var savedLocators = List.copyOf(locators);
        try {
            forms.clear();
            modules.clear();
            lookups.clear();
            locators.clear();
            String empty = DesktopRegistryPacket.exportLocalJson();
            for (String key : List.of("Forms", "Modules", "Lookups", "Locators")) {
                assertTrue(empty.contains("\"" + key + "\""));
            }
            var local = DesktopRegistry.addForm(name);
            DesktopRegistry.addForm("ASessionOrders", name, "Sales");
            var module = modules.findOrAdd(name);
            module.table().setName("Orders");
            module.table().fields().findOrAdd("Id");
            module.table().details().findOrAdd("Lines").fields().findOrAdd("OrderId");
            module.selectList().add("Browse", "select Id from Orders");
            lookups.findOrAdd(name);
            locators.findOrAdd(name).fields().findOrAdd("Code");
            String text = DesktopRegistryPacket.exportLocalJson();
            var first = DesktopSessionRegistry.loadJson(text);
            var second = DesktopSessionRegistry.loadJson(text);
            assertEquals(List.of(name, "ASessionOrders"), first.forms().stream().map(FormDef::name).toList());
            assertThrows(UnsupportedOperationException.class, () -> first.forms().clear());
            var loaded = first.findModule(name);
            assertNotSame(module, loaded);
            assertNotSame(loaded, second.findModule(name));
            assertSame(loaded, loaded.selectList().get("Browse").owner());
            var detail = loaded.table().details().get("Lines");
            assertSame(loaded.table(), detail.master());
            assertSame(detail, detail.fields().get("OrderId").tableDef());
            first.findForm(name).setGroup("Edited");
            loaded.table().fields().get("Id").setTitleKey("Edited");
            assertNotEquals("Edited", second.findForm(name).group());
            assertNotEquals("Edited", local.group());
            assertNotEquals("Edited", second.findModule(name).table().fields().get("Id").titleKey());
            assertNotSame(first.findLookup(name), second.findLookup(name));
            assertNotSame(first.findLocator(name), second.findLocator(name));
            assertNull(DesktopSessionRegistry.loadJson("{}").findForm(name));
            assertThrows(IllegalStateException.class, () -> DesktopSessionRegistry.loadJson(
                    "{\"Forms\":[{\"Name\":\"ZSessionOrders\"}]}"));
            assertSame(local, forms.get(name));
            assertSame(module, modules.get(name));
        } finally {
            forms.clear();
            forms.addAll(savedForms);
            modules.clear();
            modules.addAll(savedModules);
            lookups.clear();
            lookups.addAll(savedLookups);
            locators.clear();
            locators.addAll(savedLocators);
        }
    }
}
