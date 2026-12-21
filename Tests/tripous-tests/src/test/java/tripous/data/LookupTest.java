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
import tripous.TypeStore;
import tripous.UserLevel;

import java.nio.file.Path;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Covers descriptor validation, lazy loading and source-specific behavior. */
public class LookupTest {
    private enum Priority {
        Normal, Urgent
    }

    private enum LocalCode {
        Sample;

        /** Returns a code independent of the declaration order. */
        public int value() {
            return 82;
        }
    }

    /** Supplies application choices without querying a database. */
    public static class CustomLookup extends LookupSource {
        /** Demonstrates a registered override. */
        @Override
        public void reload() {
            clearList();
            list.add(new LookupItem(17, lookupDef().name()));
        }
    }

    /** Cannot be created by the type store. */
    public abstract static class AbstractLookup extends LookupSource {
    }

    /** Requires an argument. */
    public static class ParameterLookup extends LookupSource {
        /** Creates an explicitly initialized source. */
        public ParameterLookup(LookupDef def) {
            initialize(def);
        }
    }

    //  ● Test data
    /** Creates a descriptor with the default field names. */
    private static LookupDef definition() {
        var def = new LookupDef();
        def.setName("Country");
        return def;
    }

    //  ● Definitions
    /** Checks defaults, notification names, JSON and independent sources. */
    @Test
    void descriptorRoundTrip() {
        var def = definition();
        assertSame(LookupSource.class, TypeStore.get(def.className()));
        assertEquals("Country", def.form());
        assertEquals("Id", def.valueField());
        assertEquals("Name", def.displayField());
        assertEquals(DbConfig.defaultConnectionName(), def.connectionName());
        var changes = new ArrayList<String>();
        def.addPropertyChangedListener(args -> changes.add(args.propertyName()));
        def.setUseNullItem(true).setValueField("Code").setDisplayField("Title").setTableName("Countries")
                .setConnectionName("Sample").setSqlText("select Code, Title from Countries").setForm("CountryEditor");
        def.setUseNullItem(true);
        assertEquals(List.of("useNullItem", "valueField", "displayField", "tableName", "connectionName",
                "sqlText", "form"), changes);
        String json = Json.serialize(def);
        assertTrue(json.contains("\"UseNullItem\""));
        var copy = Json.deserialize(json, LookupDef.class);
        assertEquals(json, Json.serialize(copy));
        assertSame(copy, copy.create().lookupDef());
        assertNotSame(copy.create(), copy.create());
        copy.clear();
        copy.setName("City");
        assertEquals("City", copy.form());
        assertEquals("Id", copy.valueField());
        assertFalse(copy.useNullItem());
    }
    /** Rejects bad descriptors before loading any choices. */
    @Test
    void rejectsInvalidDefinitions() {
        assertThrows(IllegalStateException.class, new LookupDef()::create);
        assertThrows(IllegalStateException.class, definition().setDisplayField(" ")::create);
        assertThrows(IllegalStateException.class, definition().setValueField(null)::create);
        TypeStore.register(AbstractLookup.class);
        TypeStore.register(ParameterLookup.class);
        for (String invalid : List.of("MissingLookupType", AbstractLookup.class.getName(),
                ParameterLookup.class.getName(), LookupSource.class.getName())) {
            assertThrows(IllegalStateException.class, definition().setEnumTypeName(invalid)::create);
            if (!invalid.equals(LookupSource.class.getName())) {
                assertThrows(IllegalStateException.class, definition().setClassName(invalid)::create);
            }
        }
        assertThrows(IllegalArgumentException.class, () -> definition().setTableName("Bad;Name").create().getList());
    }
    /** An alias resolves to a subclass and repeated initialization retains the first descriptor. */
    @Test
    void createsCustomSource() throws SQLException {
        TypeStore.register("Sample.Countries", CustomLookup.class);
        var def = definition().setClassName("sample.countries");
        var source = def.create();
        assertInstanceOf(CustomLookup.class, source);
        source.initialize(new LookupDef());
        assertSame(def, source.lookupDef());
        assertEquals("Country", source.findItem("17").displayText());
        var items = source.getList();
        def.setName("Currency");
        source.reload();
        assertSame(items, source.getList());
        assertEquals("Currency", items.getFirst().displayText());
    }

