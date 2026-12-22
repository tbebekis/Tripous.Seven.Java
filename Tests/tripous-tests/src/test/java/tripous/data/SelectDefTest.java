/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tripous.Json;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises named queries, presentation flags and SELECT metadata consumers. */
class SelectDefTest {
    //  ● Test data
    /** Builds an empty table with declared types for SQLite metadata inspection. */
    private static SqlStore createStore(Path folder) throws SQLException {
        var info = new DbConnectionInfo();
        info.setConnectionString("Database=" + folder.resolve("filters.db"));
        var store = new SqlStore(info);
        store.execSql("create table Customer (Id integer, Name text, City varchar(256), Amount integer, "
                + "Active integer, Description varchar(257), Code blob, Remarks text, NativeFlag boolean)");
        return store;
    }
    /** Reads a SELECT collection serialized by the C# Tripous library. */
    private static SelectDefs readFixture() throws IOException {
        try (var stream = SelectDefTest.class.getResourceAsStream("/csharp/selects.json")) {
            assertNotNull(stream);
            return Json.deserialize(new String(stream.readAllBytes(), StandardCharsets.UTF_8), SelectDefs.class);
        }
    }

    //  ● Descriptor validation
    /** SQL may be supplied by a stock table consumer. Filters require declarations only. */
    @Test
    void checksDeclarationsWithoutDatabaseAccess() {
        var select = new SelectDef();
        assertNull(select.sqlText());
        assertTrue(select.useFilters());
        assertThrows(IllegalStateException.class, select::checkDescriptor);
        select.setName("Customer");
        select.checkDescriptor();
        var filter = select.addFilter("Enabled", "Active", DataFieldType.Boolean, BoolOp.And, ConditionOp.Between);
        assertThrows(IllegalStateException.class, select::checkDescriptor);
        filter.setConditionOp(ConditionOp.Equal);
        select.checkDescriptor();
        assertNull(filter.value());
    }
    /** Both existing and newly constructed definitions use the list's duplicate policy. */
    @Test
    void registersSelectsAndFilters() {
        var list = new SelectDefs();
        var select = list.add("Default", "select Name from Customer", "All customers");
        var stock = new SelectDef();
        stock.setName("Country");
        list.add(stock);
        assertSame(select, list.get("DEFAULT"));
        assertSame(stock, list.get(1));
        assertEquals("All customers", select.titleKey());
        assertThrows(IllegalStateException.class, () -> list.add("default", null));
        assertEquals(BoolOp.And, select.addFilter("Code").boolOp());
        assertEquals("City", select.addFilter("Town", "City").fieldName());
        var filter = select.addFilter("Customer", "Name", DataFieldType.String, BoolOp.Or,
                ConditionOp.Contains, "Customer name");
        assertEquals("Customer name", filter.titleKey());
        assertEquals(BoolOp.Or, filter.boolOp());
        assertEquals(ConditionOp.Contains, filter.conditionOp());
        assertThrows(IllegalStateException.class, () -> select.addFilter("customer"));
    }
    /** A Boolean field flag overrides integer storage when registering a filter. */
    @Test
    void addsFieldFilters() {
        var select = new SelectDef();
        var field = new FieldDef();
        field.setName("Enabled");
        field.setTitleKey("Is active");
        field.setDataType(DataFieldType.Integer).addFlags(FieldFlags.Boolean);
        var filter = select.addFilter(field);
        assertEquals(DataFieldType.Boolean, filter.filterDataType());
        assertEquals("Enabled", filter.fieldName());
        assertEquals("Is active", filter.titleKey());
        assertEquals(BoolOp.And, filter.boolOp());
        assertEquals(ConditionOp.Equal, filter.conditionOp());
        var amount = new FieldDef();
        amount.setName("Amount");
        amount.setDataType(DataFieldType.Decimal);
        assertEquals(DataFieldType.Decimal, select.addFilter(amount).filterDataType());
    }
    /** SQL changes and replacement of the collection notify once per change. */
    @Test
    void publishesPropertyChanges() {
        var select = new SelectDef();
        var changes = new ArrayList<String>();
        select.addPropertyChangedListener(event -> changes.add(event.propertyName()));
        var filters = new SqlFilterDefs();
        select.setSqlText("select 1").setSqlText("select 1").setFilterDefs(filters).setFilterDefs(filters);
        assertSame(filters, select.filterDefs());
        assertEquals(List.of("sqlText", "filterDefs"), changes);
        select.setFilterDefs(null);
        assertTrue(select.filterDefs().isEmpty());
    }

