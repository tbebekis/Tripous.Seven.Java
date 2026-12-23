/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.tests;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import tripous.BaseDef;
import tripous.CommandDef;
import tripous.ILocalizer;
import tripous.Texts;
import tripous.data.JsonDataTable;
import tripous.data.SelectDef;
import tripous.data.TableDef;

import static org.junit.jupiter.api.Assertions.*;

/** Verifies resource lookup, display fallbacks and descriptor integration. */
class TextsTest {
    private final ILocalizer previous = Texts.current();
    private final boolean previousSplit = Texts.splitKeys();

    /** Records exactly what the application supplies to the translation source. */
    private static class Localizer implements ILocalizer {
        private String lastKey;
        private String lastFallback;

        //  ● Lookup
        /** Delegates to current-language lookup. */
        @Override
        public String getText(String key) {
            return getText(key, null);
        }
        /** Translates a few known keys and leaves the rest to the caller. */
        @Override
        public String getText(String key, String fallback) {
            lastKey = key;
            lastFallback = fallback;
            return switch (key) {
                case "Customer__Name" -> "Customer__label";
                case "C__Caption" -> "Country";
                case "CountryName" -> "Όνομα χώρας";
                case "E_tripous.CommandDef_NoName" -> "A command name is required.";
                case "Blank" -> "   ";
                default -> null;
            };
        }
        /** Returns a translation for a specific language and key. */
        @Override
        public String getText(String languageId, String key, String fallback) {
            return "el".equals(languageId) && "Customer__Name".equals(key) ? "Όνομα πελάτη" : null;
        }
    }

    //  ● Fixtures
    /** Restores the application configuration after every test. */
    @AfterEach
    void restore() {
        Texts.setCurrent(previous);
        Texts.setSplitKeys(previousSplit);
    }

    //  ● Lookup
    /** Generates readable fallback text without modifying explicit defaults. */
    @Test
    void formatsFallbacksWithoutLocalizer() {
        Texts.setCurrent(null);
        assertTrue(Texts.splitKeys());
        assertEquals("Customer VAT Number", Texts.L("CustomerVATNumber"));
        assertEquals("Sales Order Number", Texts.GS("SalesOrder__Number"));
        assertEquals("KeepThis Label", Texts.L("Missing", "KeepThis__Label"));
        assertEquals("Order ID", Texts.L("OrderID", " "));
        Texts.setSplitKeys(false);
        assertEquals("SalesOrder Number", Texts.L("SalesOrder__Number"));
    }
    /** Passes the original key and the prepared fallback to the localizer. */
    @Test
    void resolvesCurrentAndExplicitLanguages() {
        var localizer = new Localizer();
        Texts.setCurrent(localizer);
        assertEquals("Customer label", Texts.GS("Customer__Name", "Default"));
        assertEquals("Customer__Name", localizer.lastKey);
        assertEquals("Default", localizer.lastFallback);
        assertEquals("Όνομα πελάτη", Texts.L("el", "Customer__Name", "Default"));
        assertEquals("Default Label", Texts.L("fr", "Customer__Name", "Default__Label"));
        assertEquals("Customer VAT Number", Texts.L("CustomerVATNumber"));
        assertEquals("Customer VAT Number", localizer.lastFallback);
        assertEquals("Default", Texts.L("Blank", "Default"));
    }
    /** Empty keys bypass the translation source. */
    @Test
    void skipsBlankKeys() {
        var localizer = new Localizer();
        Texts.setCurrent(localizer);
        assertNull(Texts.L(null));
        assertEquals(" ", Texts.L(" ", ""));
        assertEquals("Default Label", Texts.L("", "Default__Label"));
        assertNull(localizer.lastKey);
    }
    /** Uses the runtime descriptor type for missing-name translations and English fallbacks. */
    @Test
    void localizesMissingDescriptorName() {
        var command = new CommandDef();
        Texts.setCurrent(null);
        assertEquals("CommandDef must have a name.",
                assertThrows(IllegalStateException.class, command::checkDescriptor).getMessage());
        var localizer = new Localizer();
        Texts.setCurrent(localizer);
        command.setName("  ");
        assertEquals("A command name is required.",
                assertThrows(IllegalStateException.class, command::checkDescriptor).getMessage());
        assertEquals("E_tripous.CommandDef_NoName", localizer.lastKey);
        assertEquals("CommandDef must have a name.", localizer.lastFallback);
        assertEquals("BaseDef must have a name.",
                assertThrows(IllegalStateException.class, new BaseDef()::checkDescriptor).getMessage());
        assertEquals("E_tripous.BaseDef_NoName", localizer.lastKey);
    }
    /** Keeps descriptor and packet keys stable while translating their display values. */
    @Test
    void translatesDescriptorJoinAndPacketTitles() {
        var descriptor = new BaseDef();
        descriptor.setTitleKey("CountryName");
        Texts.setCurrent(null);
        assertEquals("Country Name", descriptor.title());
        Texts.setCurrent(new Localizer());
        assertEquals("Όνομα χώρας", descriptor.title());
        assertEquals("CountryName", descriptor.titleKey());
        var table = new TableDef();
        table.setName("Customer");
        table.addInt64Id();
        table.addInt64("CountryId");
        var join = table.addJoin("CountryId", "Country", "C");
        join.addString("Caption", 50);
        assertEquals("Country", table.findAnyFieldTitle("C__Caption"));
        assertEquals("Country", join.findAnyFieldTitle("Caption"));
        var select = new SelectDef();
        select.displayLabels().put("C__Caption", "CountryName");
        try (var tbl = table.createWorkingTable()) {
            var packet = new JsonDataTable(tbl, table, select);
            var col = packet.columns().stream().filter(item -> "C__Caption".equals(item.alias()))
                    .findFirst().orElseThrow();
            assertEquals("CountryName", col.titleKey());
            assertEquals("Όνομα χώρας", col.title());
        }
    }
}
