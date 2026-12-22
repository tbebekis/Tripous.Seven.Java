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
import tripous.TripousRuntimeException;

import java.util.EnumSet;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises table descriptors independently of SQL generation. */
class TableDefTest {
    //  ● Fixtures
    /** Creates a root table with a fixed key type. */
    private static TableDef customer() {
        var table = new TableDef();
        table.setName("Customer");
        table.addIntegerId();
        return table;
    }

    //  ● Declaration
    /** Key helpers preserve the configured default and protect only the UI. */
    @Test
    void addsKeys() {
        var previous = DbConfig.defaultPrimaryKeyType();
        try {
            DbConfig.setDefaultPrimaryKeyType(DataFieldType.Int64);
            var table = new TableDef();
            table.setKeyField("Code");
            var key = table.addId();
            assertEquals("Code", key.name());
            assertEquals(DataFieldType.Int64, key.dataType());
            assertEquals(-1, key.maxLength());
            assertEquals(EnumSet.of(FieldFlags.Required, FieldFlags.Hidden, FieldFlags.ReadOnlyUI), key.flags());
            assertFalse(key.isReadOnly());
            var flags = EnumSet.of(FieldFlags.Hidden);
            var other = table.addId("Other", DataFieldType.String, flags, 24);
            assertEquals(24, other.maxLength());
            assertEquals("Other", table.keyField());
            assertFalse(other.isRequired());
            assertTrue(other.isReadOnlyUI());
            assertEquals(EnumSet.of(FieldFlags.Hidden), flags);
            assertThrows(IllegalArgumentException.class, () -> table.addId("Bad", DataFieldType.Boolean));
            assertEquals("Other", table.keyField());
            assertEquals(40, new TableDef().addStringId().maxLength());
            assertEquals(DataFieldType.Int64, new TableDef().addInt64Id().dataType());
        } finally {
            DbConfig.setDefaultPrimaryKeyType(previous);
        }
    }
    /** The complete overload keeps the C# parameter order. */
    @Test
    void addsFields() {
        var table = customer();
        var field = table.addField("Price", DataFieldType.Decimal, -1, EnumSet.of(FieldFlags.Required),
                "Sales", "UnitPrice", "Amount", 3, "Prices", "PriceLocator");
        assertSame(table, field.tableDef());
        assertSame(field, table.getField("PRICE"));
        assertTrue(field.isRequired());
        assertEquals("Sales", field.group());
        assertEquals("UnitPrice", field.titleKey());
        assertEquals("Amount", field.alias());
        assertEquals(3, field.decimals());
        assertEquals("Prices", field.lookupSource());
        assertEquals("PriceLocator", field.locator());
        assertEquals(96, table.addString("Name").maxLength());
        assertTrue(table.addBoolean("Active").flags().contains(FieldFlags.Boolean));
        assertTrue(table.addTextBlob("Notes").isMemo());
        assertEquals(2, table.addDouble("Ratio", "Sales", 2).decimals());
        assertThrows(IllegalStateException.class, () -> table.addDate("name"));
    }
    /** Groups use the first spelling in the configured order. */
    @Test
    void ordersGroups() {
        var table = customer();
        table.addDate("Start", "Dates");
        table.addDecimal("Price", " sales ");
        table.addInteger("Count", "Sales");
        table.addString("Name");
        table.addBlob("Photo");
        table.fieldGroups().addAll(List.of("Sales", "Missing"));
        var groups = table.getBindableGroups();
        assertEquals(List.of("General", "Sales", "Dates"), List.copyOf(groups.keySet()));
        assertEquals(2, groups.get("Sales").size());
        assertSame(groups.get("Sales"), groups.get("sales"));
        assertEquals(4, table.getBindableFields().size());
    }

