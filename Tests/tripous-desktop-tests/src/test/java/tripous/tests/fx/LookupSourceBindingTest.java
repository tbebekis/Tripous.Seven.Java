/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.tests.fx;

import java.sql.SQLException;
import java.util.NoSuchElementException;

import javafx.collections.FXCollections;
import javafx.scene.control.ComboBox;
import org.junit.jupiter.api.Test;
import tripous.TypeStore;
import tripous.data.DataColumn;
import tripous.data.DataRegistry;
import tripous.data.DataTable;
import tripous.data.FieldDef;
import tripous.data.FieldFlags;
import tripous.data.LookupDef;
import tripous.data.LookupItem;
import tripous.data.LookupSource;
import tripous.data.MemTable;
import tripous.data.TableDef;
import tripous.desktop.fx.ItemBinder;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Exercises registry and form-owned lookups through the item binder. */
class LookupSourceBindingTest extends FxTest {
    private enum Priority {
        Normal, Urgent
    }

    //  ● Private methods
    /** Builds a local source with a null option and an extra snapshot column. */
    static LookupSource countries(String tableName) {
        var def = new LookupDef();
        def.setName("Countries");
        var source = def.setUseNullItem(true).setTableName(tableName).create();
        var tbl = new DataTable();
        tbl.addColumn(new DataColumn<>("Id", Integer.class));
        tbl.addColumn(new DataColumn<>("Name", String.class));
        tbl.addColumn(new DataColumn<>("Code", String.class));
        tbl.loadRow(10, "Greece", "GR");
        tbl.loadRow(20, "Italy", "IT");
        source.loadFrom(tbl);
        return source;
    }

    //  ● Definition resolution
    /** Resolves both name overloads case-insensitively and uses the field lookup by default. */
    @Test
    void resolvesRegisteredLookups() throws Exception {
        onFx(() -> {
            TypeStore.register(Priority.class);
            var def = DataRegistry.addLookup("FxPriority").setEnumTypeName(Priority.class.getName());
            var tbl = new MemTable("Tasks");
            var colPriority = new DataColumn<>("Priority", Long.class);
            tbl.addColumn(colPriority);
            tbl.loadRow(1L);
            var cbo = new ComboBox<LookupItem>();
            var field = new FieldDef().setLookupSource("fxpriority");
            try (var binder = new ItemBinder(tbl.dataView())) {
                binder.bindLookup(cbo, colPriority, field);
                assertEquals("Urgent", cbo.getValue().toString());
                cbo.getSelectionModel().select(0);
                assertEquals(0L, tbl.currentRow().get(colPriority));
                binder.clear();
                binder.bindLookup(cbo, colPriority, "FXPRIORITY");
                assertEquals("Normal", cbo.getValue().displayText());
                binder.clear();
                field.setLookupSource("Unknown").setFlags(FieldFlags.ReadOnlyUI);
                binder.bindLookup(cbo, colPriority, "FxPriority", field);
                assertTrue(cbo.isDisabled());
                cbo.getSelectionModel().select(1);
                assertEquals(0L, tbl.currentRow().get(colPriority));
            } finally {
                DataRegistry.lookups().remove(def);
            }
            return null;
        });
    }
    /** Leaves controls and ownership unchanged if lookup resolution or loading fails. */
    @Test
    void rejectsUnresolvedLookups() throws Exception {
        onFx(() -> {
            var tbl = new MemTable("Tasks");
            var colKey = new DataColumn<>("Key", Integer.class);
            tbl.addColumn(colKey);
            var cbo = new ComboBox<LookupItem>();
            var original = cbo.getItems();
            var source = new LookupSource() {
                /** Simulates a failure on the first attempt to load choices. */
                @Override
                public void reload() throws SQLException {
                    throw new SQLException("Lookup unavailable");
                }
            };
            source.initialize(new LookupDef());
            try (var binder = new ItemBinder(tbl.dataView())) {
                assertThrows(IllegalArgumentException.class, () -> binder.bindLookup(cbo, colKey, new FieldDef()));
                assertThrows(IllegalArgumentException.class, () -> binder.bindLookup(cbo, colKey, " "));
                assertThrows(NoSuchElementException.class, () -> binder.bindLookup(cbo, colKey, "MissingFxLookup"));
                assertThrows(SQLException.class, () -> binder.bindLookup(cbo, colKey, source));
                assertSame(original, cbo.getItems());
                assertTrue(binder.bindings().isEmpty());
            }
            return null;
        });
    }

