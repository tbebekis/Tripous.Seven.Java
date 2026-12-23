/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

import org.junit.jupiter.api.Test;
import tripous.TripousRuntimeException;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

/** Verifies the table comparison contract against System.Data and the Java change model. */
class DataValueComparisonTest {
    private static final Locale TURKISH = Locale.forLanguageTag("tr-TR");

    //  ● Private methods
    /** Adds a unique text key before registration. */
    private static DataColumn<String> addKey(DataTable tbl) {
        var colKey = new DataColumn<>("Code", String.class);
        colKey.setUnique(true);
        tbl.addColumn(colKey);
        return colKey;
    }

    //  ● Comparison settings
    /** Plain tables capture the formatting locale and MemTable uses the invariant culture. */
    @Test
    void defaultsAndCopies() {
        try (var tbl = new DataTable(); var tblMem = new MemTable(); var tblTarget = new MemTable()) {
            assertEquals(Locale.getDefault(Locale.Category.FORMAT), tbl.locale());
            assertEquals(Locale.ROOT, tblMem.locale());
            assertFalse(tbl.caseSensitive());
            assertFalse(tblMem.caseSensitive());
            assertThrows(NullPointerException.class, () -> tblMem.setLocale(null));
            tblMem.setLocale(TURKISH);
            tblMem.setCaseSensitive(true);
            tblMem.addColumn(new DataColumn<>("Code", String.class));
            tblMem.loadRow("I");
            tblTarget.copyFrom(tblMem);
            tbl.assignSchema(tblMem);
            try (var tblClone = tblMem.clone(); var tblCopy = tblMem.copy()) {
                tblMem.setCaseSensitive(false);
                tblMem.setLocale(Locale.ROOT);
                for (var tblOther : List.of(tbl, tblTarget, tblClone, tblCopy)) {
                    assertEquals(TURKISH, tblOther.locale());
                    assertTrue(tblOther.caseSensitive());
                    assertNotNull(tblOther.findColumn("CODE"));
                }
                assertNull(tblCopy.findRow("code", "ı"));
                assertEquals("I", tblTarget.rows().getFirst().get(0));
            }
        }
    }
    /** Checks accent, case, width, canonical equivalence and right padding against .NET 10. */
    @Test
    void lookupAndExpressionsAgree() {
        try (var tbl = new MemTable()) {
            tbl.addColumn(new DataColumn<>("X", String.class));
            tbl.addColumn(new DataColumn<>("Y", String.class));
            var colSame = new DataColumn<>("Same", Integer.class);
            colSame.setExpression("X = Y");
            tbl.addColumn(colSame);
            var row = tbl.loadRow("a", "a", null);
            for (var locale : List.of(Locale.ROOT, Locale.forLanguageTag("el-GR"), TURKISH)) {
                tbl.setLocale(locale);
                for (boolean sensitive : List.of(false, true)) {
                    tbl.setCaseSensitive(sensitive);
                    var cases = List.of(
                            new Pair("ABC", "abc", !sensitive), new Pair("ΑΒΓ", "αβγ", !sensitive),
                            new Pair("Σ", "ς", !sensitive), new Pair("σ", "ς", !sensitive),
                            new Pair("Ά", "α", false), new Pair("Ά", "ά", !sensitive),
                            new Pair("ά", "α\u0301", true), new Pair("café", "cafe", false),
                            new Pair("A", "A ", true), new Pair("A", "A\u3000", true),
                            new Pair("A", "A\u00A0", false), new Pair("A", "A\t", false),
                            new Pair("I", "ı", !sensitive && locale.equals(TURKISH)),
                            new Pair("İ", "i", !sensitive && locale.equals(TURKISH)),
                            new Pair("I", "i", !sensitive && !locale.equals(TURKISH)),
                            new Pair("ß", "ss", false), new Pair("Ａ", "A", !sensitive),
                            new Pair("co-op", "coop", false), new Pair("Αθήνα", "ΑΘΗΝΑ", false),
                            new Pair("Αθήνα", "ΑΘΉΝΑ", !sensitive), new Pair("Μάιος", "ΜΆΙΟΣ", !sensitive),
                            new Pair("Ί", "Ι", false), new Pair("Ί", "ί", !sensitive),
                            new Pair("Ϊ", "ϊ", !sensitive), new Pair("ΐ", "ι\u0308\u0301", true),
                            new Pair("Ὀ", "ὀ", !sensitive), new Pair("Α", "α", !sensitive),
                            new Pair("Α", "Α ", true), new Pair("Α", " Α", false),
                            new Pair("ẞ", "ß", !sensitive), new Pair("ﬁ", "fi", !sensitive),
                            new Pair("a-b", "ab", false));
                    for (var pair : cases) {
                        row.set("X", pair.left());
                        row.set("Y", pair.right());
                        String context = locale + " " + sensitive + " " + pair;
                        assertEquals(pair.equal(), row.get(colSame) != 0, context);
                        assertEquals(pair.equal(), tbl.findRow("x", pair.right()) == row, context);
                        assertEquals(pair.equal(), !tbl.selectRows("X", pair.right()).isEmpty(), context);
                        assertEquals(pair.equal(), tbl.lookup("x", pair.right(), "Y") != null, context);
                    }
                }
            }
        }
    }
    private record Pair(String left, String right, boolean equal) {}

