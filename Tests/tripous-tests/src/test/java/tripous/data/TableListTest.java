/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.NoSuchElementException;

import static org.junit.jupiter.api.Assertions.*;

/** Verifies the named collection of module tables. */
class TableListTest {
    //  ● Lookup
    /** Looks up current names without changing their spelling or owning the tables. */
    @Test
    void findsAndGetsTablesByName() {
        var tables = new TableList();
        try (var tblCustomer = new MemTable("Customer")) {
            tables.add(tblCustomer);
            assertSame(tblCustomer, tables.find("CUSTOMER"));
            assertSame(tblCustomer, tables.get("customer"));
            assertEquals("Customer", tblCustomer.name());
            assertNull(tables.find("Missing"));
            assertThrows(NoSuchElementException.class, () -> tables.get("Missing"));
            tblCustomer.setName("Client");
            assertNull(tables.find("Customer"));
            assertSame(tblCustomer, tables.get("client"));
            assertTrue(tables.remove(tblCustomer));
            assertNull(tables.find("Client"));
        }
    }

    //  ● Validation
    /** Rejects an absent table and missing names before insertion. */
    @Test
    void requiresNamedTables() {
        var tables = new TableList();
        try (var tblEmpty = new MemTable(""); var tblBlank = new MemTable("  ")) {
            assertThrows(NullPointerException.class, () -> tables.add(null));
            assertThrows(IllegalArgumentException.class, () -> tables.add(tblEmpty));
            assertThrows(IllegalArgumentException.class, () -> tables.add(tblBlank));
            assertTrue(tables.isEmpty());
        }
    }
    /** A failed replacement leaves both original entries in place. */
    @Test
    void checksInsertionsAndReplacements() {
        var tables = new TableList();
        try (var tblCustomer = new MemTable("Customer"); var tblOrder = new MemTable("Order");
                var tblDuplicate = new MemTable("CUSTOMER"); var tblCity = new MemTable("City")) {
            tables.add(tblCustomer);
            tables.add(tblOrder);
            assertThrows(IllegalStateException.class, () -> tables.add(tblCustomer));
            assertThrows(IllegalStateException.class, () -> tables.add(0, tblDuplicate));
            assertThrows(IllegalStateException.class, () -> tables.set(1, tblDuplicate));
            assertThrows(IllegalStateException.class, () -> tables.set(1, tblCustomer));
            assertThrows(IllegalStateException.class, () -> tables.set(0, tblDuplicate));
            assertSame(tblOrder, tables.set(1, tblOrder));
            assertEquals(List.of(tblCustomer, tblOrder), tables);
            assertSame(tblOrder, tables.set(1, tblCity));
            assertSame(tblCity, tables.get("CITY"));
            assertNull(tables.find("Order"));
        }
    }
}
