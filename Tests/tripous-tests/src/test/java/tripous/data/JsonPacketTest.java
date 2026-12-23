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
import tripous.UserLevel;

import java.math.BigDecimal;
import java.nio.file.Path;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/** Verifies the JSON contracts independently of remote operation dispatch and row restoration. */
public class JsonPacketTest {
    //  ● Packet helpers
    /** Reads the wire representation without relying on the packet's own setters. */
    private static Map<?, ?> properties(Object packet) {
        return Json.deserialize(Json.serialize(packet), Map.class);
    }
    /** Finds the declared column by its packet name. */
    private static JsonDataColumn column(JsonDataTable packet, String name) {
        return packet.columns().stream().filter(col -> name.equalsIgnoreCase(col.name())).findFirst().orElseThrow();
    }

    //  ● Locators and filters
    /** Copies effective locator lists without changing the registered definition. */
    @Test
    void capturesLocatorPlans() {
        var locator = DataRegistry.addLocator("PacketCountry");
        try {
            locator.add("Id", DataFieldType.Int64);
            locator.addFields("Code", "Name");
            locator.addSearchFields("Name");
            locator.addResultFields("Name");
            locator.setAllowedActions(EnumSet.of(LocatorActions.ShowList, LocatorActions.View));
            var table = new TableDef();
            table.addInt64("Origin").setLocator("packetcountry");
            table.addInt64("Destination").setLocator(locator.name());
            table.addInt64("Other").setLocator("MissingPacketLocator");
            table.addJoin("Origin", "Country", "C").addString("Name");
            table.addString("OriginName").setSnapshotOf("C.Name");
            var list = new JsonLocatorList(table);
            assertEquals(2, list.items().size());
            assertEquals("ShowList, View", properties(list.items().getFirst()).get("AllowedActions"));
            var copy = Json.deserialize(Json.serialize(list), JsonLocatorList.class);
            var first = copy.items().getFirst();
            assertEquals(List.of("Id", "Name"), first.resultFields());
            assertEquals(List.of("Name"), locator.getResultFields());
            assertEquals(List.of("Name"), first.singleRowSearchFields());
            assertEquals(List.of("Name"), first.multiRowSearchFields());
            assertEquals(List.of("Name"), first.listVisibleFields());
            assertEquals(1024, first.fields().getFirst().dataType());
            assertEquals(locator.allowedActions(), first.allowedActions());
            assertEquals("Origin", first.mapPlan().referenceField());
            assertEquals("Destination", copy.items().getLast().mapPlan().referenceField());
            assertEquals("Name", first.mapPlan().items().getLast().sourceField());
            assertEquals("OriginName", first.mapPlan().items().getLast().targetField());
            assertEquals(LocatorActions.all(), Json.deserialize("{}", JsonLocatorDef.class).allowedActions());
            assertEquals("All", properties(new JsonLocatorDef()).get("AllowedActions"));
            first.setAllowedActions(LocatorActions.none());
            assertEquals("None", properties(first).get("AllowedActions"));
        } finally {
            DataRegistry.locators().remove(locator);
        }
    }
    /** A key already declared in the result retains its position and spelling. */
    @Test
    void preservesExplicitKey() {
        var locator = new LocatorDef();
        locator.addResultFields("Name", "ID");
        var packet = new JsonLocatorDef(locator);
        assertEquals(List.of("Name", "ID"), packet.resultFields());
        assertNull(packet.mapPlan());
    }
    /** Converts untyped filters into an array of typed entries with untyped operands. */
    @Test
    void convertsSelectFilters() {
        assertTrue(JsonSelectFilters.from(null).isEmpty());
        var filters = JsonSelectFilters.from(List.of(Map.of("SelectName", "Open", "Name", "Id",
                "BoolOp", "Or", "ConditionOp", "Between", "Value", 5000000000L, "Value2", 5000000001L)));
        assertSame(filters, JsonSelectFilters.from(filters));
        assertTrue(Json.serialize(filters).startsWith("["));
        var entry = Json.deserialize(Json.serialize(filters), JsonSelectFilters.class).getFirst();
        assertEquals("Open", entry.selectName());
        assertEquals("Id", entry.name());
        assertEquals("Or", entry.boolOp());
        assertEquals("Between", entry.conditionOp());
        assertEquals(5000000000L, entry.value());
        assertEquals(5000000001L, entry.value2());
    }

