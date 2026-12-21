/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** Verifies registration independently of database and user interface services. */
class DataRegistryTest {
    //  ● Lookup and locator registration
    /** Case-insensitive reuse preserves the original name and configured lookup source. */
    @Test
    void reusesConfiguredLookup() {
        var lookup = DataRegistry.addLookup("Registry.Country");
        try {
            lookup.setTableName("Countries").setUseNullItem(true);
            assertSame(lookup, DataRegistry.lookups().get("registry.country"));
            assertThrows(IllegalStateException.class, () -> DataRegistry.addLookup("REGISTRY.COUNTRY"));
            var existing = DataRegistry.addOrUpdateLookup("Registry.COUNTRY");
            assertSame(lookup, existing);
            assertEquals("Registry.Country", existing.name());
            assertEquals("Countries", existing.tableName());
            assertSame(lookup, existing.create().lookupDef());
            assertTrue(existing.useNullItem());
        } finally {
            DataRegistry.lookups().remove(lookup);
        }
    }
    /** The caller can finish configuration after registration and later extend it in place. */
    @Test
    void reusesConfiguredLocator() {
        var locator = DataRegistry.addLocator("Registry.Product");
        try {
            locator.setSource("Product");
            locator.add("Id", DataFieldType.Int64);
            var field = locator.add("Name");
            locator.addResultFields("Id", "Name");
            assertThrows(IllegalStateException.class, () -> DataRegistry.addLocator("registry.product"));
            var existing = DataRegistry.addOrUpdateLocator("REGISTRY.PRODUCT");
            assertSame(locator, existing);
            assertEquals("Registry.Product", existing.name());
            assertSame(field, existing.fields().get("name"));
            assertSame(existing, field.locatorDef());
            existing.addSearchFields("Name");
            DataRegistry.locators().get("registry.product").checkDescriptor();
        } finally {
            DataRegistry.locators().remove(locator);
        }
    }
    /** The same name can be registered independently in both live collections. */
    @Test
    void createsMissingDefinitionsInSeparateCollections() {
        String name = "Registry.Shared";
        var lookup = DataRegistry.addOrUpdateLookup(name);
        try {
            var locator = DataRegistry.addOrUpdateLocator(name);
            try {
                assertSame(lookup, DataRegistry.lookups().find(name));
                assertSame(locator, DataRegistry.locators().find(name));
            } finally {
                DataRegistry.locators().remove(locator);
            }
            assertNull(DataRegistry.locators().find(name));
            assertSame(lookup, DataRegistry.lookups().get(name));
        } finally {
            DataRegistry.lookups().remove(lookup);
        }
    }
    /** Missing names cannot silently use the descriptor class name. */
    @Test
    void rejectsBlankNames() {
        int lookups = DataRegistry.lookups().size();
        int locators = DataRegistry.locators().size();
        for (String name : new String[]{null, "", "  "}) {
            assertThrows(IllegalArgumentException.class, () -> DataRegistry.addLookup(name));
            assertThrows(IllegalArgumentException.class, () -> DataRegistry.addOrUpdateLookup(name));
            assertThrows(IllegalArgumentException.class, () -> DataRegistry.addLocator(name));
            assertThrows(IllegalArgumentException.class, () -> DataRegistry.addOrUpdateLocator(name));
        }
        assertEquals(lookups, DataRegistry.lookups().size());
        assertEquals(locators, DataRegistry.locators().size());
    }
}