    //  ● Presentation
    /** Checks all 1024 combinations against the C# bit layout. */
    @Test
    void columnTypeMasks() {
        assertEquals(0, DataColumnType.toMask(DataColumnType.none()));
        assertEquals(1023, DataColumnType.toMask(DataColumnType.all()));
        assertEquals(1, DataColumnType.Text.value());
        assertEquals(512, DataColumnType.Lookup.value());
        for (int mask = 0; mask <= 1023; mask++) {
            assertEquals(mask, DataColumnType.toMask(DataColumnType.fromMask(mask)));
        }
        assertThrows(IllegalArgumentException.class, () -> DataColumnType.fromMask(-1));
        assertThrows(IllegalArgumentException.class, () -> DataColumnType.fromMask(1024));
    }
    /** Keys retain the first spelling through updates and supplied sets are copied by the setter. */
    @Test
    void mapsUseOutputNames() {
        var select = new SelectDef();
        select.setDisplayLabels(Map.of("Amount", "Amount label"));
        select.displayLabels().put("AMOUNT", "Total");
        assertEquals("Total", select.displayLabels().get("amount"));
        assertEquals("Amount", select.displayLabels().keySet().iterator().next());
        var types = EnumSet.of(DataColumnType.Decimal, DataColumnType.Currency);
        select.setColumnTypes(Map.of("Amount", types));
        types.clear();
        assertEquals("Decimal, Currency", select.jsonColumnTypes().get("amount"));
        assertSame(select, select.setColumnType("AMOUNT", DataColumnType.Integer));
        assertEquals(EnumSet.of(DataColumnType.Integer), select.columnTypes().get("amount"));
        assertEquals("Amount", select.columnTypes().keySet().iterator().next());
        assertThrows(IllegalArgumentException.class, () -> select.setJsonColumnTypes(Map.of("Other", "Date, Bad")));
        assertEquals("Integer", select.jsonColumnTypes().get("Amount"));
    }
    /** Verifies C# flags and optional SQL, including case-insensitive lookup after a second load. */
    @Test
    void roundTripsCSharpDefinitions() throws IOException {
        var list = readFixture();
        list.checkDescriptors();
        list.get("Customers").filterDefs().get("Enabled").setValue(1);
        String json = Json.serialize(list);
        var select = Json.deserialize(json, SelectDefs.class).get("customers");
        assertEquals("Is active", select.displayLabels().get("ACTIVE"));
        assertEquals(EnumSet.of(DataColumnType.Boolean), select.columnTypes().get("active"));
        assertEquals(EnumSet.of(DataColumnType.Text, DataColumnType.Lookup), select.columnTypes().get("name"));
        assertEquals(DataColumnType.none(), select.columnTypes().get("Code"));
        assertEquals("Text, Lookup", select.jsonColumnTypes().get("Name"));
        assertEquals("None", select.jsonColumnTypes().get("Code"));
        assertNull(select.filterDefs().get("Enabled").value());
        assertFalse(list.get("Country").useFilters());
        assertNull(list.get("Country").sqlText());
    }
    /** Assignment, cloning and clearing keep maps and nested filters independent. */
    @Test
    void copiesAndClears() throws IOException {
        var source = readFixture().get(0);
        var copy = source.clone();
        copy.columnTypes().get("Name").clear();
        copy.displayLabels().clear();
        copy.filterDefs().get(0).setFieldName("Other");
        assertEquals("Text, Lookup", source.jsonColumnTypes().get("Name"));
        assertEquals("Is active", source.displayLabels().get("Active"));
        assertEquals("Active", source.filterDefs().get(0).fieldName());
        copy.assign(source);
        assertEquals(source.columnTypes(), copy.columnTypes());
        assertNotSame(source.filterDefs(), copy.filterDefs());
        copy.clear();
        assertTrue(copy.filterDefs().isEmpty());
        assertTrue(copy.displayLabels().isEmpty());
        assertTrue(copy.columnTypes().isEmpty());
        assertTrue(copy.useFilters());
        assertNull(copy.sqlText());
    }

