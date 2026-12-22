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

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** Verifies filter declarations independently of SQL formatting. */
class SqlFilterDefTest {
    //  ● Operators
    /** Confirms the numeric codes and JSON names used by C#. */
    @Test
    void operatorCodesAndNames() {
        assertArrayEquals(new int[]{0, 1, 2, 4, 8}, Arrays.stream(BoolOp.values()).mapToInt(BoolOp::value).toArray());
        assertArrayEquals(new int[]{0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13},
                Arrays.stream(ConditionOp.values()).mapToInt(ConditionOp::value).toArray());
        assertEquals("\"AndNot\"", Json.serialize(BoolOp.AndNot));
        assertEquals("\"Null\"", Json.serialize(ConditionOp.Null));
    }
    /** Direct construction and adding an existing instance retain Or. */
    @Test
    void standaloneDefaults() {
        var filter = new SqlFilterDef();
        assertThrows(IllegalStateException.class, filter::checkDescriptor);
        filter.setName("Customer");
        filter.checkDescriptor();
        assertEquals("Customer", filter.fieldName());
        assertEquals(DataFieldType.String, filter.filterDataType());
        assertEquals(BoolOp.Or, filter.boolOp());
        assertEquals(ConditionOp.Equal, filter.conditionOp());
        var filters = new SqlFilterDefs();
        filters.add(filter);
        assertEquals(BoolOp.Or, filters.get(0).boolOp());
        filter.setFieldName(" ").setBoolOp(BoolOp.And).setConditionOp(ConditionOp.In);
        filter.setName("City");
        filter.setBoolOp(BoolOp.None).setConditionOp(ConditionOp.None);
        assertEquals("City", filter.fieldName());
        assertEquals(BoolOp.Or, filter.boolOp());
        assertEquals(ConditionOp.Equal, filter.conditionOp());
    }
    /** Named addition uses And and preserves spelling and descriptor order. */
    @Test
    void listDefaultsAndLookup() {
        var filters = new SqlFilterDefs();
        var first = filters.add("Name");
        assertEquals(BoolOp.And, first.boolOp());
        assertEquals(ConditionOp.Equal, first.conditionOp());
        assertSame(first, filters.get("NAME"));
        assertEquals("Name", first.name());
        assertThrows(IllegalStateException.class, () -> filters.add("name"));
        var second = filters.add("Level", "LogLevel", DataFieldType.Integer, BoolOp.OrNot, ConditionOp.Greater, "Severity");
        assertSame(second, filters.get(1));
        assertEquals("LogLevel", second.fieldName());
        assertEquals("Severity", second.titleKey());
        assertEquals(DataFieldType.Integer, second.filterDataType());
        assertEquals(BoolOp.OrNot, second.boolOp());
        assertEquals(ConditionOp.Greater, second.conditionOp());
        filters.checkDescriptors();
    }

    //  ● Validation
    /** Checks all logical types and the Boolean equality restriction. */
    @Test
    void validatesTypesAndOperators() {
        var filters = new SqlFilterDefs();
        var filter = filters.add("Active");
        for (var type : DataFieldType.values()) {
            filter.setFilterDataType(type);
            switch (type) {
                case None, Blob, TextBlob -> assertThrows(IllegalStateException.class, filters::checkDescriptors);
                default -> filters.checkDescriptors();
            }
        }
        filter.setFilterDataType(null);
        assertThrows(IllegalStateException.class, filter::checkDescriptor);
        filter.setFilterDataType(DataFieldType.Boolean).setConditionOp(ConditionOp.NotEqual);
        assertThrows(IllegalStateException.class, filter::checkDescriptor);
        filter.setConditionOp(null);
        assertThrows(IllegalStateException.class, filter::checkDescriptor);
        filter.setConditionOp(ConditionOp.Equal).setBoolOp(null);
        assertThrows(IllegalStateException.class, filter::checkDescriptor);
    }
    /** Checks ordinary, null and range conditions separately from descriptor validation. */
    @Test
    void checksRequiredValues() {
        var filter = new SqlFilterDefs().add("Amount", null, DataFieldType.Integer);
        filter.checkDescriptor();
        assertThrows(IllegalStateException.class, filter::checkDescriptorWithValues);
        filter.setConditionOp(ConditionOp.Null).checkDescriptorWithValues();
        filter.setConditionOp(ConditionOp.Between).setValue(0);
        assertThrows(IllegalStateException.class, filter::checkDescriptorWithValues);
        filter.setValue2(10).checkDescriptorWithValues();
        filter.setValue(null);
        assertThrows(IllegalStateException.class, filter::checkDescriptorWithValues);
        filter.setConditionOp(ConditionOp.Equal).setValue(0).checkDescriptorWithValues();
    }
    /** In accepts arrays and iterables. The formatter checks for empty input. */
    @Test
    void checksCollectionShape() {
        var filter = new SqlFilterDefs().add("City").setConditionOp(ConditionOp.In);
        filter.setValue("Athens");
        assertThrows(IllegalStateException.class, filter::checkDescriptorWithValues);
        filter.setValue(42);
        assertThrows(IllegalStateException.class, filter::checkDescriptorWithValues);
        filter.setValue(List.of("Athens")).checkDescriptorWithValues();
        filter.setValue(new String[]{"Athens"}).checkDescriptorWithValues();
        filter.setValue(new int[0]).checkDescriptorWithValues();
        filter.setValue((Iterable<String>) () -> fail("Validation consumed the input")).checkDescriptorWithValues();
    }

    //  ● Descriptor state
    /** Only descriptor changes raise property notifications. */
    @Test
    void notifiesOncePerChange() {
        var filter = new SqlFilterDefs().add("Price");
        var changes = new ArrayList<String>();
        filter.addPropertyChangedListener(event -> changes.add(event.propertyName()));
        for (int i = 0; i < 2; i++) {
            filter.setFieldName("Cost").setFilterDataType(DataFieldType.Decimal)
                    .setBoolOp(BoolOp.AndNot).setConditionOp(ConditionOp.Between).setValue(i).setValue2(10);
        }
        assertEquals(List.of("fieldName", "filterDataType", "boolOp", "conditionOp"), changes);
    }
    /** JSON carries the declarations alone, including when loading a concrete list. */
    @Test
    void roundTripsWithoutRuntimeValues() {
        var filters = new SqlFilterDefs();
        var filter = filters.add("Year", "LogYear", DataFieldType.Integer, BoolOp.Or, ConditionOp.Between, "Period");
        filter.setValue(2025).setValue2(2026);
        String json = Json.serialize(filters);
        var properties = Json.deserialize(Json.serialize(filter), Map.class);
        assertFalse(properties.containsKey("Value"));
        assertFalse(properties.containsKey("Value2"));
        var copy = Json.deserialize(json, SqlFilterDefs.class).get("year");
        copy.checkDescriptor();
        assertEquals("LogYear", copy.fieldName());
        assertEquals("Period", copy.titleKey());
        assertEquals(DataFieldType.Integer, copy.filterDataType());
        assertEquals(BoolOp.Or, copy.boolOp());
        assertEquals(ConditionOp.Between, copy.conditionOp());
        assertNull(copy.value());
        assertNull(copy.value2());
        assertEquals(2025, filter.value());
        assertEquals(2026, filter.value2());
    }
}