    //  ● Relationships
    /** A nested join can use an implicit parent key. */
    @Test
    void resolvesJoins() {
        var table = customer();
        table.addInteger("CountryId");
        var country = table.addJoin("CountryId", "Country", "C");
        country.addIntegerId();
        var name = country.addString("Name");
        var region = country.addJoin("Id", "Region", "R");
        var code = region.addString("Code").setAlias("RegionCode");
        table.checkDescriptor();
        assertSame(country, table.findAnyJoinTable("c"));
        assertSame(region, table.findAnyJoinTableByMasterKeyField("ID"));
        assertNull(table.findJoinTableByMasterKeyField("Id"));
        assertSame(name, table.findColumnField("c__NAME"));
        assertNull(table.findColumnField("C__Id"));
        assertSame(region, table.findAnyField("regioncode").table());
        assertSame(code, table.findColumnField("RegionCode"));
        assertEquals("R Code", table.findAnyFieldTitle("RegionCode"));
        assertEquals("R Code", region.findAnyFieldTitle("RegionCode"));
        code.setTitleKey("Region");
        assertEquals("Region", table.findAnyFieldTitle("RegionCode"));
    }
    /** Joined snapshot columns are not projected twice. All endpoints are checked before writing. */
    @Test
    void copiesSnapshots() {
        var table = customer();
        table.addInteger("CountryId");
        table.addString("CountryName").setSnapshotOf("C.Name");
        table.addString("CountryCode").setSnapshotOf("C.Code");
        var join = table.addJoin("CountryId", "Country", "C");
        join.addString("Name");
        join.addString("Code");
        table.checkDescriptor();
        assertNull(table.findColumnField("C__Name"));
        try (var tbl = new DataTable(); var tblSource = new DataTable()) {
            tbl.addColumn(new DataColumn<>("CountryName", String.class));
            var colCode = new DataColumn<>("CountryCode", String.class);
            tbl.addColumn(colCode);
            tblSource.addColumn(new DataColumn<>("Name", String.class));
            tblSource.addColumn(new DataColumn<>("Code", String.class));
            var row = tbl.addRow("Old", "XX");
            var source = tblSource.addRow("Greece", "GR");
            colCode.setReadOnly(true);
            assertThrows(IllegalStateException.class, () -> table.assignLookupSnapshots(row, "C", source));
            assertEquals("Old", row.get(0));
            colCode.setReadOnly(false);
            table.assignLookupSnapshots(row, "c", source);
            assertEquals("Greece", row.get(0));
            assertEquals("GR", row.get(1));
            table.assignLookupSnapshots(row, "C", null);
            assertNull(row.get(0));
            assertNull(row.get(1));
            table.setupFieldsDisplayLabelsFor(tbl, Map.of("countryname", "Country"));
            assertEquals("Country", tbl.findColumn(0).caption());
        }
    }
    /** Runtime references are rebuilt even with repeated foreign table names. */
    @Test
    void restoresReferences() {
        var table = customer();
        var detail = table.addDetail("Contact", "Id", "CustomerId");
        detail.addIntegerId();
        detail.addInteger("CustomerId");
        detail.setOneToOne(true);
        detail.setUiVisible(false);
        for (String alias : List.of("Home", "Work")) {
            table.addInteger(alias + "Id");
            table.addJoin(alias + "Id", "Address", alias).addString("Street");
        }
        String json = Json.serialize(table);
        assertFalse(json.contains("\"Owner\""));
        assertFalse(json.contains("\"Master\""));
        assertFalse(json.contains("\"TableDef\""));
        var loaded = Json.deserialize(json, TableDef.class);
        var populated = new TableDef();
        Json.populateObject(populated, json);
        for (var copy : List.of(loaded, populated, (TableDef) table.clone())) {
            copy.checkDescriptor();
            var child = copy.details().get("Contact");
            assertSame(copy, child.master());
            assertTrue(child.isOneToOne());
            assertFalse(child.isUiVisible());
            assertSame(child, child.getField("Id").tableDef());
            var join = copy.findAnyJoinTable("Work");
            assertSame(copy, join.owner());
            assertSame(join, join.getField("Street").tableDef());
            join.setAlias("Office");
            assertEquals("Office__Street", join.getField("Street").titleKey());
        }
    }