    //  ● SELECT metadata
    /** Suggestions honor aliases, the length boundary, unknown types and existing declarations. */
    @Test
    void suggestsFiltersFromMetadata(@TempDir Path folder) throws SQLException {
        var store = createStore(folder);
        var select = new SelectDef().setSqlText("select Id, City, Name as nAmE, Amount, Description, "
                + "Code, Remarks, Id+1 as Price, Active as Customer from Customer where Id=:Id");
        var original = select.addFilter("Existing");
        var filters = select.defineFilters(store, new SqlParams().add("Id", 1));
        assertEquals(List.of("nAmE", "Amount", "City", "Customer"), filters.stream().map(SqlFilterDef::name).toList());
        assertEquals(DataFieldType.Int64, filters.get("Customer").filterDataType());
        assertEquals(DataFieldType.String, filters.get("City").filterDataType());
        assertEquals("nAmE", filters.get("name").titleKey());
        assertEquals(1, select.filterDefs().size());
        assertSame(original, select.filterDefs().get(0));
        select.setSqlText("select Name, City, Amount from Customer");
        assertEquals(3, select.defineFilters(store).size());
        select.setSqlText("select Name, City as Name from Customer");
        assertThrows(IllegalStateException.class, () -> select.defineFilters(store));
    }
    /** Retains all twelve historical output names in suggestion order. */
    @Test
    void recognizesAvalonNames(@TempDir Path folder) throws SQLException {
        var store = createStore(folder);
        var select = new SelectDef().setSqlText("select Name as Code, Name, Name as Description, Name as LastName, "
                + "Name as FirstName, Name as Product, Name as Customer, Name as Country, City, "
                + "Name as Date, Amount, Amount as Price from Customer");
        var filters = select.defineFilters(store);
        assertEquals(List.of("Name", "Amount", "City", "Code", "Country", "Customer", "Date", "Description",
                "FirstName", "LastName", "Price", "Product"), filters.stream().map(SqlFilterDef::name).toList());
        filters.checkDescriptors();
        assertTrue(select.filterDefs().isEmpty());
    }
    /** Checks the final name component and reports missing and non-integer output columns. */
    @Test
    void validatesBooleanColumns(@TempDir Path folder) throws SQLException {
        var store = createStore(folder);
        var select = new SelectDefs().add("Customers", "select Active as IsActive, Name, NativeFlag from Customer");
        var filter = select.addFilter("Enabled", "X.isactive", DataFieldType.Boolean);
        select.validateBooleanFilterTypes(store);
        filter.setFieldName("Name");
        assertTrue(assertThrows(IllegalStateException.class, () -> select.validateBooleanFilterTypes(store))
                .getMessage().contains("requires an integer"));
        filter.setFieldName("NativeFlag");
        assertThrows(IllegalStateException.class, () -> select.validateBooleanFilterTypes(store));
        filter.setFieldName("Missing");
        assertTrue(assertThrows(IllegalStateException.class, () -> select.validateBooleanFilterTypes(store))
                .getMessage().contains("absent"));
        var supplied = new SqlFilterDefs();
        supplied.add("IsActive", null, DataFieldType.Boolean);
        select.setSqlText("select Active as IsActive from Customer where Id=:Id");
        select.validateBooleanFilterTypes(store, supplied, new SqlParams().add("Id", 1));
    }
    /** No database query is needed when the selected collection has no Boolean filters. */
    @Test
    void skipsUnusedMetadata() throws SQLException {
        var store = new SqlStore(new DbConnectionInfo());
        var select = new SelectDef().setSqlText("invalid SQL");
        select.addFilter("Name");
        select.validateBooleanFilterTypes(store);
        select.addFilter("Active", null, DataFieldType.Boolean);
        select.validateBooleanFilterTypes(store, new SqlFilterDefs());
    }
}
