/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

import org.junit.jupiter.api.Test;
import tripous.Json;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises packet ingestion independently of remote operation dispatch. */
public class JsonRowsToTest {
    //  ● Packet helpers
    /** Builds a positional row without supplying any column definitions. */
    private static JsonDataRow packetRow(int state, Object... values) {
        var row = new JsonDataRow();
        row.setState(state);
        row.setData(values);
        return row;
    }
    /** Supplies one active row for conversion and validation tests. */
    private static JsonDataTable packet(Object... values) {
        var packet = new JsonDataTable();
        packet.rows().add(packetRow(2, values));
        return packet;
    }

    //  ● Restoration
    /** Rebuilds the packet emitted by Tripous.Seven on .NET 10 and compares every JSON property. */
    @Test
    void roundTripsCSharpPacket() throws IOException {
        try (var stream = JsonRowsToTest.class.getResourceAsStream("/csharp/item-rows.json");
             var tbl = new DataTable()) {
            assertNotNull(stream);
            String json = new String(stream.readAllBytes(), StandardCharsets.UTF_8);
            tbl.setName("Items");
            tbl.addColumn(new DataColumn<>("Id", Long.class));
            tbl.addColumn(new DataColumn<>("Active", Integer.class));
            tbl.addColumn(new DataColumn<>("Amount", BigDecimal.class));
            tbl.addColumn(new DataColumn<>("Name", String.class));
            tbl.addColumn(new DataColumn<>("Content", byte[].class));
            tbl.addColumn(new DataColumn<>("Created", LocalDateTime.class));
            tbl.addColumn(new DataColumn<>("Enabled", Boolean.class));
            Json.deserialize(json, JsonDataTable.class).rowsTo(tbl);
            String restored = Json.serialize(new JsonDataTable(tbl));
            assertEquals(Json.deserialize(json, Map.class), Json.deserialize(restored, Map.class));
        }
    }
    /** Reproduces the C# state and conversion example over a JSON round trip. */
    @Test
    void restoresAllStatesAndOriginals() {
        try (var tbl = new DataTable()) {
            tbl.addColumn(new DataColumn<>("Id", Long.class));
            tbl.addColumn(new DataColumn<>("Active", Integer.class));
            tbl.addColumn(new DataColumn<>("Amount", BigDecimal.class));
            tbl.addColumn(new DataColumn<>("Note", String.class));
            tbl.addColumn(new DataColumn<>("Image", byte[].class));
            var existing = tbl.addRow(1L, 1, BigDecimal.TEN, "Existing", null);
            var packet = packet("9007199254740993", true, new BigDecimal("123456789012345.6789012345"),
                    null, new byte[]{1, 2});
            packet.rows().add(packetRow(4, 2L, false, "1.25", "New", null));
            packet.rows().add(packetRow(16, 3L, 1, 2, "Changed", null));
            packet.deleted().add(packetRow(8, 4L, 0, 3, "Deleted", null));
            Json.deserialize(Json.serialize(packet), JsonDataTable.class).rowsTo(tbl);
            assertSame(existing, tbl.rows().getFirst());
            assertEquals(List.of(4, 2, 4, 16), tbl.rows().stream().map(row -> row.state().value()).toList());
            var unchanged = tbl.rows().get(1);
            assertEquals(9007199254740993L, unchanged.get("Id"));
            assertEquals(1, unchanged.get("Active"));
            assertEquals(new BigDecimal("123456789012345.6789012345"), unchanged.get("Amount"));
            assertNull(unchanged.get("Note"));
            assertArrayEquals(new byte[]{1, 2}, (byte[]) unchanged.get("Image"));
            var added = tbl.rows().get(2);
            assertEquals(0, added.get("Active"));
            assertEquals(new BigDecimal("1.25"), added.get("Amount"));
            var modified = tbl.rows().getLast();
            var deleted = tbl.deletedRows().getFirst();
            assertEquals(DataRowState.Deleted, deleted.state());
            assertEquals("Deleted", deleted.getOriginal(tbl.findColumn("Note")));
            assertEquals("Changed", modified.getOriginal(tbl.findColumn("Note")));
            modified.set("Note", "Later");
            tbl.rejectChanges();
            assertEquals(List.of(unchanged, modified, deleted), tbl.rows());
            assertEquals("Changed", modified.get("Note"));
            assertFalse(tbl.hasChanges());
        }
    }
    /** The internal transition requires an existing baseline. */
    @Test
    void restrictsSetModified() {
        try (var tbl = new DataTable()) {
            tbl.addColumn(new DataColumn<>("Value", Integer.class));
            var row = tbl.newRow(1);
            assertThrows(IllegalStateException.class, row::setModified);
            tbl.addRow(row);
            assertThrows(IllegalStateException.class, row::setModified);
            row.acceptChanges();
            row.setModified();
            assertEquals(DataRowState.Modified, row.state());
            assertThrows(IllegalStateException.class, row::setModified);
            row.remove();
            assertThrows(IllegalStateException.class, row::setModified);
        }
    }
    /** Leaves pending deletions available while the caller restores related tables. */
    @Test
    void defersDeletesInPacketOrder() {
        try (var tbl = new MemTable("Item")) {
            tbl.addColumn(new DataColumn<>("Id", Long.class));
            var packet = packet(1);
            packet.deleted().add(packetRow(8, 2));
            packet.deleted().add(packetRow(8, 3));
            var pending = new ArrayList<DataRow>();
            tbl.beginDataLoad();
            try {
                packet.rowsTo(tbl, pending);
                assertEquals(3, tbl.rowCount());
                assertEquals(List.of(2L, 3L), pending.stream().map(row -> row.get("Id")).toList());
                assertTrue(pending.stream().allMatch(row -> row.state() == DataRowState.Unchanged));
                assertTrue(tbl.deletedRows().isEmpty());
                pending.forEach(DataRow::remove);
            } finally {
                tbl.endDataLoad();
            }
            assertEquals(pending, tbl.deletedRows());
            assertEquals(1L, tbl.currentRow().get("Id"));
        }
    }
    /** Ignores untrusted expression results and preserves a supplied temporary key. */
    @Test
    void computesValuesAndRespectsLoadOwnership() {
        try (var tbl = new MemTable("Item")) {
            tbl.addColumn(new DataColumn<>("Id", Long.class));
            tbl.addColumn(new DataColumn<>("Quantity", Integer.class));
            var colTotal = new DataColumn<>("Total", Integer.class);
            tbl.addColumn(colTotal);
            colTotal.setExpression("Quantity * 2");
            tbl.initializeAutoInc();
            var packet = new JsonDataTable();
            packet.rows().add(packetRow(4, -12, 3, "invalid calculated value"));
            packet.rowsTo(tbl);
            assertFalse(tbl.isLoadingData());
            assertEquals(-12L, tbl.currentRow().get("Id"));
            assertEquals(6, tbl.currentRow().get(colTotal));
            tbl.beginDataLoad();
            try {
                packet(10, 4, 0).rowsTo(tbl);
                assertTrue(tbl.isLoadingData());
                assertThrows(IllegalArgumentException.class, () -> packet(1).rowsTo(tbl));
                assertTrue(tbl.isLoadingData());
            } finally {
                tbl.endDataLoad();
            }
            assertEquals(8, tbl.rows().getLast().get(colTotal));
            assertThrows(IllegalArgumentException.class, () -> packet(1).rowsTo(tbl));
            assertFalse(tbl.isLoadingData());
        }
    }

