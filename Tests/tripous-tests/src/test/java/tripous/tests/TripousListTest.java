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
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises list validation, notifications and standard Java mutation paths. */
class TripousListTest {
    /** Rejects individual removal of a locked item. */
    private static class LockedList extends TripousList<String> {
        /** Blocks removal of the designated item. */
        @Override
        protected void checkRemoving(String item) {
            if ("locked".equals(item)) {
                throw new IllegalStateException("Locked");
            }
        }
    }

    //  ● Changes
    /** Reports changes before size notifications, with the original list as source. */
    @Test
    void reportsChanges() {
        var list = new TripousList<String>();
        var changes = new ArrayList<CollectionChangedArgs<String>>();
        var order = new ArrayList<String>();
        Consumer<CollectionChangedArgs<String>> changed = args -> {
            assertSame(list, args.source());
            changes.add(args);
            order.add(args.action().name());
        };
        Consumer<PropertyChangedArgs> property = args -> {
            assertSame(list, args.source());
            order.add(args.propertyName());
        };
        list.addCollectionChangedListener(changed);
        list.addPropertyChangedListener(property);
        list.add("first");
        list.set(0, list.getFirst());
        assertEquals("first", list.set(0, "second"));
        assertTrue(list.remove("second"));
        assertFalse(list.remove("second"));
        list.clear();
        assertEquals(List.of("Add", "size", "Replace", "Remove", "size"), order);
        assertEquals(List.of(
                new CollectionChangedArgs<>(list, CollectionChangeAction.Add, 0, null, "first"),
                new CollectionChangedArgs<>(list, CollectionChangeAction.Replace, 0, "first", "second"),
                new CollectionChangedArgs<>(list, CollectionChangeAction.Remove, 0, "second", null)), changes);
        list.removeCollectionChangedListener(changed);
        list.removePropertyChangedListener(property);
        list.add("third");
        assertEquals(5, order.size());
    }
    /** Verifies checks through list views, iterators and bulk operations. */
    @Test
    void enforcesChecks() {
        var list = new LockedList();
        list.addAll(List.of("locked", "other"));
        assertThrows(NullPointerException.class, () -> list.add(null));
        assertThrows(IllegalStateException.class, () -> list.add(new String("other")));
        assertThrows(IllegalStateException.class, () -> list.set(0, "replacement"));
        assertThrows(IllegalStateException.class, () -> list.subList(0, 1).clear());
        var iterator = list.listIterator();
        iterator.next();
        assertThrows(IllegalStateException.class, iterator::remove);
        assertThrows(IllegalStateException.class, () -> iterator.add("other"));
        assertThrows(IllegalStateException.class, () -> list.removeIf("locked"::equals));
        assertEquals(List.of("locked", "other"), list);
    }
    /** Checks all removals before any mutation and resets once per non-empty clear. */
    @Test
    void clearsWithAndWithoutChecks() {
        var list = new LockedList();
        var actions = new ArrayList<CollectionChangeAction>();
        list.addCollectionChangedListener(args -> actions.add(args.action()));
        list.addAll(List.of("first", "locked"));
        assertThrows(IllegalStateException.class, list::clearWithCheck);
        assertEquals(List.of("first", "locked"), list);
        list.clear();
        list.clear();
        list.add("item");
        list.clearWithCheck();
        assertEquals(List.of(CollectionChangeAction.Add, CollectionChangeAction.Add, CollectionChangeAction.Reset,
                CollectionChangeAction.Add, CollectionChangeAction.Reset), actions);
    }
}
