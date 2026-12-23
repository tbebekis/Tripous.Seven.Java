/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;
import java.util.Locale;

import static org.junit.jupiter.api.Assertions.*;

/** Checks comparison safety and activation ownership throughout a MemTable tree. */
class MemTableRelationTest {
    //  ● Private methods
    /** Builds a table with an explicit string mapping and predictable comparison settings. */
    private static MemTable createTable(String name) {
        var tbl = new MemTable(name);
        tbl.setLocale(Locale.ROOT);
        tbl.addColumn(new DataColumn<>("Id", String.class));
        tbl.setDetailField("Id");
        return tbl;
    }
    /** Changes one setting independently of the other. */
    private static void changeComparison(MemTable tbl, boolean changeLocale) {
        if (changeLocale) {
            tbl.setLocale(Locale.forLanguageTag("el-GR"));
        } else {
            tbl.setCaseSensitive(true);
        }
    }

    //  ● Comparison safety
    /** Rejects incompatible relations before activation and after a comparison change. */
    @ParameterizedTest
    @CsvSource({"false,false", "false,true", "true,false", "true,true"})
    void rejectsMismatch(boolean activateFirst, boolean changeLocale) {
        try (var tblMaster = createTable("Master"); var tblDetail = createTable("Detail")) {
            var first = tblMaster.loadRow("A");
            tblMaster.loadRow("a");
            tblDetail.loadRow("A");
            tblDetail.loadRow("a");
            tblMaster.addDetail(tblDetail);
            tblMaster.trySetCurrentRow(first);
            tblDetail.setUserRowFilter("Id = 'A'");
            tblMaster.setDetailsActive(activateFirst);
            changeComparison(tblMaster, changeLocale);
            assertThrows(IllegalStateException.class, () -> tblDetail.getChildRows(first));
            assertThrows(IllegalStateException.class, () -> tblMaster.deleteDetailRows(first));
            assertThrows(IllegalStateException.class, () -> tblDetail.newRow());
            if (activateFirst) {
                assertThrows(IllegalStateException.class, tblDetail::masterRowChanged);
            }
            assertEquals("Id = 'A'", tblDetail.userRowFilter());
            assertEquals(2, tblDetail.rowCount());
            assertFalse(tblDetail.hasChanges());
            assertFalse(tblDetail.caseSensitive());
            assertEquals(Locale.ROOT, tblDetail.locale());
            tblMaster.setDetailsActive(false);
            tblMaster.setDetailsActive(true);
            assertEquals(changeLocale ? 2 : 1, tblDetail.getChildRows(first).size());
            tblMaster.deleteDetailRows(first);
            assertEquals(changeLocale ? 0 : 1, tblDetail.rowCount());
            if (!changeLocale) {
                assertEquals("a", tblDetail.rows().getFirst().get(0));
            }
        }
    }
    /** Checks projected settings at an active boundary and preflights even an empty branch. */
    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void checksIndependentBranch(boolean changeLocale) {
        try (var tblRoot = createTable("Root"); var tblFirst = createTable("First");
             var tblMiddle = createTable("Middle"); var tblLeaf = createTable("Leaf")) {
            var row = tblRoot.loadRow("A");
            tblFirst.loadRow("A");
            tblRoot.addDetail(tblFirst);
            tblRoot.addDetail(tblMiddle);
            tblMiddle.addDetail(tblLeaf);
            tblMiddle.setDetailsActive(true);
            tblRoot.setDetailsActive(true);
            tblRoot.setDetailsActive(false);
            assertTrue(tblMiddle.detailsActive());
            changeComparison(tblRoot, changeLocale);
            assertThrows(IllegalStateException.class, () -> tblRoot.setDetailsActive(true));
            assertFalse(tblRoot.detailsActive());
            assertEquals(Locale.ROOT, tblFirst.locale());
            assertFalse(tblFirst.caseSensitive());
            tblMiddle.setDetailsActive(false);
            assertFalse(tblMiddle.detailsActive());
            tblRoot.setDetailsActive(true);
            assertEquals(tblRoot.locale(), tblLeaf.locale());
            assertEquals(tblRoot.caseSensitive(), tblLeaf.caseSensitive());
            tblLeaf.setLocale(Locale.ROOT);
            tblLeaf.setCaseSensitive(false);
            assertThrows(IllegalStateException.class, () -> tblRoot.deleteDetailRows(row));
            assertEquals(1, tblFirst.rowCount());
            assertFalse(tblFirst.hasChanges());
            tblRoot.setDetailsActive(false);
            tblRoot.setDetailsActive(true);
            tblRoot.deleteDetailRows(row);
            assertEquals(0, tblFirst.rowCount());
        }
    }
    /** Checks a late attachment before publishing the branch to the active tree. */
    @Test
    void rejectsIncompatibleAttachment() {
        try (var tblRoot = createTable("Root"); var tblMiddle = createTable("Middle");
             var tblLeaf = createTable("Leaf")) {
            tblRoot.setCaseSensitive(true);
            tblRoot.setDetailsActive(true);
            tblMiddle.addDetail(tblLeaf);
            tblMiddle.setDetailsActive(true);
            assertThrows(IllegalArgumentException.class, () -> tblRoot.addDetail(tblMiddle));
            assertNull(tblMiddle.master());
            assertTrue(tblRoot.details().isEmpty());
            assertFalse(tblMiddle.caseSensitive());
        }
    }
    /** Checks all components while allowing numeric relations with different comparison settings. */
    @Test
    void checksOnlyStringComponents() {
        try (var tblMaster = createTable("Master"); var tblDetail = createTable("Detail")) {
            for (var tbl : List.of(tblMaster, tblDetail)) {
                tbl.addColumn(new DataColumn<>("Zone", Integer.class));
            }
            tblMaster.setCaseSensitive(true);
            var row = tblMaster.loadRow("A", 1);
            tblDetail.loadRow("a", 1);
            tblDetail.setMasterField("Zone");
            tblDetail.setDetailField("Zone");
            tblMaster.addDetail(tblDetail);
            assertEquals(1, tblDetail.getChildRows(row).size());
            tblDetail.setMasterFields(List.of("Zone", "Id"));
            tblDetail.setDetailFields(List.of("Zone", "Id"));
            assertThrows(IllegalStateException.class, () -> tblDetail.getChildRows(row));
        }
    }

