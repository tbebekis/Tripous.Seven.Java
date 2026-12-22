/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tripous.Json;
import tripous.TypeStore;

import java.nio.file.Path;
import java.sql.SQLException;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises local FactBox requests and their serializable results. */
public class DataModuleFactBoxTest {
    private final DbConnectionInfo info = new DbConnectionInfo();
    private final ModuleDef definition = new ModuleDef();

    /** Reads pending edits and reports a simulated query failure on demand. */
    public static class NameProvider extends ItemFactBoxProvider {
        /** Creates a provider for one request. */
        public NameProvider() {
        }
        /** Checks the effective context before reading the current name. */
        @Override
        public Object getData(ItemFactBoxContext context) throws SQLException {
            assertSame(context.module().moduleDef(), context.moduleDef());
            assertSame(context.module().currentRow(), context.row());
            if ("Failure".equals(context.factBoxDef().name())) {
                throw new SQLException("FactBox query failed");
            }
            return context.row() == null ? null : context.row().get("Name");
        }
    }

    /** Detects premature construction during validation or hidden requests. */
    public static class HiddenProvider extends NameProvider {
        /** Fails if this hidden provider is constructed. */
        public HiddenProvider() {
            throw new AssertionError("Hidden provider constructed");
        }
    }

    /** Models an application provider that requires a constructor argument. */
    public static class ArgumentProvider extends NameProvider {
        /** Requires a name, preventing automatic construction. */
        public ArgumentProvider(String name) {
        }
    }

    //  ● Fixtures
    /** Defines an item with a key outside the signed 32-bit range. */
    @BeforeEach
    void prepare(@TempDir Path directory) throws SQLException {
        info.setName("FactBox" + UUID.randomUUID());
        info.setConnectionString("Database=" + directory.resolve("facts.db"));
        Db.connections().add(info);
        var store = new SqlStore(info);
        store.execSql("create table Customer (Id integer primary key, Name text)");
        store.execSql("insert into Customer values (5000000000, 'Initial')");
        definition.setName("Customers");
        definition.setConnectionName(info.name());
        definition.table().setName("Customer");
        definition.table().addInt64Id();
        definition.table().addString("Name", 40);
        TypeStore.register(NameProvider.class);
        TypeStore.register(HiddenProvider.class);
    }
    /** Releases the temporary database registrations. */
    @AfterEach
    void restore() {
        Db.connections().remove(info.name());
        DbSchemas.remove(info.name());
    }

    //  ● Declarations
    /** Validates hidden providers without constructing them. */
    @Test
    void validatesProviderTypes() {
        var box = definition.factBoxes().findOrAdd("Hidden").setVisible(false);
        assertThrows(IllegalStateException.class, definition::checkDescriptor);
        box.setProviderClassName("MissingFactBoxProvider");
        assertThrows(IllegalStateException.class, definition::checkDescriptor);
        for (var type : List.of(ModuleDef.class, ItemFactBoxProvider.class, ArgumentProvider.class)) {
            TypeStore.register(type);
            box.setProviderClassName(type.getName());
            assertThrows(IllegalStateException.class, definition::checkDescriptor);
        }
        box.setProviderClassName(HiddenProvider.class.getName());
        definition.checkDescriptor();
    }
    /** Preserves renderer names, visibility and provider lookup after copying. */
    @Test
    void copiesDefinitions() {
        var box = definition.factBoxes().findOrAdd("Info");
        assertTrue(box.isVisible());
        box.setProviderClassName("ItemInfoFactBoxProvider").setVisible(false)
                .setDesktopControlClassName("InfoControl").setWebViewName("InfoView");
        assertThrows(IllegalStateException.class, () -> definition.factBoxes().add(box));
        String json = Json.serialize(definition);
        assertTrue(json.contains("\"IsVisible\""));
        for (var copy : List.of(definition.clone(), Json.deserialize(json, ModuleDef.class))) {
            var item = copy.factBoxes().get("info");
            assertNotSame(box, item);
            assertFalse(item.isVisible());
            assertEquals("InfoControl", item.desktopControlClassName());
            assertEquals("InfoView", item.webViewName());
            assertInstanceOf(ItemInfoFactBoxProvider.class, item.createProvider());
            assertNotSame(item.createProvider(), item.createProvider());
        }
    }

