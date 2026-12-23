/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.tests.fx;

import org.junit.jupiter.api.Test;
import tripous.Json;
import tripous.Sys;
import tripous.data.AggregateType;
import tripous.data.DataColumn;
import tripous.data.FieldDef;
import tripous.data.FieldFlags;
import tripous.desktop.fx.GridColumnDef;
import tripous.desktop.fx.HorizontalAlignment;
import tripous.desktop.fx.ListSortDirection;

import java.io.IOException;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises desktop grid metadata without constructing JavaFX controls. */
class GridColumnDefTest {
    //  ● Schema
    /** A descriptor can be populated in any order, including before binding to a table. */
    @Test
    void defaultsWithoutType() {
        var def = new GridColumnDef();
        assertNull(def.dataType());
        assertNull(def.underlyingType());
        assertFalse(def.isNullable());
        assertFalse(def.isNumeric());
        assertFalse(def.isString());
        assertFalse(def.isBool());
        assertFalse(def.isDateTime());
        assertFalse(def.isReadOnly());
        assertFalse(def.hasLookup());
        assertEquals("", def.displayFormat());
        assertEquals("", def.editFormat());
        assertEquals(HorizontalAlignment.Left, def.alignment());
        assertEquals(0, def.visibleIndex());
        assertEquals(-1, def.groupIndex());
        assertEquals(-1, def.sortIndex());
        assertEquals(ListSortDirection.Ascending, def.sortDirection());
        assertEquals(AggregateType.None, def.aggregate());
        def.setSourceAllowsNull(true);
        assertTrue(def.isNullable());
        def.setDataType(String.class);
        assertTrue(def.isString());
        def.setDataType(Boolean.class);
        assertTrue(def.isBool());
        assertFalse(def.isString());
        def.setDataType(null);
        assertFalse(def.isBool());
        assertTrue(def.isNullable());
    }
    /** Either the source or the field may prohibit edits. */
    @Test
    void combinesReadOnlyPolicies() {
        var col = new DataColumn<>("Id", Integer.class);
        col.setAllowDbNull(false);
        var field = new FieldDef();
        field.setName("CustomerId");
        field.setTitleKey("Customer");
        field.setLookupSource("Customers").setDisplayFormat("0000").setEditFormat("000");
        for (boolean readOnly : List.of(false, true)) {
            col.setReadOnly(readOnly);
            var plain = GridColumnDef.from(col);
            assertEquals(readOnly, plain.isReadOnly());
            assertEquals("0", plain.displayFormat());
            assertEquals("", plain.editFormat());
            assertFalse(plain.hasLookup());
            for (boolean restricted : List.of(false, true)) {
                field.setFlags(restricted ? FieldFlags.ReadOnly : FieldFlags.None);
                var def = GridColumnDef.from(col, field);
                assertEquals(readOnly || restricted, def.isReadOnly());
                assertEquals("Id", def.fieldName());
                assertEquals("Customer", def.titleKey());
                assertEquals(Integer.class, def.underlyingType());
                assertFalse(def.sourceAllowsNull());
                assertTrue(def.hasLookup());
                assertEquals("Customers", def.lookupSource());
                assertEquals("0000", def.displayFormat());
                assertEquals("000", def.editFormat());
                assertFalse(def.setLookupSource("  ").hasLookup());
            }
        }
    }

    //  ● Formatting
    /** Integer keys use whole numbers while other types use the current application formats. */
    @Test
    void choosesTypeDefaults() {
        var def = new GridColumnDef();
        for (var type : List.of(byte.class, Short.class, int.class, Long.class, BigInteger.class)) {
            def.setDataType(type);
            assertTrue(def.isNumeric());
            assertEquals("0", def.displayFormat());
            assertEquals("", def.editFormat());
        }
        for (var type : List.of(Float.class, double.class, BigDecimal.class)) {
            def.setDataType(type);
            assertTrue(def.isNumeric());
            assertEquals(Sys.settings().numericFormat(), def.displayFormat());
            assertEquals("", def.editFormat());
        }
        def.setDataType(LocalDate.class);
        assertFalse(def.isNumeric());
        assertTrue(def.isDateTime());
        assertEquals(Sys.settings().dateFormat(), def.displayFormat());
        assertEquals(def.displayFormat(), def.editFormat());
        def.setDataType(LocalDateTime.class);
        assertEquals(Sys.settings().dateTimeFormat(), def.displayFormat());
        assertEquals(def.displayFormat(), def.editFormat());
        def.setDisplayFormat("custom").setEditFormat("edit");
        assertEquals("custom", def.displayFormat());
        assertEquals("edit", def.editFormat());
        def.setDisplayFormat(" ").setEditFormat(null);
        assertEquals(Sys.settings().dateTimeFormat(), def.displayFormat());
        assertEquals(def.displayFormat(), def.editFormat());
    }