    //  ● Column metadata
    /** Uses numeric field metadata and omits the normal date presentation mode. */
    @Test
    void capturesColumnMetadata() {
        var table = new TableDef();
        table.setName("Event");
        table.addInt64Id();
        table.addDateTime("StartsAt").setDateTimeDisplayMode(DateTimeDisplayMode.SeparateDateAndTime);
        table.addBoolean("Active");
        table.addString("Label", 30).setFlags(FieldFlags.Required, FieldFlags.ReadOnlyUI)
                .setDefaultValue("Initial").setToolTip("Name").setDisplayWidth(20);
        try (var tbl = table.createWorkingTable()) {
            var packet = new JsonDataTable(tbl, table);
            var label = properties(column(packet, "Label"));
            assertEquals(30, label.get("MaxLength"));
            assertEquals("Initial", label.get("DefaultValue"));
            assertEquals(20, label.get("DisplayWidth"));
            assertEquals("Name", label.get("ToolTip"));
            assertEquals(20, label.get("Flags"));
            assertTrue(label.containsKey("IsNullable"));
            assertFalse(label.containsKey("DateTimeDisplayMode"));
            assertEquals(128, properties(column(packet, "Active")).get("DataType"));
            assertEquals(2, properties(column(packet, "Active")).get("ColumnType"));
            var starts = column(packet, "StartsAt");
            assertEquals(3, properties(starts).get("DateTimeDisplayMode"));
            assertEquals(3, Json.deserialize(Json.serialize(starts), JsonDataColumn.class).dateTimeDisplayMode());
        }
    }
    /** Joined fields omit defaults and allow null even if the source is mandatory. */
    @Test
    void separatesJoinMetadataFromSelectOverrides() {
        var table = new TableDef();
        table.setName("Customer");
        table.addInt64Id();
        table.addInt64("CountryId");
        table.addJoin("CountryId", "Country", "C").addString("Caption", 50)
                .setNullable(false).setDefaultValue("Local");
        var select = new SelectDef();
        select.displayLabels().put("c__caption", "Country name");
        select.setColumnType("C__Caption", DataColumnType.Memo);
        try (var tbl = table.createWorkingTable()) {
            var packet = new JsonDataTable(tbl, table, select);
            var joined = column(packet, "C__Caption");
            assertTrue(joined.isNullable());
            assertNull(joined.defaultValue());
            assertEquals("C__Caption", joined.alias());
            assertEquals("Country name", joined.titleKey());
            assertEquals("Country name", joined.title());
            assertEquals(DataColumnType.Memo.value(), joined.columnType());
            assertEquals(DataFieldType.String.value(), joined.dataType());
        }
    }
    /** Handles concrete standalone Java types without guessing unknown object types. */
    @Test
    void mapsStorageTypes() {
        var types = Map.of(String.class, 1, Integer.class, 2, Double.class, 4, BigDecimal.class, 8,
                LocalDate.class, 32, LocalDateTime.class, 64, Boolean.class, 128, byte[].class, 256, Long.class, 1024);
        types.forEach((type, code) -> assertEquals(code, new JsonDataColumn(new DataColumn<>("Value", type)).dataType()));
        assertThrows(IllegalArgumentException.class, () -> new JsonDataColumn(new DataColumn<>("Unknown", Object.class)));
        var col = new DataColumn<>("Code", String.class, "Reference", "ABC", 10);
        col.setUnique(true);
        col.setAllowDbNull(false);
        var packet = new JsonDataColumn(col);
        assertTrue(packet.unique());
        assertFalse(packet.isNullable());
        assertEquals("Reference", packet.title());
        assertEquals("ABC", packet.defaultValue());
    }
    /** SQLite expressions use a provisional SELECT type until a value supplies a concrete type. */
    @Test
    void resolvesEmptySqliteExpression() throws SQLException {
        var info = new DbConnectionInfo();
        info.setConnectionString("Database=:memory:");
        var store = new SqlStore(info);
        var select = new SelectDef().setColumnType("Total", DataColumnType.Integer);
        try (var tbl = new DataTable()) {
            store.selectTo(tbl, "select 1 + 1 as Total where 0=1");
            assertThrows(IllegalArgumentException.class, () -> new JsonDataTable(tbl));
            assertEquals(1024, column(new JsonDataTable(tbl, null, select), "Total").dataType());
            store.selectTo(tbl, "select 1.5 + 1 as Total");
            var total = column(new JsonDataTable(tbl, null, select), "Total");
            assertEquals(DataFieldType.Double.value(), total.dataType());
            assertEquals(DataColumnType.Integer.value(), total.columnType());
            store.selectTo(tbl, "select 1.5 + 1 as Total where 0=1");
            assertEquals(DataFieldType.Double.value(), column(new JsonDataTable(tbl), "Total").dataType());
        }
    }

