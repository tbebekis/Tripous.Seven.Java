/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.desktop.fx;

import java.util.Comparator;

import org.junit.jupiter.api.Test;
import tripous.data.DataColumn;
import tripous.data.MemTable;

import static org.junit.jupiter.api.Assertions.*;

/** Checks Data tab formatting without constructing or navigating a grid. */
class FactBoxTextTest {
    //  ● Table formatting
    /** Captions, filtering and sorting follow the work view without moving its current row. */
    @Test
    void formatsCurrentView() {
        try (var tbl = new MemTable("Lines")) {
            var colId = new DataColumn<>("Id", Integer.class, "No");
            tbl.addColumn(colId);
            tbl.addColumn(new DataColumn<>("Note", String.class));
            tbl.loadRow(0, "Filtered");
            var first = tbl.loadRow(1, "First");
            tbl.loadRow(2, "A\tB\r\nC");
            tbl.dataView().setRowFilter("Id > 0");
            tbl.dataView().sort(Comparator.comparing(row -> -row.get(colId)));
            tbl.setCurrentRow(first);
            assertEquals("No  Note\n2   A B C\n1   First", FactBoxText.formatTable(tbl).replace("\r\n", "\n"));
            assertSame(first, tbl.currentRow());
        }
    }
}
