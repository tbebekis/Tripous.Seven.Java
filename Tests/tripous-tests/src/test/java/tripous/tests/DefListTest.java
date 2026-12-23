/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.tests;

import org.junit.jupiter.api.Test;
import tripous.*;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.NoSuchElementException;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises descriptor lookup, ordering and JSON loading. */
public class DefListTest {
    /** Counts reference updates without persisting the count. */
    public static class SampleDef extends BaseDef {
        private int updates;

        /** Records one reference update. */
        @Override
        public void updateReferences() {
            updates++;
        }
    }

    /** Supplies a fixed descriptor type for root deserialization. */
    public static class Samples extends DefList<SampleDef> {
        /** Creates an empty typed list. */
        public Samples() {
            super(SampleDef.class);
        }
    }

    /** Exposes both a getter-only list and a replaceable generic list. */
    public static class Holder {
        private final DefList<SampleDef> fixed = new DefList<>(SampleDef.class);
        private DefList<SampleDef> other;

        /** Returns the existing list. */
        @JsonProperty
        public DefList<SampleDef> fixed() {
            return fixed;
        }
        /** Returns the replaceable list. */
        public DefList<SampleDef> other() {
            return other;
        }
        /** Accepts a newly constructed list. */
        public void setOther(DefList<SampleDef> value) {
            other = value;
        }
    }

    //  ● Descriptors
    /** Preserves spelling, first-match lookup and a live read-only view. */
    @Test
    void findsDescriptors() {
        var list = new DefList<>(SampleDef.class);
        var view = list.readOnlyList();
        var result = list.findOrAddRange("Customer", "CUSTOMER", " ", null);
        assertEquals(4, result.size());
        assertSame(result.get(0), result.get(1));
        assertNull(result.get(2));
        assertNull(result.get(3));
        assertEquals("Customer", view.getFirst().name());
        assertTrue(list.containsName("customer"));
        assertEquals(0, list.indexOfName("customer"));
        assertNull(list.find("missing"));
        assertThrows(NoSuchElementException.class, () -> list.get("missing"));
        assertThrows(UnsupportedOperationException.class, view::clear);
        var duplicate = new SampleDef();
        duplicate.setName("customer");
        assertThrows(IllegalStateException.class, () -> list.add(duplicate));
        var properties = new ArrayList<String>();
        list.addPropertyChangedListener(args -> properties.add(args.propertyName()));
        list.setAllowDuplicateNames(true);
        list.setAllowDuplicateNames(true);
        list.add(duplicate);
        assertEquals(List.of("allowDuplicateNames", "size"), properties);
        assertThrows(IllegalStateException.class, () -> list.add(duplicate));
        assertSame(result.getFirst(), list.get("customer"));
        assertEquals(2, view.size());
    }
    /** Sorting preserves previously accepted duplicates when the policy changes. */
    @Test
    void sortsExistingDuplicates() {
        var list = new Samples();
        list.setAllowDuplicateNames(true);
        var first = list.findOrAdd("Name");
        first.setTitleKey("Z");
        var second = new SampleDef();
        second.setName("Name");
        second.setTitleKey("A");
        list.add(second);
        list.setAllowDuplicateNames(false);
        list.sort();
        assertEquals(List.of(second, first), list);
        assertFalse(list.allowDuplicateNames());
    }
    /** Orders Greek keys linguistically, ignoring display titles and preserving ties. */
    @Test
    void sortsGreekTitleKeys() {
        Locale original = Locale.getDefault(Locale.Category.FORMAT);
        try {
            Locale.setDefault(Locale.Category.FORMAT, Locale.forLanguageTag("el-GR"));
            var list = new Samples();
            var beta = new SampleDef() {
                /** Supplies a display title that would put this descriptor first. */
                @Override
                public String title() {
                    return "Αθήνα";
                }
            };
            beta.setName("First");
            beta.setTitleKey("Βήτα");
            list.add(beta);
            var alpha = list.findOrAdd("Second");
            var anotherAlpha = list.findOrAdd("Third");
            alpha.setTitleKey("άλφα");
            anotherAlpha.setTitleKey("άλφα");
            list.sort();
            assertEquals(List.of(alpha, anotherAlpha, beta), list);
        } finally {
            Locale.setDefault(Locale.Category.FORMAT, original);
        }
    }
    /** Re-evaluates the formatting locale on each sort of the same list. */
    @Test
    void followsFormattingLocale() {
        Locale original = Locale.getDefault(Locale.Category.FORMAT);
        try {
            var list = new Samples();
            var z = list.findOrAdd("Z");
            var umlaut = list.findOrAdd("Ä");
            Locale.setDefault(Locale.Category.FORMAT, Locale.GERMANY);
            list.sort();
            assertEquals(List.of(umlaut, z), list);
            Locale.setDefault(Locale.Category.FORMAT, Locale.forLanguageTag("sv-SE"));
            list.sort();
            assertEquals(List.of(z, umlaut), list);
        } finally {
            Locale.setDefault(Locale.Category.FORMAT, original);
        }
    }
    /** Inserts relative to anchors and sorts by title key using reset and individual adds. */
    @Test
    void ordersAndChecksDescriptors() {
        var list = new Samples();
        var middle = list.findOrAdd("Middle");
        var first = new SampleDef();
        first.setName("First");
        first.setTitleKey("Z");
        var last = new SampleDef();
        last.setName("Last");
        assertFalse(list.insertBefore("missing", first));
        assertFalse(list.insertAfter("missing", last));
        assertTrue(list.insertBefore("middle", first));
        assertTrue(list.insertAfter("MIDDLE", last));
        assertEquals(List.of(first, middle, last), list);
        var actions = new ArrayList<CollectionChangeAction>();
        list.addCollectionChangedListener(args -> actions.add(args.action()));
        list.sort();
        assertEquals(List.of(last, middle, first), list);
        assertEquals(List.of(CollectionChangeAction.Reset, CollectionChangeAction.Add,
                CollectionChangeAction.Add, CollectionChangeAction.Add), actions);
        list.checkDescriptors();
        list.updateReferences();
        list.forEach(item -> assertEquals(1, item.updates));
        first.setName(null);
        assertThrows(IllegalStateException.class, list::checkDescriptors);
    }

