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

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** Verifies declarative field behavior independently of table construction. */
class FieldDefTest {
    //  ● Test data
    /** Creates a named field with the supplied logical type. */
    private static FieldDef field(DataFieldType type) {
        var field = new FieldDef();
        field.setName("Sample");
        return field.setDataType(type);
    }
    /** Checks validation and the storage value for a valid default. */
    private static void checkDefault(DataFieldType type, String text, Object expected) {
        var field = field(type).setDefaultValue(text);
        field.checkDescriptor();
        assertEquals(expected, field.parseDefaultValue());
    }
    /** Checks that a malformed default identifies the field. */
    private static void rejectDefault(DataFieldType type, String text) {
        var field = field(type).setDefaultValue(text);
        var failure = assertThrows(IllegalStateException.class, field::checkDescriptor);
        assertTrue(failure.getMessage().contains("Sample"));
    }

    //  ● Descriptor behavior
    /** Checks initial values and physical column naming rules. */
    @Test
    void defaultsAndValidation() {
        var field = new FieldDef();
        assertEquals(DataFieldType.String, field.dataType());
        assertTrue(field.isNullable());
        assertTrue(field.isNativeField());
        assertTrue(field.isBindable());
        assertFalse(field.isNoInsertOrUpdate());
        assertEquals(-1, field.maxLength());
        assertEquals(-1, field.decimals());
        assertEquals("General", field.group());
        assertThrows(IllegalStateException.class, field::checkDescriptor);
        field.setName("Code");
        assertEquals("Code", field.toolTip());
        field.checkDescriptor();
        assertThrows(IllegalStateException.class, field.setDataType(DataFieldType.None)::checkDescriptor);
        assertThrows(IllegalStateException.class, field.setDataType(null)::checkDescriptor);
        field.setDataType(DataFieldType.String);
        field.setName("Bad$Param");
        assertThrows(IllegalStateException.class, field::checkDescriptor);
        field.setFlags(FieldFlags.Extra).checkDescriptor();
        assertFalse(field.isNativeField());
    }
    /** Checks both overloads and independent UI, SQL and editor flags. */
    @Test
    void flagsAndNotifications() {
        var field = field(DataFieldType.Integer);
        var changes = new ArrayList<String>();
        field.addPropertyChangedListener(event -> changes.add(event.propertyName()));
        var flags = EnumSet.of(FieldFlags.ReadOnlyUI, FieldFlags.Required);
        field.setFlags(flags).addFlags(FieldFlags.None, FieldFlags.Required);
        flags.clear();
        field.flags().clear();
        assertTrue(field.isRequired());
        assertTrue(field.isReadOnlyUI());
        assertFalse(field.isNoInsertOrUpdate());
        assertEquals(List.of("flags", "isNativeField", "isNoInsertOrUpdate"), changes);
        field.addFlags(EnumSet.of(FieldFlags.NoInsertUpdate, FieldFlags.Boolean)).setMemo().setLargeMemo();
        assertTrue(field.isNativeField());
        assertTrue(field.isNoInsertOrUpdate());
        assertTrue(field.isBoolean());
        assertTrue(field.isInteger());
        assertTrue(field.isLargeMemo());
        assertFalse(field.isMemo());
        field.setMemo();
        assertFalse(field.isLargeMemo());
        assertTrue(field.isMemo());
        field.setFlags(FieldFlags.Hidden);
        assertFalse(field.isBindable());
        assertFalse(field(DataFieldType.Blob).isBindable());
        assertTrue(field(DataFieldType.TextBlob).isBindable());
    }
    /** Calculation declarations determine SQL eligibility without evaluating expressions. */
    @Test
    void computedFields() {
        var field = field(DataFieldType.Decimal);
        var changes = new ArrayList<String>();
        field.addPropertyChangedListener(event -> changes.add(event.propertyName()));
        field.setExpression("Quantity * Price");
        assertEquals(List.of("expression", "isNativeField", "isNoInsertOrUpdate"), changes);
        assertFalse(field.isNativeField());
        assertTrue(field.isNoInsertOrUpdate());
        field.checkDescriptor();
        assertThrows(IllegalStateException.class, field.setDefaultValue("1")::checkDescriptor);
        field.setExpression(" ").checkDescriptor();
        assertTrue(field.isNativeField());
    }
    /** Snapshot columns must be physical, writable and qualified by one alias. */
    @Test
    void snapshots() {
        var field = field(DataFieldType.String).setSnapshotOf(" Product . Name ");
        field.checkDescriptor();
        assertEquals(new FieldDef.SnapshotSource("Product", "Name"), field.getSnapshotSource());
        assertThrows(IllegalStateException.class, field.setFlags(FieldFlags.Extra)::checkDescriptor);
        assertThrows(IllegalStateException.class, field.setFlags(FieldFlags.NoInsertUpdate)::checkDescriptor);
        field.setFlags();
        for (String invalid : List.of("Name", ".Name", "Product.", "x.y.z")) {
            assertThrows(IllegalStateException.class, field.setSnapshotOf(invalid)::checkDescriptor);
        }
        assertThrows(IllegalArgumentException.class, field.setSnapshotOf("Bad Alias.Name")::checkDescriptor);
    }
    /** Restricts display modes to compatible logical types. */
    @Test
    void displayModes() {
        var field = field(DataFieldType.DateTime);
        for (var mode : DateTimeDisplayMode.values()) {
            field.setDateTimeDisplayMode(mode).checkDescriptor();
        }
        field.setDataType(DataFieldType.Date).setDateTimeDisplayMode(DateTimeDisplayMode.DateOnly).checkDescriptor();
        assertThrows(IllegalStateException.class, field.setDateTimeDisplayMode(DateTimeDisplayMode.TimeOnly)::checkDescriptor);
        assertThrows(IllegalStateException.class, field.setDataType(DataFieldType.String)::checkDescriptor);
    }