    //  ● Key types
    /** Rejects overflowing and fractional keys before binding, preserving exact wide keys. */
    @Test
    void checksIntegralKeysBeforeBinding() throws Exception {
        onFx(() -> {
            var tbl = new MemTable("Tasks");
            var colKey = new DataColumn<>("Key", Long.class);
            tbl.addColumn(colKey);
            tbl.loadRow(1L);
            var source = countries(null);
            var cbo = new ComboBox<LookupItem>();
            var original = cbo.getItems();
            try (var binder = new ItemBinder(tbl.dataView())) {
                for (String invalid : new String[] {"9223372036854775808", "17.5", "bad"}) {
                    source.clearList();
                    source.getList().add(new LookupItem(invalid, "Invalid"));
                    assertThrows(IllegalArgumentException.class, () -> binder.bindLookup(cbo, colKey, source));
                    assertSame(original, cbo.getItems());
                    assertTrue(binder.bindings().isEmpty());
                }
                source.clearList();
                source.getList().add(new LookupItem("9223372036854775807", "Maximum"));
                binder.bindLookup(cbo, colKey, source);
                cbo.getSelectionModel().select(0);
                assertEquals(Long.MAX_VALUE, tbl.currentRow().get(colKey));
                binder.refresh();
                assertEquals("Maximum", cbo.getValue().displayText());
            }
            return null;
        });
    }

    //  ● Application refresh
    /** Filters the product unit choices without posting a temporary selection or copying snapshots. */
    @Test
    void filtersProductUnits() throws Exception {
        onFx(() -> {
            var def = new TableDef();
            var field = def.addString("SalesUnitOfMeasureId");
            def.addJoin(field.name(), "Units", "U");
            def.addString("UnitName").setSnapshotOf("U.Name");
            var units = new DataTable();
            units.addColumn(new DataColumn<>("Id", String.class));
            units.addColumn(new DataColumn<>("Name", String.class));
            units.loadRow("EA", "Each");
            units.loadRow("BOX", "Box");
            units.loadRow("KG", "Kilogram");
            var lookup = new LookupDef();
            lookup.setName("ProductUnits");
            var source = lookup.setTableName("Units").setUseNullItem(false).create();
            source.loadFrom(units);
            var tbl = new MemTable("Product");
            var colUnit = new DataColumn<>(field.name(), String.class);
            tbl.addColumn(colUnit);
            tbl.addColumn(new DataColumn<>("UnitName", String.class));
            var row = tbl.loadRow("BOX", "Historical");
            var cbo = new ComboBox<LookupItem>();
            try (var binder = new ItemBinder(tbl.dataView())) {
                var fields = binder.fieldBindings();
                var original = binder.bindLookup(cbo, colUnit, source, field);
                var binding = fields.stream().filter(item -> item.fieldName().equals("SalesUnitOfMeasureId"))
                        .findFirst().orElseThrow();
                assertSame(original, binding);
                assertThrows(UnsupportedOperationException.class, fields::clear);
                assertSame(cbo, binding.control());
                assertSame(colUnit, binding.dataColumn());
                assertSame(tbl, binding.table());
                assertSame(field, binding.fieldDef());
                assertSame(String.class, binding.dataType());
                assertSame(source, binding.lookupSource());
                assertNull(binding.locatorDef());
                assertNull(binding.locatorMapPlan());
                var choices = FXCollections.<LookupItem>observableArrayList();
                choices.add(new LookupItem(null, "Use Base Unit", true));
                for (var item : binding.lookupSource().getList()) {
                    if (!"KG".equals(item.value())) {
                        choices.add(item);
                    }
                }
                var selected = source.findItem(row.get(colUnit));
                binding.runRefreshing(() -> {
                    cbo.setItems(choices);
                    cbo.setValue(choices.getFirst());
                    cbo.setValue(selected);
                });
                assertSame(selected, cbo.getValue());
                assertEquals(3, cbo.getItems().size());
                assertEquals("BOX", row.get(colUnit));
                assertEquals("Historical", row.get("UnitName"));
                assertFalse(tbl.hasChanges());
                cbo.getSelectionModel().select(1);
                assertEquals("EA", row.get(colUnit));
                assertEquals("Each", row.get("UnitName"));
                binder.clear();
                assertTrue(fields.isEmpty());
            }
            return null;
        });
    }
    /** Nested and exceptional updates restore the previous guard even during a forced refresh. */
    @Test
    void restoresRefreshState() throws Exception {
        onFx(() -> {
            var tbl = new MemTable("Orders");
            var col = new DataColumn<>("CountryId", Integer.class);
            tbl.addColumn(col);
            var row = tbl.loadRow(10);
            var cbo = new ComboBox<LookupItem>();
            try (var binder = new ItemBinder(tbl.dataView())) {
                binder.bindLookup(cbo, col, countries("Country"));
                var binding = binder.fieldBindings().getFirst();
                var failure = new IllegalStateException("Refresh failed");
                assertFalse(binding.isRefreshing());
                assertSame(failure, assertThrows(IllegalStateException.class, () -> binding.runRefreshing(() -> {
                    assertTrue(binding.isRefreshing());
                    binding.runRefreshing(() -> cbo.getSelectionModel().select(2));
                    assertTrue(binding.isRefreshing());
                    assertSame(failure, assertThrows(IllegalStateException.class,
                            () -> binding.runRefreshing(() -> { throw failure; })));
                    assertTrue(binding.isRefreshing());
                    assertEquals(10, row.get(col));
                    binding.refresh();
                    assertEquals(10, cbo.getValue().value());
                    assertTrue(binding.isRefreshing());
                    throw failure;
                })));
                assertFalse(binding.isRefreshing());
                cbo.getSelectionModel().select(2);
                assertEquals(20, row.get(col));
            }
            return null;
        });
    }