    //  ● Conversions
    /** Supports .NET midnight dates, Java dates, Boolean storage and numeric text. */
    @Test
    void convertsDatesAndFlags() {
        try (var tbl = new DataTable()) {
            tbl.addColumn(new DataColumn<>("Day", LocalDate.class));
            tbl.addColumn(new DataColumn<>("Stamp", LocalDateTime.class));
            tbl.addColumn(new DataColumn<>("Flag", Boolean.class));
            tbl.addColumn(new DataColumn<>("Active", Long.class));
            tbl.addColumn(new DataColumn<>("Amount", Double.class));
            var packet = packet("2026-12-22T00:00:00", "2026-12-22T11:22:33.1234567", -1, true, "1.25");
            packet.rows().add(packetRow(2, "2026-12-23", "2026-12-24", "False", false, 3));
            packet.rowsTo(tbl);
            var first = tbl.rows().getFirst();
            assertEquals(LocalDate.of(2026, 12, 22), first.get("Day"));
            assertEquals(LocalDateTime.of(2026, 12, 22, 11, 22, 33, 123456700), first.get("Stamp"));
            assertEquals(true, first.get("Flag"));
            assertEquals(1L, first.get("Active"));
            assertEquals(1.25, first.get("Amount"));
            var last = tbl.rows().getLast();
            assertEquals(LocalDate.of(2026, 12, 23), last.get("Day"));
            assertEquals(LocalDate.of(2026, 12, 24).atStartOfDay(), last.get("Stamp"));
            assertEquals(false, last.get("Flag"));
            assertEquals(0L, last.get("Active"));
            assertEquals(3.0, last.get("Amount"));
        }
    }
    /** Packet metadata cannot override the destination schema or its column order. */
    @Test
    void usesDestinationColumns() {
        try (var tbl = new DataTable()) {
            tbl.addColumn(new DataColumn<>("Id", Long.class));
            tbl.addColumn(new DataColumn<>("Code", String.class));
            var packet = packet("42", 98);
            packet.columns().add(new JsonDataColumn(new DataColumn<>("Code", String.class)));
            packet.columns().add(new JsonDataColumn(new DataColumn<>("Id", Long.class)));
            packet.rowsTo(tbl);
            assertEquals(42L, tbl.rows().getFirst().get("Id"));
            assertEquals("98", tbl.rows().getFirst().get("Code"));
        }
    }