    //  ● Local requests
    /** Requires a live module even when no FactBoxes have been declared. */
    @Test
    void checksModuleLifetime() throws SQLException {
        var module = new DataModule();
        try (module) {
            assertThrows(IllegalStateException.class, module::getFactBoxes);
            module.initialize(definition);
            assertTrue(module.getFactBoxes().isEmpty());
        }
        assertThrows(IllegalStateException.class, module::getFactBoxes);
    }
    /** Requests visible boxes in order, preserving current edits and typed keys. */
    @Test
    void readsLocalItem() throws SQLException {
        var summary = definition.factBoxes().findOrAdd("Info").setProviderClassName(ItemInfoFactBoxProvider.class.getName());
        summary.setTitleKey("Item information");
        definition.factBoxes().findOrAdd("Hidden").setProviderClassName(HiddenProvider.class.getName()).setVisible(false);
        definition.factBoxes().findOrAdd("Name").setProviderClassName(NameProvider.class.getName());
        try (var module = definition.create()) {
            var empty = module.getFactBoxes();
            assertEquals(List.of("Info", "Name"), empty.stream().map(JsonItemFactBox::name).toList());
            assertEquals("Item information", empty.getFirst().title());
            assertEquals(Map.of("Module", "Customers", "Table", "Customer", "Key", "", "RowState", ""), empty.getFirst().data());
            assertNull(empty.getLast().data());
            assertTrue(module.edit(5000000000L));
            var original = module.getFactBoxes().getFirst();
            assertEquals(Map.of("Module", "Customers", "Table", "Customer", "Key", 5000000000L, "RowState", "Unchanged"), original.data());
            var copy = Json.deserialize(Json.serialize(original), JsonItemFactBox.class);
            assertEquals(original.name(), copy.name());
            assertEquals(original.title(), copy.title());
            assertEquals(original.data(), copy.data());
            module.currentRow().set("Name", "Changed");
            var boxes = module.getFactBoxes();
            assertEquals("Changed", boxes.getLast().data());
            assertEquals("Modified", ((Map<?, ?>) boxes.getFirst().data()).get("RowState"));
            assertEquals(DataRowState.Modified, module.currentRow().state());
            var context = new ItemFactBoxContext(summary, module, new ModuleDef(), module.currentRow());
            assertSame(module.moduleDef(), context.moduleDef());
            var packet = Json.deserialize(Json.serialize(context), Map.class);
            assertEquals(3, packet.size());
            assertTrue(packet.containsKey("FactBoxDef"));
            assertEquals("Modified", packet.get("RowState"));
            assertEquals(5000000000L, packet.get("KeyValue"));
            module.cancel();
            module.insert();
            var added = (Map<?, ?>) module.getFactBoxes().getFirst().data();
            assertEquals("Added", added.get("RowState"));
            assertEquals(module.currentRow().get("Id"), added.get("Key"));
        }
    }
    /** Propagates application query errors without cancelling the item. */
    @Test
    void propagatesProviderFailure() throws SQLException {
        definition.factBoxes().findOrAdd("Failure").setProviderClassName(NameProvider.class.getName());
        try (var module = definition.create()) {
            module.edit(5000000000L);
            module.currentRow().set("Name", "Pending");
            assertEquals("FactBox query failed", assertThrows(SQLException.class, module::getFactBoxes).getMessage());
            assertEquals("Pending", module.currentRow().get("Name"));
        }
    }
    /** Reads the original key after deletion even when the current key changed. */
    @Test
    void readsDeletedKey() {
        var tblItem = new DataTable();
        tblItem.addColumn(new DataColumn<>("Id", Long.class));
        var row = tblItem.addRow(10L);
        tblItem.acceptChanges();
        row.set("Id", 11L);
        row.remove();
        var context = new ItemFactBoxContext(new ItemFactBoxDef(), null, definition, row);
        assertEquals("Deleted", context.rowState());
        assertEquals(10L, context.keyValue());
        assertNull(new ItemFactBoxContext(null, null, row).keyValue());
    }
    /** Includes hidden branches and field flags without treating joins as details. */
    @Test
    void describesNestedTables() throws SQLException {
        var box = definition.factBoxes().findOrAdd("Structure")
                .setProviderClassName(DataModuleStructureFactBoxProvider.class.getName());
        definition.stocks().add("Cities", "select * from City");
        var table = definition.table();
        table.fields().get("Name").setFlags(FieldFlags.Required, FieldFlags.ReadOnlyUI);
        table.addInt64("CountryId").setFlags(FieldFlags.Hidden);
        table.addJoin("CountryId", "Country");
        var address = table.addDetail("Address", "Id", "CustomerId");
        address.addInt64Id();
        address.addInt64("CustomerId");
        address.setUiVisible(false);
        var phone = address.addDetail("Phone", "Id", "AddressId");
        phone.addInt64Id();
        phone.addInt64("AddressId");
        definition.updateReferences();
        var context = new ItemFactBoxContext(box, null, definition, null);
        var result = box.createProvider().getData(context);
        var data = Json.deserialize(Json.serialize(result), DataModuleStructureFactBoxData.class);
        assertEquals("Customers", data.moduleName());
        assertEquals(1, data.stockCount());
        assertEquals(3, data.tableCount());
        assertEquals(2, data.visibleTableCount());
        var root = data.table();
        assertEquals(1, root.joinCount());
        assertEquals(3, root.fieldCount());
        assertEquals(table.fields().stream().filter(FieldDef::isVisible).count(), root.visibleFieldCount());
        var field = root.fields().get(1);
        assertEquals("Name", field.name());
        assertEquals(40, field.maxLength());
        assertTrue(field.isRequired());
        assertTrue(field.isReadOnly());
        assertTrue(field.flags().contains("ReadOnlyUI"));
        assertFalse(root.fields().getLast().isVisible());
        assertEquals(List.of("Address"), root.detailNames());
        var child = root.details().getFirst();
        assertFalse(child.isUiVisible());
        assertTrue(child.isDetail());
        assertEquals("Customer", child.masterName());
        assertEquals("CustomerId", child.detailField());
        assertEquals("Phone", child.details().getFirst().name());
    }
}