    //  ● Rows and editing sessions
    /** Preserves column order, null slots, exact large keys and the original deleted values. */
    @Test
    void separatesDeletedRows() {
        try (var tbl = new DataTable()) {
            tbl.addColumn(new DataColumn<>("Id", Long.class));
            tbl.addColumn(new DataColumn<>("Name", String.class));
            var deleted = tbl.addRow(10L, "Original");
            var changed = tbl.addRow(9007199254740993L, "Before");
            tbl.addRow(30L, null);
            var last = tbl.addRow(35L, "Last");
            tbl.acceptChanges();
            last.remove();
            deleted.set("Name", "New");
            deleted.remove();
            changed.set("Name", "After");
            tbl.addRow(40L, "Added");
            var packet = Json.deserialize(Json.serialize(new JsonDataTable(tbl)), JsonDataTable.class);
            assertEquals(List.of(16, 2, 4), packet.rows().stream().map(JsonDataRow::state).toList());
            assertArrayEquals(new Object[]{9007199254740993L, "After"}, packet.rows().getFirst().data());
            assertNull(packet.rows().get(1).data()[1]);
            assertEquals(2, packet.deleted().size());
            assertEquals("Last", packet.deleted().getLast().data()[1]);
            assertEquals(8, packet.deleted().getFirst().state());
            assertEquals("Original", packet.deleted().getFirst().data()[1]);
            assertEquals(DataRowState.Modified, changed.state());
        }
    }
    /** Missing detail declarations stay empty on the wire and after deserialization. */
    @Test
    void preservesAnUnassignedDetailField() {
        var packet = Json.deserialize("{}", JsonDataTable.class);
        assertEquals("Id", packet.keyField());
        assertEquals("Id", packet.masterField());
        assertEquals("", properties(packet).get("DetailField"));
        try (var tbl = new MemTable()) {
            tbl.setKeyField("OtherKey");
            assertEquals("", properties(new JsonDataTable(tbl)).get("DetailField"));
        }
    }
    /** Exports the actual explicit column pair without inventing a named mapping on detach. */
    @Test
    void exportsExplicitColumnPair() {
        try (var tblRoot = new MemTable("Orders"); var tblChild = new MemTable("Lines")) {
            var colKey = new DataColumn<>("OrderNo", Integer.class);
            var colParent = new DataColumn<>("ParentNo", Integer.class);
            tblRoot.addColumn(colKey);
            tblChild.addColumn(colParent);
            tblRoot.details().add(tblChild, colKey, colParent);
            var packet = new JsonDataTable(tblChild);
            assertEquals("OrderNo", packet.masterField());
            assertEquals("ParentNo", packet.detailField());
            tblRoot.removeDetail(tblChild);
            assertEquals("", new JsonDataTable(tblChild).detailField());
        }
    }
    /** Uses descriptor relationships for a plain table and preserves the exact Boolean property names. */
    @Test
    void exportsDescriptorRelationships() {
        var root = new TableDef();
        root.setName("Customer");
        var detail = root.addDetail("Address", "Id", "CustomerId");
        detail.setUiVisible(false);
        detail.setOneToOne(true);
        detail.fieldGroups().add("Location");
        detail.addDetail("Phone", "Id", "AddressId");
        try (var tbl = new DataTable()) {
            var packet = new JsonDataTable(tbl, detail);
            var wire = properties(packet);
            assertEquals("Customer", wire.get("MasterTableName"));
            assertEquals("CustomerId", wire.get("DetailField"));
            assertEquals(List.of("Phone"), wire.get("Details"));
            assertEquals(List.of("Location"), wire.get("FieldGroups"));
            assertEquals(false, wire.get("IsUiVisible"));
            assertEquals(true, wire.get("IsOneToOne"));
            assertEquals(true, wire.get("AutoGenerateGuidKeys"));
            var copy = Json.deserialize(Json.serialize(packet), JsonDataTable.class);
            assertFalse(copy.isUiVisible());
            assertTrue(copy.isOneToOne());
        }
    }
    /** Rejects an uninitialized module without touching the database. */
    @Test
    void requiresLiveSession() {
        try (var module = new DataModule()) {
            assertThrows(IllegalStateException.class, () -> new JsonDataModule(module));
        }
    }
    /** Exercises list, stock, detail, locator and calculated data in one live module. */
    @Test
    void capturesSqliteModule(@TempDir Path directory) throws SQLException {
        var info = new DbConnectionInfo();
        info.setName("Packet" + UUID.randomUUID());
        info.setConnectionString("Database=" + directory.resolve("packet.db"));
        Db.connections().add(info);
        var locator = DataRegistry.addLocator("PacketCity");
        try {
            locator.add("Id", DataFieldType.Int64);
            locator.add("Name");
            locator.addResultFields("Id", "Name");
            var store = new SqlStore(info);
            store.execSql("create table Customer (Id integer primary key, Name text, CityId integer)");
            store.execSql("create table Address (Id integer primary key, CustomerId integer)");
            store.execSql("create table City (Id integer primary key, Name text)");
            store.execSql("insert into City values (7, 'Athens')");
            store.execSql("insert into Customer values (5000000000, 'Jones', 7)");
            store.execSql("insert into Address values (1, 5000000000)");
            var definition = new ModuleDef();
            definition.setName("Customers");
            definition.setConnectionName(info.name());
            definition.setSingleSelect(true).setCascadeDeletes(false).setUseFilters(false);
            definition.detailOrder().put("Customer", List.of("Address"));
            var table = definition.table();
            table.setName("Customer");
            table.addInt64Id();
            table.addString("Name");
            table.addInt64("CityId").setLocator(locator.name());
            table.addInteger("LengthOfName").setExpression("LEN(Name)");
            var detail = table.addDetail("Address", "Id", "CustomerId");
            detail.addInt64Id();
            detail.addInt64("CustomerId");
            var query = definition.selectList().add("AllCustomers", "select Id, Name from Customer");
            definition.stocks().add("Cities", "select Id, Name from City").displayLabels().put("Name", "City name");
            try (var module = definition.create()) {
                module.listSelect(query);
                assertTrue(module.edit(5000000000L));
                module.currentRow().set("Name", "Updated");
                module.moduleDef().setSecurityLevel(UserLevel.Admin);
                var json = Json.serialize(new JsonDataModule(module));
                var copy = Json.deserialize(json, JsonDataModule.class);
                assertEquals("Customers", copy.name());
                assertEquals(4, copy.state());
                assertTrue(copy.isSingleSelect());
                assertFalse(copy.useFilters());
                assertFalse(copy.cascadeDeletes());
                assertEquals(List.of("Admin"), copy.securityLevel());
                assertThrows(RuntimeException.class, () -> Json.deserialize(
                        "{\"SecurityLevel\":[\"Admin\",\"Service\"]}", JsonDataModule.class));
                assertThrows(IllegalArgumentException.class, () -> copy.setSecurityLevel(List.of("Admin", "Service")));
                assertThrows(IllegalArgumentException.class, () -> copy.setSecurityLevel(List.of("Admin, Service")));
                assertEquals(List.of("Address"), copy.detailOrder().get("customer"));
                assertEquals(List.of("AllCustomers"), copy.queryNames());
                assertEquals("Customer", copy.itemTableName());
                assertEquals(1, copy.listTable().rows().size());
                assertEquals(2, copy.tables().size());
                var item = copy.tables().getFirst();
                assertEquals(List.of("Address"), item.details());
                assertEquals("CityId", item.locators().items().getFirst().mapPlan().referenceField());
                assertEquals("LEN(Name)", column(item, "LengthOfName").expression());
                assertEquals(16, item.rows().getFirst().state());
                assertEquals(7, item.rows().getFirst().data()[3]);
                var address = copy.tables().getLast();
                assertEquals("Customer", address.masterTableName());
                assertEquals("CustomerId", address.detailField());
                assertEquals(1, address.rows().size());
                var stock = copy.stocks().getFirst();
                assertEquals("City name", column(stock, "Name").title());
                assertEquals("Athens", stock.rows().getFirst().data()[1]);
                assertTrue(module.hasChanges());
            }
        } finally {
            DataRegistry.locators().remove(locator);
            Db.connections().remove(info.name());
            DbSchemas.remove(info.name());
        }
    }
}