    //  ● Error boundaries
    /** Checks both lists completely before appending any row. */
    @Test
    void preflightsWidthsAndStates() {
        try (var tbl = new DataTable()) {
            tbl.addColumn(new DataColumn<>("Id", Long.class));
            var existing = tbl.addRow(5L);
            for (var bad : List.of(packetRow(2), packetRow(4, 1, 2), packetRow(8, 2),
                    packetRow(1, 3), packetRow(6, 4), packetRow(0, 5), packetRow(2, (Object[]) null))) {
                var packet = packet(1);
                packet.rows().add(bad);
                assertThrows(IllegalArgumentException.class, () -> packet.rowsTo(tbl));
            }
            var packet = packet(1);
            packet.deleted().add(packetRow(2, 3));
            assertThrows(IllegalArgumentException.class, () -> packet.rowsTo(tbl));
            packet.deleted().set(0, null);
            assertThrows(IllegalArgumentException.class, () -> packet.rowsTo(tbl));
            packet.setDeleted(null);
            packet.rows().add(null);
            assertThrows(IllegalArgumentException.class, () -> packet.rowsTo(tbl));
            packet.setRows(null);
            packet.rowsTo(tbl);
            assertEquals(List.of(existing), tbl.rows());
        }
    }
    /** Rejects conversion errors even in the final deletion before attaching active rows. */
    @Test
    void rejectsLossyIntegersAndInvalidEncodings() {
        try (var tbl = new DataTable()) {
            tbl.addColumn(new DataColumn<>("Id", Long.class));
            tbl.addColumn(new DataColumn<>("Count", Integer.class));
            tbl.addColumn(new DataColumn<>("Image", byte[].class));
            tbl.addColumn(new DataColumn<>("Day", LocalDate.class));
            for (var bad : List.of(packetRow(8, "9223372036854775808", 1, null, null),
                    packetRow(8, 1, 2147483648L, null, null), packetRow(8, 1, 1.5, null, null),
                    packetRow(8, "3.01", 1, null, null), packetRow(8, 1, 1, "%", null),
                    packetRow(8, 1, 1, null, "2026-02-29"))) {
                var packet = packet(1, 2, null, null);
                packet.deleted().add(bad);
                assertThrows(IllegalArgumentException.class, () -> packet.rowsTo(tbl));
                assertEquals(0, tbl.rowCount());
                assertTrue(tbl.deletedRows().isEmpty());
            }
        }
    }
    /** A later constraint failure does not roll back earlier insertions. */
    @Test
    void retainsRowsOnConstraintFailure() {
        try (var tbl = new DataTable()) {
            var colId = new DataColumn<>("Id", Long.class);
            colId.setAllowDbNull(false);
            tbl.addColumn(colId);
            var packet = packet(1);
            packet.rows().add(packetRow(4, (Object) null));
            assertThrows(NoNullAllowedException.class, () -> packet.rowsTo(tbl));
            assertEquals(1, tbl.rowCount());
            assertEquals(DataRowState.Unchanged, tbl.rows().getFirst().state());
        }
    }
}