    //  ● Transfers
    /** Reads metadata emitted by C# without a runtime type and compares the complete JSON object. */
    @Test
    void readsCSharpColumn() throws IOException {
        String text;
        try (var stream = getClass().getResourceAsStream("/csharp/grid-column-def.json")) {
            assertNotNull(stream);
            text = new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        }
        var def = Json.deserialize(text, GridColumnDef.class);
        assertNull(def.dataType());
        assertTrue(def.isNullable());
        assertEquals("Amount", def.fieldName());
        assertEquals("Amounts", def.lookupSource());
        assertTrue(def.isReadOnly());
        assertEquals(AggregateType.Sum, def.aggregate());
        assertEquals(HorizontalAlignment.Right, def.alignment());
        assertEquals(ListSortDirection.Descending, def.sortDirection());
        def.setDataType(BigDecimal.class);
        assertTrue(def.isNumeric());
        assertEquals(Json.deserialize(text, Map.class), Json.deserialize(Json.serialize(def), Map.class));
    }
    /** Local copies keep their runtime type and continue to resolve implicit formats. */
    @Test
    void copiesAndClears() {
        var def = GridColumnDef.from(new DataColumn<>("Quantity", Integer.class));
        assertTrue(def.isNullable());
        var copy = def.clone();
        assertEquals(Integer.class, copy.dataType());
        assertTrue(copy.isNullable());
        copy.setDataType(LocalDate.class);
        assertEquals(Sys.settings().dateFormat(), copy.displayFormat());
        assertEquals("0", def.displayFormat());
        copy.clear();
        assertNull(copy.dataType());
        assertFalse(copy.isNullable());
        assertEquals("", copy.displayFormat());
    }
    /** Checks the external enum values independently of Java declaration order. */
    @Test
    void enumValues() {
        assertEquals(HorizontalAlignment.Stretch, HorizontalAlignment.fromValue(0));
        assertEquals(HorizontalAlignment.Left, HorizontalAlignment.fromValue(1));
        assertEquals(HorizontalAlignment.Center, HorizontalAlignment.fromValue(2));
        assertEquals(HorizontalAlignment.Right, HorizontalAlignment.fromValue(3));
        assertEquals(ListSortDirection.Ascending, ListSortDirection.fromValue(0));
        assertEquals(ListSortDirection.Descending, ListSortDirection.fromValue(1));
        assertThrows(IllegalArgumentException.class, () -> HorizontalAlignment.fromValue(4));
        assertThrows(IllegalArgumentException.class, () -> ListSortDirection.fromValue(-1));
        var def = Json.deserialize("{\"Alignment\":2,\"SortDirection\":1}", GridColumnDef.class);
        assertEquals(HorizontalAlignment.Center, def.alignment());
        assertEquals(ListSortDirection.Descending, def.sortDirection());
    }
    /** A repeated assignment does not notify listeners twice. */
    @Test
    void notifiesChanges() {
        var def = new GridColumnDef();
        var changes = new ArrayList<String>();
        def.addPropertyChangedListener(event -> changes.add(event.propertyName()));
        for (int i = 0; i < 2; i++) {
            def.setDataType(Long.class).setSourceAllowsNull(true).setReadOnly(true)
                    .setAlignment(HorizontalAlignment.Right).setDisplayFormat("D").setEditFormat("E")
                    .setVisibleIndex(1).setGroupIndex(0).setSortIndex(0)
                    .setSortDirection(ListSortDirection.Descending).setAggregate(AggregateType.Count)
                    .setLookupSource("Customers");
        }
        assertEquals(List.of("dataType", "sourceAllowsNull", "isReadOnly", "alignment", "displayFormat",
                "editFormat", "visibleIndex", "groupIndex", "sortIndex", "sortDirection", "aggregate",
                "lookupSource"), changes);
    }
}