    //  ● Changes and validation
    /** Recalculates both versions without treating calculated differences as input edits. */
    @Test
    void refreshesViewsAndPreservesRowStates() {
        try (var tbl = new DataTable()) {
            tbl.setLocale(Locale.ROOT);
            tbl.addColumn(new DataColumn<>("X", String.class));
            var colSame = new DataColumn<>("Same", Integer.class);
            colSame.setExpression("X = 'i'");
            tbl.addColumn(colSame);
            var modified = tbl.loadRow("I", null);
            var deleted = tbl.loadRow("I", null);
            var unchanged = tbl.loadRow("I", null);
            var added = tbl.addRow("I", null);
            modified.set("X", "i");
            deleted.remove();
            var ds = tbl.defaultView();
            ds.setRowFilter("Same <> 0");
            assertEquals(3, ds.count());
            var changes = new AtomicInteger();
            tbl.addChangeListener(changes::incrementAndGet);
            tbl.setLocale(TURKISH);
            tbl.setLocale(TURKISH);
            tbl.setCaseSensitive(false);
            assertEquals(1, changes.get());
            assertEquals(List.of(modified), ds.rows());
            assertEquals(1, modified.get(colSame));
            assertEquals(0, modified.getOriginal(colSame));
            assertEquals(0, deleted.getOriginal(colSame));
            assertEquals(0, deleted.get(colSame));
            assertEquals(DataRowState.Modified, modified.state());
            assertEquals(DataRowState.Deleted, deleted.state());
            assertEquals(DataRowState.Unchanged, unchanged.state());
            assertEquals(DataRowState.Added, added.state());
            tbl.rejectChanges();
            assertEquals(0, ds.count());
            tbl.setLocale(Locale.ROOT);
            assertEquals(3, ds.count());
            tbl.setCaseSensitive(true);
            assertEquals(0, ds.count());
            assertFalse(tbl.hasChanges());
        }
    }
    /** Rejects collisions on write, bulk replacement, and changes affecting only the baseline. */
    @Test
    void validatesCurrentAndOriginalKeys() {
        try (var tbl = new MemTable()) {
            addKey(tbl);
            var first = tbl.loadRow("ΟΣ");
            assertThrows(IllegalArgumentException.class, () -> tbl.addRow("ος "));
            assertThrows(IllegalArgumentException.class, () -> tbl.assignRows(List.of(
                    Map.of("Code", "ος"), Map.of("Code", "οσ"))));
            assertSame(first, tbl.rows().getFirst());
            tbl.setCaseSensitive(true);
            var other = tbl.loadRow("ος");
            tbl.addChangeListener(() -> assertTrue(tbl.caseSensitive()));
            assertThrows(IllegalArgumentException.class, () -> tbl.setCaseSensitive(false));
            other.remove();
            assertThrows(IllegalArgumentException.class, () -> tbl.setCaseSensitive(false));
            assertTrue(tbl.caseSensitive());
            tbl.rejectChanges();
            assertEquals(2, tbl.rowCount());
        }
    }
    /** Turkish dotted and dotless I form different groups from invariant text. */
    @Test
    void rejectsConflictingLocaleWithoutChangingTheView() {
        try (var tbl = new MemTable()) {
            addKey(tbl);
            var first = tbl.loadRow("I");
            tbl.loadRow("ı");
            var ds = tbl.dataView();
            ds.setRowFilter("Code = 'i'");
            assertThrows(IllegalArgumentException.class, () -> tbl.setLocale(TURKISH));
            assertEquals(Locale.ROOT, tbl.locale());
            assertEquals(List.of(first), ds.rows());
            assertSame(first, tbl.findRow("Code", "i"));
        }
    }
    /** A failure on a later row leaves previously staged values and the view untouched. */
    @Test
    void discardsFailedRecalculation() {
        try (var tbl = new MemTable()) {
            tbl.setCaseSensitive(true);
            tbl.addColumn(new DataColumn<>("X", String.class));
            var colResult = new DataColumn<>("Result", Integer.class);
            colResult.setExpression("IIF(X = 'b', 1 / 0, IIF(X = 'a', 1, 2))");
            tbl.addColumn(colResult);
            var first = tbl.loadRow("A", null);
            tbl.loadRow("B", null).remove();
            tbl.defaultView().setRowFilter("Result = 2");
            tbl.addChangeListener(() -> fail("Failed settings must not publish changes"));
            assertThrows(TripousRuntimeException.class, () -> tbl.setCaseSensitive(false));
            assertTrue(tbl.caseSensitive());
            assertEquals(2, first.get(colResult));
            assertEquals(2, first.getOriginal(colResult));
            assertEquals(List.of(first), tbl.defaultView().rows());
        }
    }

