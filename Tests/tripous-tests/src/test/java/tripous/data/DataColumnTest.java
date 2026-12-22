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

/** Verifies the display metadata carried by a data column. */
class DataColumnTest {
    //  ● Check box metadata
    /** Reads only the explicit Boolean flag, independently of column type and other metadata. */
    @Test
    void requiresBooleanTrue() {
        var col = new DataColumn<>("IsActive", Integer.class);
        assertFalse(col.isCheckBox());
        assertFalse(new DataColumn<>("Enabled", Boolean.class).isCheckBox());
        col.extendedProperties().put("ColumnType", DataColumnType.Boolean);
        assertFalse(col.isCheckBox());
        col.extendedProperties().put("IsCheckBox", true);
        assertTrue(col.isCheckBox());
        for (Object value : new Object[]{false, null, 0, 1, -1, 2, "true", "1"}) {
            col.extendedProperties().put("IsCheckBox", value);
            assertFalse(col.isCheckBox());
        }
    }
    /** Copies the flag into an independent metadata map during schema assignment. */
    @Test
    void preservesCheckBoxWhenCopyingSchema() {
        try (var tblSource = new DataTable(); var tblTarget = new DataTable()) {
            var col = new DataColumn<>("IsActive", Integer.class);
            tblSource.addColumn(col);
            col.extendedProperties().put("IsCheckBox", true);
            tblTarget.assignSchema(tblSource);
            var colCopy = tblTarget.findColumn("IsActive");
            assertTrue(colCopy.isCheckBox());
            colCopy.extendedProperties().remove("IsCheckBox");
            assertFalse(colCopy.isCheckBox());
            assertTrue(col.isCheckBox());
        }
    }
}
