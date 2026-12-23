/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.tests;

import org.junit.jupiter.api.Test;
import tripous.Strings;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Verifies the public text helpers against Tripous.Seven caption and comparison rules. */
class StringsTest {
    //  ● Comparisons
    /** Uses Java case folding without trimming or treating null as empty. */
    @Test
    void comparesNullableText() {
        assertTrue(Strings.isSameText("CustomerID", "customerid"));
        assertTrue(Strings.isSameText("I", "\u0131"));
        assertTrue(Strings.isSameText(null, null));
        assertFalse(Strings.isSameText(null, ""));
        assertFalse(Strings.isSameText("", null));
        assertFalse(Strings.isSameText("ID ", "id"));
    }
    /** Checks the receiver before the suffix, including blank text and null suffixes. */
    @Test
    void matchesSuffix() {
        assertTrue(Strings.endsWithText("CustomerID", "id"));
        assertTrue(Strings.endsWithText("ID", ""));
        assertFalse(Strings.endsWithText("CustomerCode", "id"));
        assertFalse(Strings.endsWithText("ID", "CustomerID"));
        assertFalse(Strings.endsWithText(" ", ""));
        assertFalse(Strings.endsWithText("\u00a0\u0085", ""));
        assertFalse(Strings.endsWithText(null, null));
        assertThrows(NullPointerException.class, () -> Strings.endsWithText("ID", null));
    }

    //  ● Captions
    /** Preserves acronyms and punctuation and splits at case transitions. */
    @Test
    void splitsNames() {
        assertEquals(List.of("SQL", "Order", "ID"), Strings.splitToWordList("SQLOrderID"));
        assertEquals(List.of("first", "Name"), Strings.splitToWordList("firstName"));
        assertEquals(List.of("XML2_", "Value"), Strings.splitToWordList("XML2_Value"));
        assertEquals(List.of("ID"), Strings.splitToWordList("ID"));
        assertTrue(Strings.splitToWordList(null).isEmpty());
        assertTrue(Strings.splitToWordList(" \t").isEmpty());
    }
    /** Checks the precedence of special endings over the existing plural rule. */
    @Test
    void pluralizesCaptions() {
        assertEquals("Categories", Strings.toPlural("Category"));
        assertEquals("Keys", Strings.toPlural("Key"));
        assertEquals("Statuses", Strings.toPlural("Status"));
        assertEquals("Classes", Strings.toPlural("Class"));
        assertEquals("Boxes", Strings.toPlural("Box"));
        assertEquals("Matches", Strings.toPlural("Match"));
        assertEquals("Dishes", Strings.toPlural("Dish"));
        assertEquals("Customers", Strings.toPlural("Customer"));
        assertEquals("ORDERs", Strings.toPlural("ORDER"));
        for (String word : List.of("Users", "Categories", "Boxes", "X", "", "  ")) {
            assertEquals(word, Strings.toPlural(word));
        }
        assertNull(Strings.toPlural(null));
    }
}