    //  ● In-memory sources
    /** Stable values take precedence over ordinals, including when resolved by name. */
    @Test
    void loadsEnumValues() throws SQLException {
        TypeStore.register(UserLevel.class);
        var source = definition().setEnumTypeName(UserLevel.class.getName()).setUseNullItem(true).create();
        var items = source.getList();
        assertTrue(items.getFirst().isNullItem());
        assertSame(items.getFirst(), source.findItem(null));
        assertEquals("God", source.findItem(0x1000).toString());
        assertNull(source.findItem(UserLevel.God.ordinal()));
        source.loadFrom(Priority.Urgent);
        assertSame(items, source.getList());
        assertEquals("Urgent", source.findItem(1).toString());
        source.loadFrom(LocalCode.class);
        assertEquals("Sample", source.findItem(82).toString());
        source.loadFrom(UserLevel.class);
        assertEquals("God", source.findItem("4096").toString());
        source.clearList();
        assertTrue(source.getList().isEmpty());
        source.reload();
        assertSame(items, source.getList());
        assertEquals(UserLevel.values().length + 1, items.size());
    }
    /** Column lookup is case-insensitive and failed validation preserves loaded choices. */
    @Test
    void retainsSourceRows() throws SQLException {
        var source = definition().create();
        try (var tbl = new DataTable()) {
            tbl.addColumn(new DataColumn<>("ID", Long.class));
            tbl.addColumn(new DataColumn<>("NAME", String.class));
            tbl.addColumn(new DataColumn<>("Code", String.class));
            var row = tbl.loadRow(15L, "Greece", "GR");
            tbl.loadRow(null, null, "XX");
            source.loadFrom(tbl);
            var item = source.findItem(15);
            assertSame(row, item.row());
            assertEquals("GR", item.row().get("Code"));
            assertSame(item, source.findItem("15"));
            assertEquals("", source.findItem(null).toString());
            assertFalse(source.findItem(null).isNullItem());
            assertNull(source.findItem("missing"));
            source.lookupDef().setDisplayField("Missing");
            assertThrows(IllegalStateException.class, () -> source.loadFrom(tbl));
            assertSame(item, source.findItem(15L));
            source.select(" ");
            assertTrue(source.getList().isEmpty());
        }
    }

    //  ● SQLite
    /** Reload observes committed changes, preserves list identity and respects source priority. */
    @Test
    void loadsSqliteChoices(@TempDir Path folder) throws SQLException {
        var info = new DbConnectionInfo();
        info.setName("SqliteLookupTest");
        info.setConnectionString("Database=" + folder.resolve("choices.db"));
        Db.connections().add(info);
        try {
            var store = SqlStores.createSqlStore(info);
            TypeStore.register(Priority.class);
            var def = definition().setConnectionName(info.name()).setTableName("main.Country")
                    .setSqlText("select * from Country where Id = 2").setEnumTypeName(Priority.class.getName());
            var source = def.create();
            store.execSql("create table Country (Id integer primary key, Name text)");
            store.execSql("insert into Country values (1, 'Greece')");
            var items = source.getList();
            assertEquals("Greece", source.findItem(1).toString());
            store.execSql("insert into Country values (2, 'Italy')");
            assertSame(items, source.getList());
            assertEquals(1, items.size());
            source.clearList();
            assertTrue(source.getList().isEmpty());
            source.reload();
            assertEquals(2, items.size());
            def.setTableName(null);
            source.reload();
            assertEquals(1, items.size());
            assertEquals("Italy", items.getFirst().row().get("Name"));
            def.setSqlText(null);
            source.reload();
            assertEquals("Normal", items.getFirst().toString());
            def.setEnumTypeName(null);
            source.reload();
            assertEquals(2, items.size());
            def.setName("MissingCountry");
            source.reload();
            assertTrue(items.isEmpty());
            items.add(new LookupItem(5, "Manual"));
            assertEquals("Manual", source.findItem(5).displayText());
        } finally {
            Db.connections().remove(info.name());
        }
    }
}