    /** Rejects two names resolving to the same column on either side. */
    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void rejectsDuplicateColumns(boolean repeatMaster) {
        try (var tblMaster = createTable("Master"); var tblDetail = createTable("Detail")) {
            for (var tbl : List.of(tblMaster, tblDetail)) {
                tbl.addColumn(new DataColumn<>("Zone", String.class));
            }
            var row = tblMaster.loadRow("A", "B");
            tblDetail.setMasterFields(List.of("Id", repeatMaster ? "id" : "Zone"));
            tblDetail.setDetailFields(List.of("Id", repeatMaster ? "Zone" : "id"));
            tblMaster.addDetail(tblDetail);
            assertThrows(IllegalStateException.class, () -> tblMaster.setDetailsActive(true));
            assertThrows(IllegalStateException.class, () -> tblMaster.deleteDetailRows(row));
        }
    }

    //  ● Keys and copies
    /** Replaces any previous activation depth when copying a standalone table. */
    @Test
    void replacesStandaloneActivation() {
        try (var tblSource = createTable("Source"); var tblCopy = createTable("Copy")) {
            tblCopy.setDetailsActive(true);
            tblCopy.copyFrom(tblSource);
            assertFalse(tblCopy.detailsActive());
            tblSource.setDetailsActive(true);
            tblSource.setDetailsActive(true);
            tblCopy.copyFrom(tblSource);
            tblCopy.setDetailsActive(false);
            assertTrue(tblCopy.detailsActive());
            tblCopy.setDetailsActive(false);
            assertFalse(tblCopy.detailsActive());
        }
    }
    /** Keeps a shared foreign and primary key exactly as supplied by the parent. */
    @Test
    void preservesInheritedWhitespace() {
        try (var tblMaster = createTable("Master"); var tblDetail = createTable("Detail")) {
            var row = tblMaster.loadRow("  ");
            tblDetail.setAutoGenerateGuidKeys(true);
            tblMaster.addDetail(tblDetail);
            tblMaster.setDetailsActive(true);
            tblMaster.trySetCurrentRow(row);
            assertEquals("  ", tblDetail.newRow().get(0));
        }
    }
    /** Counts the parent's contribution only once when copying an independent middle level. */
    @Test
    void preservesNestedActivation() {
        try (var tblRoot = createTable("Root"); var tblMiddle = createTable("Middle");
             var tblLeaf = createTable("Leaf"); var tblCopy = new MemTable("Copy")) {
            tblRoot.addDetail(tblMiddle);
            tblMiddle.addDetail(tblLeaf);
            tblMiddle.setDetailsActive(true);
            tblRoot.setDetailsActive(true);
            tblCopy.copyFrom(tblRoot);
            tblCopy.setDetailsActive(false);
            var tblChild = tblCopy.details().get(0);
            assertTrue(tblChild.detailsActive());
            tblChild.setDetailsActive(false);
            assertFalse(tblChild.detailsActive());
            assertTrue(tblRoot.detailsActive());
        }
    }
}