    //  ● Typed defaults
    /** Parses invariant values and preserves literal text and decimal scale. */
    @Test
    void parsesDefaults() {
        checkDefault(DataFieldType.String, "", "");
        checkDefault(DataFieldType.TextBlob, "EmptyString", "EmptyString");
        checkDefault(DataFieldType.Integer, "-42", -42);
        checkDefault(DataFieldType.Int64, "2147483648", 2147483648L);
        checkDefault(DataFieldType.Decimal, "1234.50", new BigDecimal("1234.50"));
        checkDefault(DataFieldType.Decimal_, "+.75", new BigDecimal("0.75"));
        checkDefault(DataFieldType.Double, "1.5", 1.5);
        checkDefault(DataFieldType.Boolean, "TRUE", 1);
        checkDefault(DataFieldType.Boolean, "False", 0);
        checkDefault(DataFieldType.Date, "2026-11-24", LocalDate.of(2026, 11, 24));
        checkDefault(DataFieldType.DateTime, "2026-11-24T14:30:00.1234567",
                LocalDateTime.of(2026, 11, 24, 14, 30, 0, 123456700));
    }
    /** Rejects invalid dates, local formats, overflow and unsupported literals. */
    @Test
    void rejectsMalformedDefaults() {
        rejectDefault(DataFieldType.Blob, "");
        rejectDefault(DataFieldType.Integer, "1.5");
        rejectDefault(DataFieldType.Integer, "2147483648");
        rejectDefault(DataFieldType.Double, "1e2");
        rejectDefault(DataFieldType.Double, "9".repeat(400));
        rejectDefault(DataFieldType.Decimal, "1,5");
        rejectDefault(DataFieldType.Boolean, "1");
        rejectDefault(DataFieldType.Date, "2026-02-29");
        rejectDefault(DataFieldType.Date, "24/11/2026");
        rejectDefault(DataFieldType.DateTime, "2026-11-24T14:30:00Z");
        rejectDefault(DataFieldType.DateTime, "2026-11-24T14:30:00.12345678");
    }

    //  ● JSON
    /** Implicit title keys must still follow a renamed field after deserialization. */
    @Test
    void preservesDeclaredTitleAndFlags() {
        var field = field(DataFieldType.String).setNullable(false).setAlias("Display")
                .setMaxLength(80).setFlags(FieldFlags.Extra, FieldFlags.NoInsertUpdate);
        String json = Json.serialize(field);
        var values = Json.deserialize(json, Map.class);
        assertFalse(values.containsKey("TitleKey"));
        assertFalse(values.containsKey("DateTimeDisplayMode"));
        assertEquals(false, values.get("IsNullable"));
        assertEquals("NoInsertUpdate, Extra", values.get("Flags"));
        var copy = Json.deserialize(json, FieldDef.class);
        copy.setName("NewName");
        assertEquals("NewName", copy.titleKey());
        assertEquals(field.flags(), copy.flags());
        assertFalse(copy.isNullable());
        assertEquals(80, copy.maxLength());
        assertEquals("Display", copy.alias());
        field.setTitleKey("Explicit");
        field.setDataType(DataFieldType.DateTime).setDateTimeDisplayMode(DateTimeDisplayMode.TimeOnly);
        Json.populateObject(copy, Json.serialize(field));
        assertEquals("Explicit", copy.titleKey());
        assertEquals(DateTimeDisplayMode.TimeOnly, copy.dateTimeDisplayMode());
        copy.clear();
        assertTrue(copy.isTitleKeyEmpty());
        assertTrue(copy.isNullable());
        assertEquals(DateTimeDisplayMode.Default, copy.dateTimeDisplayMode());
        assertEquals("None", copy.jsonFlags());
    }

    //  ● Registry references
    /** Resolves both names case-insensitively and validates the referenced definitions. */
    @Test
    void checksRegisteredReferences() {
        String name = "FieldDefCountry";
        var field = field(DataFieldType.Int64).setLookupSource("fielddefcountry");
        assertThrows(IllegalStateException.class, field::checkDescriptor);
        var lookup = DataRegistry.addLookup(name);
        try {
            lookup.setClassName("MissingSource");
            assertThrows(IllegalStateException.class, field::checkDescriptor);
            lookup.setClassName(null).setTableName("Countries");
            field.checkDescriptor();
            field.setLocator("FIELDDEFCOUNTRY");
            assertThrows(IllegalStateException.class, field::checkDescriptor);
            var locator = DataRegistry.addLocator(name);
            try {
                locator.add("Id", DataFieldType.Int64);
                locator.add("Name", DataFieldType.None);
                locator.addResultFields("Id", "Name");
                assertThrows(IllegalStateException.class, field::checkDescriptor);
                locator.add("Name");
                field.checkDescriptor();
            } finally {
                DataRegistry.locators().remove(locator);
            }
        } finally {
            DataRegistry.lookups().remove(lookup);
        }
    }
}