    //  ● JSON
    /** Loads typed lists even when no JSON element reveals the descriptor type. */
    @Test
    void preservesElementType() {
        var holder = Json.deserialize("{\"Fixed\":[{\"Name\":\"A\"}],\"Other\":[]}", Holder.class);
        assertEquals("A", holder.fixed().getFirst().name());
        assertEquals(SampleDef.class, holder.other().itemClass());
        holder.other().findOrAdd("B");
        var copy = Json.deserialize(Json.serialize(holder), Holder.class);
        assertEquals("B", copy.other().getFirst().name());
        assertEquals(0, copy.other().getFirst().updates);
    }
    /** Keeps listeners, policies and getter-only list identity through population. */
    @Test
    void refillsExistingList() {
        var holder = new Holder();
        var list = holder.fixed();
        list.findOrAdd("Old");
        list.setAllowDuplicateNames(true);
        var actions = new ArrayList<CollectionChangeAction>();
        list.addCollectionChangedListener(args -> actions.add(args.action()));
        Json.populateObject(holder, "{\"Fixed\":[{\"Name\":\"A\"},{\"Name\":\"a\"}]}");
        assertSame(list, holder.fixed());
        assertEquals(2, list.size());
        assertEquals(List.of(CollectionChangeAction.Reset, CollectionChangeAction.Add,
                CollectionChangeAction.Add), actions);
        Json.populateObject(holder, "{}");
        assertTrue(list.isEmpty());
        assertTrue(list.allowDuplicateNames());
        assertEquals("New", list.findOrAdd("New").name());
    }
    /** Root lists use array JSON and update references once after successful loading. */
    @Test
    void loadsRootLists() {
        var list = new DefList<>(SampleDef.class);
        list.findOrAdd("Customer");
        String text = Json.serialize(list);
        assertTrue(text.startsWith("["));
        assertFalse(text.contains("AllowDuplicateNames"));
        var copy = Json.deserialize(text, Samples.class);
        assertEquals(1, copy.get("Customer").updates);
        Json.populateObject(list, "[]");
        assertTrue(list.isEmpty());
        list.findOrAdd("Old");
        assertThrows(RuntimeException.class, () -> Json.populateObject(list, "[42]"));
        assertTrue(list.containsName("Old"));
        Json.populateObject(list, text);
        assertEquals(1, list.get("customer").updates);
    }
}