    //  ● Relationships
    /** A detail inherits on activation and retains its own settings until reactivation. */
    @Test
    void inheritsOnlyDuringActivation() {
        try (var tblMaster = new MemTable(); var tblDetail = new MemTable()) {
            var colMaster = addKey(tblMaster);
            var colChild = addKey(tblDetail);
            var master = tblMaster.loadRow("I");
            var child = tblDetail.loadRow("ı");
            tblMaster.setLocale(TURKISH);
            tblMaster.setDetailsActive(true);
            tblMaster.details().add(tblDetail, colMaster, colChild);
            assertEquals(TURKISH, tblDetail.locale());
            assertEquals(List.of(child), tblDetail.dataView().rows());
            assertEquals(List.of(child), tblDetail.getChildRows(master));
            tblMaster.setCaseSensitive(true);
            tblMaster.refreshDetails();
            assertFalse(tblDetail.caseSensitive());
            assertEquals(1, tblDetail.dataView().count());
            try (var tblCopy = new MemTable()) {
                tblCopy.copyFrom(tblMaster);
                assertTrue(tblCopy.caseSensitive());
                var tblChild = tblCopy.details().tables().getFirst();
                assertTrue(tblChild.caseSensitive());
                assertEquals(TURKISH, tblChild.locale());
                assertEquals(0, tblChild.dataView().count());
                assertFalse(tblDetail.caseSensitive());
                assertThrows(IllegalStateException.class, () -> tblDetail.getChildRows(master));
            }
            tblMaster.setDetailsActive(false);
            tblMaster.setDetailsActive(true);
            assertTrue(tblDetail.caseSensitive());
            assertTrue(tblDetail.getChildRows(master).isEmpty());
            assertEquals(0, tblDetail.dataView().count());
        }
    }
    /** String components require compatible settings while numeric keys retain their type. */
    @Test
    void comparesCompoundKeysWithoutChangingNonTextValues() {
        try (var tblMaster = new MemTable(); var tblDetail = new MemTable()) {
            for (var tbl : List.of(tblMaster, tblDetail)) {
                tbl.addColumn(new DataColumn<>("Code", String.class));
                tbl.addColumn(new DataColumn<>("Site", Integer.class));
            }
            tblDetail.setMasterFields(List.of("Code", "Site"));
            tblDetail.setDetailFields(List.of("Code", "Site"));
            var master = tblMaster.loadRow("ΚΟΣ", 1);
            var child = tblDetail.loadRow("κος ", 1);
            tblDetail.loadRow("κος ", 2);
            tblMaster.details().add(tblDetail);
            tblMaster.setDetailsActive(true);
            assertEquals(List.of(child), tblDetail.dataView().rows());
            assertEquals(List.of(child), tblDetail.getChildRows(master));
            assertNull(tblDetail.findRow("Site", "1"));
            tblDetail.setCaseSensitive(true);
            assertEquals(0, tblDetail.dataView().count());
            assertThrows(IllegalStateException.class, () -> tblDetail.getChildRows(master));
            tblMaster.setDetailsActive(false);
            tblMaster.setCaseSensitive(true);
            tblMaster.setDetailsActive(true);
            assertTrue(tblDetail.getChildRows(master).isEmpty());
        }
    }
    /** A conflict in a grandchild cannot leave a partially activated tree. */
    @Test
    void preflightsWholeBranch() {
        try (var tblMaster = new MemTable(); var tblDetail = new MemTable(); var tblLeaf = new MemTable()) {
            var colMaster = addKey(tblMaster);
            var colDetail = addKey(tblDetail);
            var colLeaf = addKey(tblLeaf);
            tblDetail.setCaseSensitive(true);
            tblLeaf.setCaseSensitive(true);
            tblLeaf.loadRow("A");
            tblLeaf.loadRow("a");
            tblMaster.details().add(tblDetail, colMaster, colDetail);
            tblDetail.details().add(tblLeaf, colDetail, colLeaf);
            assertThrows(IllegalArgumentException.class, () -> tblMaster.setDetailsActive(true));
            assertFalse(tblMaster.detailsActive());
            assertFalse(tblDetail.detailsActive());
            assertTrue(tblDetail.caseSensitive());
            assertTrue(tblLeaf.caseSensitive());
        }
    }
}