    //  ● Table creation
    /** A descriptor builds one independent table with typed defaults and temporary integer keys. */
    @Test
    void createsDescriptorTable() {
        var table = customer();
        var name = table.addString("Name", 32).setDefaultValue("New").addFlags(FieldFlags.ReadOnly);
        name.setTitleKey("CustomerName");
        table.addBoolean("Active").setDefaultValue("true");
        table.addDecimal("Balance").setDefaultValue("12.50");
        table.addInteger("ExtraValue").setMaxLength(20).addFlags(FieldFlags.Extra);
        var detail = table.addDetail("Contact", "Id", "CustomerId");
        detail.addInt64Id("ContactId");
        detail.addInteger("CustomerId");
        try (var tbl = table.createDescriptorTable(); var tblDetail = detail.createDescriptorTable()) {
            assertEquals("Customer", tbl.name());
            assertEquals(5, tbl.columnCount());
            assertTrue(tbl.details().tables().isEmpty());
            assertEquals("", tbl.sqls().selectSql());
            var colName = tbl.findColumn("Name");
            assertEquals("Name", colName.name());
            assertEquals("Customer Name", colName.caption());
            assertEquals(32, colName.maxLength());
            assertFalse(colName.readOnly());
            assertEquals(-1, tbl.findColumn("ExtraValue").maxLength());
            var row = tbl.addNewRow();
            assertEquals(-1, row.get("Id"));
            assertEquals("New", row.get("Name"));
            assertEquals(1, row.get("Active"));
            assertEquals(new java.math.BigDecimal("12.50"), row.get("Balance"));
            assertEquals(-2, tbl.addNewRow().get("Id"));
            assertEquals("ContactId", tblDetail.keyField());
            assertEquals("Id", tblDetail.masterField());
            assertEquals("CustomerId", tblDetail.detailField());
            assertEquals(-1L, tblDetail.addNewRow().get("ContactId"));
        }
    }
    /** Projected columns follow local columns and omit foreign defaults, keys and snapshot sources. */
    @Test
    void buildsProjectedColumns() {
        var table = customer();
        table.addInteger("CountryId");
        table.addString("Code").setSnapshotOf("C.Code");
        var join = table.addJoin("CountryId", "Country", "C");
        join.addIntegerId();
        join.addString("Code");
        join.addString("Name", 20).setAlias("CountryName").setDefaultValue("Foreign");
        join.addJoin("Id", "Region").addString("Name");
        try (var tbl = table.createDescriptorTable()) {
            assertEquals(List.of("Id", "CountryId", "Code", "CountryName", "Region__Name"),
                    tbl.columns().stream().map(DataColumn::name).toList());
            var col = tbl.findColumn("CountryName");
            assertEquals("C Name", col.caption());
            assertEquals(20, col.maxLength());
            assertNull(col.defaultValue());
        }
    }
    /** A remote client needs no local registry, even for nested join fields. */
    @Test
    void skipsRegistryChecksOnlyForWorkingTables() {
        var table = customer();
        var join = table.addJoin("Id", "Country");
        join.addString("Name").setLookupSource("ServerOnlyCountryLookup");
        assertThrows(IllegalStateException.class, table::createDescriptorTable);
        table.addInteger("Code").setLocator("ServerOnlyLocator");
        try (var tbl = table.createWorkingTable()) {
            assertTrue(tbl.containsColumn("Country__Name"));
            assertTrue(tbl.containsColumn("Code"));
        }
        join.setAlias("Customer");
        assertThrows(IllegalStateException.class, table::createWorkingTable);
    }

    //  ● Expressions
    /** Forward references and chained expressions bind independently in each table. */
    @Test
    void bindsLocalExpressionsInBothTables() {
        var table = customer();
        table.addInteger("Score").setExpression("NameLength + Id");
        table.addInteger("NameLength").setExpression("LEN(Name)");
        table.addString("Name").setDefaultValue("Dana");
        try (var tbl = table.createDescriptorTable(); var tblWorking = table.createWorkingTable()) {
            var row = tbl.addNewRow();
            var other = tblWorking.addNewRow();
            assertEquals(3, row.get("Score"));
            assertTrue(tblWorking.findColumn("Score").readOnly());
            assertThrows(ReadOnlyException.class, () -> row.set("NameLength", 5));
            other.set("Name", "Jo");
            assertEquals(1, other.get("Score"));
            assertEquals(3, row.get("Score"));
            tbl.findColumn("NameLength").setExpression("10");
            assertEquals(9, row.get("Score"));
            assertEquals(1, other.get("Score"));
            assertEquals("LEN(Name)", table.getField("NameLength").expression());
        }
    }
    /** Expressions see the default join prefix and explicit projection aliases. */
    @Test
    void bindsProjectedNamesAndAliases() {
        var table = customer();
        table.addInteger("CountryId");
        table.addInteger("Size").setExpression("LEN(C__Code) + LEN(CountryName)");
        var join = table.addJoin("CountryId", "Country", "C");
        join.addString("Code");
        join.addString("Name").setAlias("CountryName");
        try (var tbl = table.createDescriptorTable(); var tblWorking = table.createWorkingTable()) {
            for (var tblCurrent : List.of(tbl, tblWorking)) {
                tblCurrent.loadObjectList(List.of(Map.of("Id", 1, "C__Code", "GR", "CountryName", "Greece")));
                var row = tblCurrent.rows().getFirst();
                assertEquals(8, row.get("Size"));
                row.set("CountryName", "Italy");
                assertEquals(7, row.get("Size"));
                row.set("C__Code", "ITA");
                assertEquals(8, row.get("Size"));
            }
        }
    }
    /** Logical Boolean fields normalize numeric results even though both columns store integers. */
    @Test
    void preservesLogicalExpressionType() {
        var table = customer();
        table.addBoolean("Active").setExpression("Balance");
        table.addInteger("Amount").setExpression("Balance");
        table.addInteger("Balance");
        try (var tbl = table.createDescriptorTable(); var tblWorking = table.createWorkingTable()) {
            for (var tblCurrent : List.of(tbl, tblWorking)) {
                var row = tblCurrent.addNewRow();
                row.set("Balance", -7);
                assertEquals(1, row.get("Active"));
                assertEquals(-7, row.get("Amount"));
                row.set("Balance", 0);
                assertEquals(0, row.get("Active"));
            }
        }
    }
    /** Both creation paths reject malformed, unresolved and circular definitions before loading rows. */
    @Test
    void rejectsInvalidExpressionsDuringConstruction() {
        var table = customer();
        var field = table.addInteger("FirstValue");
        table.addInteger("SecondValue").setExpression("FirstValue + 1");
        for (String expression : List.of("Id +", "Missing", "SecondValue")) {
            field.setExpression(expression);
            assertThrows(TripousRuntimeException.class, table::createDescriptorTable, expression);
            assertThrows(TripousRuntimeException.class, table::createWorkingTable, expression);
        }
    }

