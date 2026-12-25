/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.tests.fx;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.layout.HBox;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tripous.data.DataColumn;
import tripous.data.DataModule;
import tripous.data.Db;
import tripous.data.DbConnectionInfo;
import tripous.data.DbSchemas;
import tripous.data.MemTable;
import tripous.data.ModuleDef;
import tripous.desktop.fx.TripousDesktopException;
import tripous.desktop.fx.UiDetailTableInfo;
import tripous.desktop.fx.UiItemContext;
import tripous.desktop.fx.UiItemInfo;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises item metadata, work views and ownership of generated field bindings. */
class UiItemContextTest extends FxTest {
    //  ● Sources
    /** Supplies only the requested tables, independently of a local module definition. */
    private static DataModule source(Map<String, MemTable> tables) {
        return new DataModule() {
            /** Rejects unexpected requests, including visits to hidden branches. */
            @Override
            public MemTable getTable(String name) {
                if (!tables.containsKey(name)) {
                    throw new IllegalArgumentException(name);
                }
                return tables.get(name);
            }
        };
    }

    //  ● Metadata
    /** Keeps traversal order and direct parent links across a one-to-one branch. */
    @Test
    void resolvesVisibleTree() throws Exception {
        onFx(() -> {
            var definition = new ModuleDef();
            var root = definition.table();
            root.setName("Orders");
            var profile = root.addDetail("Profile", "Id", "OrderId");
            profile.setOneToOne(true);
            var notes = profile.addDetail("Notes", "Id", "ProfileId");
            var hidden = root.addDetail("Hidden", "Id", "OrderId");
            hidden.setUiVisible(false);
            hidden.addDetail("Skipped", "Id", "HiddenId");
            var lines = root.addDetail("Lines", "Id", "OrderId");
            try (var tblOrders = new MemTable("Orders");
                 var tblProfile = new MemTable("Profile");
                 var tblNotes = new MemTable("Notes");
                 var tblLines = new MemTable("Lines");
                 var context = new UiItemContext()) {
                var source = source(Map.of("Orders", tblOrders, "Profile", tblProfile,
                        "Notes", tblNotes, "Lines", tblLines));
                context.bindDataSource(definition, source);
                var info = context.topTableUiInfo();
                assertSame(root, info.tableDef());
                assertSame(tblOrders, info.table());
                assertEquals(1, info.oneToOneList().size());
                assertSame(tblProfile, info.oneToOneList().getFirst().table());
                assertEquals(List.of(notes, lines), info.detailList().stream().map(UiDetailTableInfo::tableDef).toList());
                var detail = info.detailList().getFirst();
                assertSame(profile, detail.parentTableDef());
                assertSame(root, info.detailList().getLast().parentTableDef());
                assertSame(tblNotes, detail.table());
                detail.setGrid(new TableView<>());
                assertNotNull(detail.grid());
                assertSame(tblLines.dataView(), context.getRowProvider(lines));
                assertThrows(TripousDesktopException.class, () -> context.bindDataSource(definition, source));
            }
            return null;
        });
    }
    /** Connects a real local module through the single-argument path. */
    @Test
    void connectsLocalModule(@TempDir Path directory) throws Exception {
        var connection = new DbConnectionInfo();
        connection.setName("Item." + UUID.randomUUID());
        connection.setConnectionString("Database=" + directory.resolve("item.db"));
        var definition = new ModuleDef();
        definition.setName("Orders");
        definition.setConnectionName(connection.name());
        definition.table().setName("Orders");
        definition.table().addIntegerId();
        Db.connections().add(connection);
        try (var module = definition.create(); var context = new UiItemContext()) {
            context.setModule(module);
            assertSame(module, context.module());
            assertSame(module.moduleDef(), context.moduleDef());
            assertSame(module.itemTable(), context.topTableUiInfo().table());
            assertSame(module.itemTable().dataView(), context.itemBinder().dataSource());
            assertThrows(TripousDesktopException.class, () -> context.setModule(module));
        } finally {
            Db.connections().remove(connection.name());
            DbSchemas.remove(connection.name());
        }
    }

    //  ● Lifetime
    /** Retries a failed connection and verifies that closing releases both editors but preserves the views. */
    @Test
    void ownsBindersAndBorrowsViews() throws Exception {
        onFx(() -> {
            var definition = new ModuleDef();
            var root = definition.table();
            root.setName("Orders");
            var field = root.addString("Title");
            var profile = root.addDetail("Profile", "Id", "OrderId");
            profile.setOneToOne(true);
            try (var tblOrders = new MemTable("Orders"); var tblProfile = new MemTable("Profile")) {
                var colTitle = new DataColumn<>("Title", String.class);
                var colName = new DataColumn<>("Name", String.class);
                tblOrders.addColumn(colTitle);
                tblProfile.addColumn(colName);
                var first = tblOrders.addRow("First");
                var last = tblOrders.addRow("Last");
                tblProfile.addRow("Name");
                tblOrders.dataView().first();
                var context = new UiItemContext();
                assertEquals(2, context.columnCount());
                context.setColumnCount(0);
                assertEquals(1, context.columnCount());
                context.setColumnCount(4);
                assertEquals(3, context.columnCount());
                assertThrows(IllegalArgumentException.class,
                        () -> context.bindDataSource(definition, source(Map.of("Orders", tblOrders))));
                assertTrue(context.binders().isEmpty());
                assertNull(context.topTableUiInfo());
                var source = source(Map.of("Orders", tblOrders, "Profile", tblProfile));
                context.bindDataSource(definition, source);
                var main = context.itemBinder();
                var other = context.createOneToOneBinder(profile);
                var binders = context.binders();
                assertEquals(List.of(main, other), binders);
                assertThrows(UnsupportedOperationException.class, binders::clear);
                context.setParentControl(new HBox());
                context.setCreateEditorFunc((def, binder) -> {
                    var edt = new TextField();
                    binder.bind(edt, colTitle, def);
                    return new HBox(edt);
                });
                var editor = context.createEditorFunc().create(field, main);
                UiItemInfo.addFieldUiInfo(context.topTableUiInfo(), field, editor);
                var info = context.topTableUiInfo().fieldList().getFirst();
                assertSame(editor, info.control());
                assertSame(root, info.tableDef());
                assertSame(tblOrders, info.table());
                assertSame(field, info.fieldDef());
                assertEquals("Title", info.fieldName());
                other.bind(new TextField(), colName);
                assertSame(first, context.currentRow());
                tblOrders.dataView().last();
                assertSame(last, context.currentRow());
                var edt = (TextField) ((HBox) editor).getChildren().getFirst();
                assertEquals("Last", edt.getText());
                context.close();
                context.close();
                assertTrue(binders.isEmpty());
                assertTrue(main.bindings().isEmpty());
                assertTrue(other.bindings().isEmpty());
                assertNull(context.parentControl());
                assertNull(context.createEditorFunc());
                assertThrows(IllegalStateException.class, () -> context.bindDataSource(definition, source));
                tblOrders.dataView().first();
                assertSame(first, tblOrders.dataView().current());
                assertEquals("Last", edt.getText());
                assertNotNull(tblProfile.dataView().current());
            }
            return null;
        });
    }
}