    //  ● Snapshots
    /** Writes the mapped source columns only on user changes and clears them for the null item. */
    @Test
    void mapsJoinSnapshots() throws Exception {
        onFx(() -> {
            var table = new TableDef();
            var field = table.addInteger("CountryId");
            table.addJoin("CountryId", "Country", "C");
            table.addString("CountryName").setSnapshotOf("C.Name");
            table.addString("CountryCode").setSnapshotOf("C.Code");
            var tbl = new MemTable("Customers");
            var colKey = new DataColumn<>("CountryId", Integer.class);
            tbl.addColumn(colKey);
            tbl.addColumn(new DataColumn<>("CountryName", String.class));
            tbl.addColumn(new DataColumn<>("CountryCode", String.class));
            tbl.loadRow(10, "Historical", "Old");
            tbl.loadRow(99, "Other", "XX");
            var source = countries("Country");
            var cbo = new ComboBox<LookupItem>();
            try (var binder = new ItemBinder(tbl.dataView())) {
                binder.bindLookup(cbo, colKey, source, field);
                var row = tbl.currentRow();
                assertEquals("Greece", cbo.getValue().displayText());
                binder.refresh();
                assertEquals("Historical", row.get("CountryName"));
                binder.dataSource().next();
                assertNull(cbo.getValue());
                assertEquals(99, tbl.currentRow().get(colKey));
                assertEquals("XX", tbl.currentRow().get("CountryCode"));
                binder.dataSource().first();
                cbo.getSelectionModel().select(2);
                assertEquals(20, row.get(colKey));
                assertEquals("Italy", row.get("CountryName"));
                assertEquals("IT", row.get("CountryCode"));
                cbo.getSelectionModel().select(0);
                assertTrue(cbo.getValue().isNullItem());
                assertNull(row.get(colKey));
                assertNull(row.get("CountryName"));
                assertNull(row.get("CountryCode"));
                row.set(colKey, 10);
                assertEquals("Greece", cbo.getValue().toString());
                assertNull(row.get("CountryName"));
            }
            cbo.getSelectionModel().select(2);
            assertEquals(10, tbl.currentRow().get(colKey));
            assertEquals(3, source.getList().size());
            return null;
        });
    }
    /** Falls back to the source table and then lookup name when there is no join. */
    @Test
    void respectsRequiredKeysAndSnapshotFallbacks() throws Exception {
        onFx(() -> {
            for (String name : new String[] {"Country", null}) {
                var table = new TableDef();
                var field = table.addString("CountryId");
                if (name == null) {
                    field.addFlags(FieldFlags.Required);
                } else {
                    field.setNullable(false);
                }
                table.addString("Code").setSnapshotOf((name == null ? "Countries" : name) + ".Code");
                var tbl = new MemTable("Customers");
                var colKey = new DataColumn<>("CountryId", String.class);
                tbl.addColumn(colKey);
                tbl.addColumn(new DataColumn<>("Code", String.class));
                tbl.loadRow("10", "Old");
                var cbo = new ComboBox<LookupItem>();
                try (var binder = new ItemBinder(tbl.dataView())) {
                    binder.bindLookup(cbo, colKey, countries(name), field);
                    cbo.getSelectionModel().select(0);
                    assertEquals("10", tbl.currentRow().get(colKey));
                    assertEquals("Old", tbl.currentRow().get("Code"));
                    assertEquals(10, cbo.getValue().value());
                    cbo.getSelectionModel().select(2);
                    assertEquals("20", tbl.currentRow().get(colKey));
                    assertEquals("IT", tbl.currentRow().get("Code"));
                }
            }
            return null;
        });
    }

    //  ● Source lifetime
    /** Refreshes a replaced list without posting an intermediate null or a stale key. */
    @Test
    void refreshesPreloadedChoices() throws Exception {
        onFx(() -> {
            var tbl = new MemTable("Customers");
            var colKey = new DataColumn<>("CountryId", Integer.class);
            tbl.addColumn(colKey);
            tbl.loadRow(10);
            var source = countries(null);
            var cbo = new ComboBox<LookupItem>();
            try (var binder = new ItemBinder(tbl.dataView())) {
                binder.bindLookup(cbo, colKey, source);
                source.clearList();
                binder.refresh();
                assertTrue(cbo.getItems().isEmpty());
                assertNull(cbo.getValue());
                assertEquals(10, tbl.currentRow().get(colKey));
                var replacement = new LookupItem(10, "New name");
                source.getList().add(replacement);
                binder.refresh();
                assertSame(replacement, cbo.getValue());
                cbo.getSelectionModel().clearSelection();
                assertNull(tbl.currentRow().get(colKey));
            }
            return null;
        });
    }
}