    //  ● Validation
    /** Detail relations use storage types and require noncomputed fields. */
    @Test
    void checksRelations() {
        var table = customer();
        var detail = table.addDetail("Contact", null, null);
        var key = detail.addInt64Id();
        assertThrows(IllegalStateException.class, table::checkDescriptor);
        key.setDataType(DataFieldType.Integer);
        table.checkDescriptor();
        detail.setDetailField("Active");
        assertThrows(IllegalStateException.class, table::checkDescriptor);
        var active = detail.addBoolean("Active");
        table.checkDescriptor();
        active.setExpression("1");
        assertThrows(IllegalStateException.class, table::checkDescriptor);
    }
    /** Duplicate root and detail names and non-native keys are invalid. */
    @Test
    void checksKeysAndNames() {
        var table = customer();
        var key = table.getField("Id");
        key.setFlags(FieldFlags.Extra);
        assertThrows(IllegalStateException.class, table::checkDescriptor);
        key.setFlags(FieldFlags.None).setSnapshotOf("C.Id");
        assertThrows(IllegalStateException.class, table::checkDescriptor);
        key.setSnapshotOf(null);
        table.addDetail("CUSTOMER", null, null).addIntegerId();
        assertThrows(IllegalStateException.class, table::checkDescriptor);
    }
    /** Aliases and output names are unique across the full join tree. */
    @Test
    void checksJoinNamespace() {
        var table = customer();
        var join = table.addJoin("Missing", "Country", "C");
        assertThrows(IllegalStateException.class, table::checkDescriptor);
        join.setMasterField("Id");
        var nested = join.addJoin("Id", "City", "c");
        assertThrows(IllegalStateException.class, table::checkDescriptor);
        nested.setAlias("City");
        var field = nested.addString("Name").setAlias("id");
        assertThrows(IllegalStateException.class, table::checkDescriptor);
        field.setAlias("CityName");
        table.checkDescriptor();
        nested.addDetail("Invalid", null, null);
        assertThrows(IllegalStateException.class, table::checkDescriptor);
    }
    /** Direct list edits must not cause recursive lookup or relinking to overflow. */
    @Test
    void rejectsCyclesAndSharedInstances() {
        var table = customer();
        var join = table.addJoin("Id", "Country");
        join.joins().add(table);
        assertThrows(IllegalStateException.class, table::checkDescriptor);
        assertThrows(IllegalStateException.class, table::updateReferences);
        assertThrows(IllegalStateException.class, () -> table.findAnyField("Missing"));
        join.joins().clear();
        table.details().add(join);
        assertThrows(IllegalStateException.class, table::checkDescriptor);
        table.details().clear();
        table.details().add(table);
        assertThrows(IllegalStateException.class, table::checkDescriptor);
    }
}
