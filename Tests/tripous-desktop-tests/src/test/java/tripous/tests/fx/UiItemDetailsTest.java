/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.tests.fx;

import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.NoSuchElementException;
import java.util.TreeMap;

import javafx.geometry.Orientation;
import javafx.scene.Scene;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.SplitPane;
import javafx.scene.control.Tab;
import javafx.scene.control.TabPane;
import javafx.scene.control.TextField;
import javafx.scene.control.TitledPane;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tripous.data.DataColumn;
import tripous.data.DataMode;
import tripous.data.DataModule;
import tripous.data.DataRegistry;
import tripous.data.DateTimeDisplayMode;
import tripous.data.Db;
import tripous.data.DbConnectionInfo;
import tripous.data.DbSchemas;
import tripous.data.FieldFlags;
import tripous.data.SqlStore;
import tripous.data.MemTable;
import tripous.data.ModuleDef;
import tripous.desktop.fx.ItemPage;
import tripous.desktop.fx.TripousDesktopException;
import tripous.desktop.fx.Ui;
import tripous.desktop.fx.UiItemDetails;
import tripous.desktop.fx.UiItemPage;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises automatic detail layout with real work views and JavaFX controls. */
class UiItemDetailsTest extends FxTest {
    /** Supplies a distinct work table for each definition without requiring a database. */
    static class Source extends DataModule {
        private final TreeMap<String, MemTable> tables = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);

        //  ● Construction
        /** Creates empty tables for the complete tree. */
        Source(ModuleDef def) {
            for (var table : def.getTables()) {
                tables.put(table.name(), new MemTable(table.name()));
            }
        }

        //  ● Work tables
        /** Simulates a local module transition without replacing the work views. */
        void changeMode(DataMode mode) {
            setState(mode);
        }
        /** Returns the requested work table. */
        @Override
        public MemTable getTable(String name) {
            return tables.get(name);
        }
        /** Releases the work views and rows. */
        @Override
        public void close() {
            tables.values().forEach(MemTable::close);
            super.close();
        }
    }

    //  ● One-to-one groups
    /** Displays only direct one-to-one editors and follows the master's current row. */
    @Test
    void followsMaster() throws Exception {
        onFx(() -> {
            var def = new ModuleDef();
            var root = def.table();
            root.setName("Orders");
            root.addString("Title");
            var profile = root.addDetail("Profile", "Id", "OrderId");
            profile.setOneToOne(true);
            profile.addString("Notes").setGroup("Notes");
            var nested = profile.addDetail("Nested", "Id", "ProfileId");
            nested.setOneToOne(true);
            nested.addString("Unused");
            try (var source = new Source(def); var page = new ItemPage()) {
                var tblOrders = source.getTable("Orders");
                var tblProfile = source.getTable("Profile");
                tblOrders.addColumn(new DataColumn<>("Id", Integer.class));
                tblOrders.addColumn(new DataColumn<>("Title", String.class));
                tblProfile.addColumn(new DataColumn<>("OrderId", Integer.class));
                tblProfile.addColumn(new DataColumn<>("Notes", String.class));
                tblOrders.loadRow(1, "First");
                tblOrders.loadRow(2, "Second");
                tblProfile.loadRow(1, "A");
                tblProfile.loadRow(2, "B");
                tblProfile.setMasterField("Id");
                tblProfile.setDetailField("OrderId");
                tblOrders.addDetail(tblProfile);
                tblOrders.setDetailsActive(true);
                var context = page.context();
                context.bindDataSource(def, source);
                var panel = new VBox();
                context.setParentControl(panel);
                UiItemPage.createSinglePageLayout(context);
                assertEquals(2, panel.getChildren().size());
                assertEquals("Notes", ((TitledPane) panel.getChildren().getLast()).getText());
                assertEquals(2, context.binders().size());
                var binder = context.binders().getLast();
                assertSame(tblProfile.dataView(), binder.dataSource());
                var entries = context.topTableUiInfo().oneToOneList();
                assertTrue(entries.getLast().fieldList().isEmpty());
                assertNull(UiItemDetails.createFirstLevelDetails(context));
                var edt = (TextField) entries.getFirst().fieldList().getFirst().control();
                assertEquals("A", edt.getText());
                tblOrders.dataView().last();
                assertEquals("B", edt.getText());
                edt.setText("Edited");
                assertTrue(binder.applyPendingEdits());
                assertEquals("Edited", tblProfile.currentRow().get("Notes"));
                assertEquals("Second", tblOrders.currentRow().get("Title"));
            }
            return null;
        });
    }
    /** An incomplete second table leaves no generated controls or secondary binders behind. */
    @Test
    void retriesAfterMissingColumn() throws Exception {
        onFx(() -> {
            var def = new ModuleDef();
            def.table().setName("Orders");
            def.table().addString("Title");
            for (var name : List.of("Address", "Profile")) {
                var detail = def.table().addDetail(name, "Id", "OrderId");
                detail.setOneToOne(true);
                detail.addString("Notes");
            }
            try (var source = new Source(def); var page = new ItemPage()) {
                source.getTable("Orders").addColumn(new DataColumn<>("Title", String.class));
                source.getTable("Address").addColumn(new DataColumn<>("Notes", String.class));
                var context = page.context();
                context.bindDataSource(def, source);
                var panel = new VBox(new Label("Existing"));
                context.setParentControl(panel);
                assertThrows(NoSuchElementException.class, () -> UiItemPage.createSinglePageLayout(context));
                assertEquals(1, panel.getChildren().size());
                assertEquals(1, context.binders().size());
                assertTrue(context.itemBinder().bindings().isEmpty());
                assertTrue(context.topTableUiInfo().fieldList().isEmpty());
                assertTrue(context.topTableUiInfo().oneToOneList().getFirst().fieldList().isEmpty());
                source.getTable("Profile").addColumn(new DataColumn<>("Notes", String.class));
                UiItemPage.createSinglePageLayout(context);
                assertEquals(4, panel.getChildren().size());
                assertEquals(3, context.binders().size());
            }
            return null;
        });
    }

    //  ● Recursive details
    /** Keeps a tall memo local to its column and gives unused master space to detail tabs. */
    @Test
    void fitsMasterToFields() throws Exception {
        onFx(() -> {
            var def = new ModuleDef();
            def.table().setName("Customer");
            var names = List.of("Code", "Name", "Email", "Phone", "Website", "City", "Active", "Created", "Updated", "Notes");
            for (var name : names)
                def.table().addString(name);
            def.table().fields().get("Notes").setMemo();
            def.table().addDetail("Contact", "Id", "CustomerId");
            def.table().addDetail("Activity", "Id", "CustomerId");
            try (var source = new Source(def); var page = new ItemPage()) {
                for (var name : names)
                    source.getTable("Customer").addColumn(new DataColumn<>(name, String.class));
                var context = page.context();
                context.bindDataSource(def, source);
                context.setColumnCount(3);
                context.setParentControl(page);
                UiItemPage.createTabbedTopLayout(context);
                new Scene(page, 450, 1000);
                page.applyCss();
                var root = (VBox) page.getCenter();
                var scroll = (ScrollPane) root.getChildren().getFirst();
                var lower = (ScrollPane) root.getChildren().getLast();
                var fields = context.topTableUiInfo().fieldList();
                var nameRow = fields.get(1).control().getParent();
                var emailRow = fields.get(2).control().getParent();
                for (int width : List.of(450, 2400, 450, 2400)) {
                    page.resize(width, 1000);
                    page.layout();
                    double gap = emailRow.getLayoutY() - nameRow.getLayoutY() - nameRow.getLayoutBounds().getHeight();
                    assertEquals(6, gap, 1);
                    double height = scroll.getContent().getLayoutBounds().getHeight();
                    assertEquals(height, scroll.getViewportBounds().getHeight(), 1);
                    assertEquals(root.getHeight() - scroll.getHeight(), lower.getHeight(), 1);
                    var lastRow = fields.getLast().control().getParent();
                    if (width == 2400) {
                        assertTrue(lastRow.getLayoutX() > emailRow.getLayoutX());
                        assertTrue(lower.getHeight() > 750);
                    } else {
                        assertEquals(emailRow.getLayoutX(), lastRow.getLayoutX());
                    }
                }
                page.resize(450, 320);
                page.layout();
                assertTrue(scroll.getContent().getLayoutBounds().getHeight() > scroll.getViewportBounds().getHeight());
                assertTrue(lower.getHeight() >= 160);
            }
            return null;
        });
    }
    /** A single branch has a caption and nested splitters, with no tab for a solitary child. */
    @Test
    void buildsSingleBranch() throws Exception {
        onFx(() -> {
            var def = new ModuleDef();
            def.table().setName("Orders");
            var extra = def.table().addDetail("Extra", "Id", "OrderId");
            extra.setOneToOne(true);
            extra.addString("Memo");
            var lines = def.table().addDetail("Lines", "Id", "OrderId");
            var tags = lines.addDetail("Tags", "Id", "LineId");
            tags.addDetail("Values", "Id", "TagId");
            var hidden = lines.addDetail("Internal", "Id", "LineId");
            hidden.setUiVisible(false);
            var nested = lines.addDetail("Nested", "Id", "LineId");
            nested.setOneToOne(true);
            nested.addString("Unused");
            try (var source = new Source(def); var page = new ItemPage()) {
                source.getTable("Extra").addColumn(new DataColumn<>("Memo", String.class));
                var context = page.context();
                context.bindDataSource(def, source);
                context.setParentControl(page);
                UiItemPage.createTabbedTopLayout(context);
                var scene = new Scene(page, 850, 820);
                scene.getRoot().applyCss();
                page.layout();
                var root = (VBox) page.getCenter();
                var scroll = (ScrollPane) root.getChildren().getFirst();
                assertEquals(1, ((VBox) scroll.getContent()).getChildren().size());
                assertEquals(2, context.binders().size());
                assertTrue(context.topTableUiInfo().oneToOneList().getLast().fieldList().isEmpty());
                assertTrue(scroll.getHeight() > 0);
                assertTrue(scroll.getHeight() <= root.getHeight() - Ui.settings().detailGridMinHeight());
                var lower = (ScrollPane) root.getChildren().getLast();
                var section = (BorderPane) lower.getContent();
                assertEquals("Lines", ((Label) section.getTop()).getText());
                var split = (SplitPane) section.getCenter();
                assertEquals(Orientation.VERTICAL, split.getOrientation());
                assertEquals(2 * Ui.settings().detailGridMinHeight() + 5, split.getMinHeight());
                var infos = context.topTableUiInfo().detailList();
                assertEquals(3, infos.size());
                assertSame(infos.getFirst().grid(), ((BorderPane) split.getItems().getFirst()).getCenter());
                var inner = (SplitPane) ((BorderPane) split.getItems().getLast()).getCenter();
                assertEquals(0, inner.getMinHeight());
                var leaf = (BorderPane) ((BorderPane) inner.getItems().getLast()).getCenter();
                assertSame(infos.getLast().grid(), leaf.getCenter());
                assertEquals(0, infos.getLast().grid().getMinHeight());
                page.resize(650, 400);
                page.layout();
                assertTrue(scroll.getHeight() > 0, "Master fields must remain reachable");
                assertTrue(scroll.getHeight() <= 200);
                assertTrue(lower.getHeight() > 0);
                assertTrue(section.getHeight() > lower.getViewportBounds().getHeight());
            }
            return null;
        });
    }
    /** Applies per-parent ordering case-insensitively and keeps unlisted siblings stable. */
    @Test
    void ordersSiblingTabs() throws Exception {
        onFx(() -> {
            var def = new ModuleDef();
            def.table().setName("Orders");
            def.table().addDetail("Notes", "Id", "OrderId");
            def.table().addDetail("Images", "Id", "OrderId");
            var lines = def.table().addDetail("Lines", "Id", "OrderId");
            lines.addDetail("Prices", "Id", "LineId");
            lines.addDetail("Taxes", "Id", "LineId");
            def.detailOrder().put("ORDERS", List.of("lines", "missing", "LINES"));
            def.detailOrder().put("lines", List.of("Taxes"));
            try (var source = new Source(def); var page = new ItemPage()) {
                var context = page.context();
                context.bindDataSource(def, source);
                var tabs = (TabPane) UiItemDetails.createFirstLevelDetails(context);
                assertEquals(List.of("Lines", "Notes", "Images"), tabs.getTabs().stream().map(Tab::getText).toList());
                var split = (SplitPane) tabs.getTabs().getFirst().getContent();
                var children = (TabPane) split.getItems().getLast();
                assertEquals(List.of("Taxes", "Prices"), children.getTabs().stream().map(Tab::getText).toList());
                assertEquals(Ui.settings().detailGridMinHeight(),
                        context.topTableUiInfo().detailList().getFirst().grid().getMinHeight());
            }
            return null;
        });
    }

    //  ● Editable grids
    /** Projects only eligible declared fields, even when the schema is wider or in a different order. */
    @Test
    void projectsDetailFields() throws Exception {
        onFx(() -> {
            var def = new ModuleDef();
            def.table().setName("Orders");
            var lines = def.table().addDetail("Lines", "Id", "OrderId");
            lines.addInteger("OrderId");
            lines.addString("Hidden").setFlags(FieldFlags.Hidden);
            lines.addString("Title");
            lines.addString("Memo").setMemo();
            lines.addString("Large").setLargeMemo();
            lines.addString("Photo").setFlags(FieldFlags.Image);
            lines.addInteger("Amount").setFlags(FieldFlags.ReadOnlyUI);
            lines.addBoolean("Active");
            var empty = lines.addDetail("Internal", "Id", "LineId");
            empty.addInteger("LineId");
            empty.addString("Secret").setFlags(FieldFlags.Hidden);
            try (var source = new Source(def); var page = new ItemPage()) {
                var tbl = source.getTable("Lines");
                tbl.addColumn(new DataColumn<>("Amount", Integer.class));
                tbl.addColumn(new DataColumn<>("Active", Integer.class));
                tbl.addColumn(new DataColumn<>("OrderId", Integer.class));
                tbl.addColumn(new DataColumn<>("Hidden", String.class));
                tbl.addColumn(new DataColumn<>("Title", String.class));
                tbl.addColumn(new DataColumn<>("Other", String.class));
                tbl.loadRow(1, 0, 7, "Secret", "One", "Other");
                tbl.loadRow(2, 1, 7, "Secret", "Two", "Other");
                tbl.dataView().last();
                var tblInternal = source.getTable("Internal");
                tblInternal.addColumn(new DataColumn<>("LineId", Integer.class));
                tblInternal.addColumn(new DataColumn<>("Secret", String.class));
                tblInternal.loadRow(1, "Secret");
                var context = page.context();
                context.bindDataSource(def, source);
                context.setParentControl(page);
                UiItemPage.createTabbedTopLayout(context);
                var infos = context.topTableUiInfo().detailList();
                var grid = infos.getFirst().grid();
                assertEquals(List.of("Title", "Amount", "Active"),
                        grid.getColumns().stream().map(col -> col.getId()).toList());
                assertTrue(grid.isEditable());
                assertTrue(grid.getColumns().getFirst().isEditable());
                assertFalse(grid.getColumns().get(1).isEditable());
                assertEquals(1, grid.getSelectionModel().getSelectedIndex());
                grid.getSelectionModel().clearAndSelect(0);
                assertSame(tbl.rows().getFirst(), tbl.currentRow());
                tbl.dataView().last();
                assertSame(tbl.currentRow(), grid.getSelectionModel().getSelectedItem());
                assertTrue(infos.getLast().grid().getColumns().isEmpty());
                assertNotNull(infos.getLast().gridBinder());
                context.close();
                assertNull(infos.getFirst().gridBinder());
                assertNull(infos.getLast().grid());
                assertFalse(grid.isEditable());
                assertTrue(grid.getColumns().isEmpty());
                tbl.dataView().first();
                assertTrue(grid.getItems().isEmpty());
            }
            return null;
        });
    }
    /** The selected parent determines the visible rows in the next grid. */
    @Test
    void filtersSubdetails() throws Exception {
        onFx(() -> {
            var def = new ModuleDef();
            def.table().setName("Orders");
            var lines = def.table().addDetail("Lines", "Id", "OrderId");
            lines.addInteger("Id");
            lines.addDetail("Tags", "Id", "LineId").addString("Tag");
            try (var source = new Source(def); var page = new ItemPage()) {
                var tblLines = source.getTable("Lines");
                var tblTags = source.getTable("Tags");
                tblLines.addColumn(new DataColumn<>("Id", Integer.class));
                tblTags.addColumn(new DataColumn<>("LineId", Integer.class));
                tblTags.addColumn(new DataColumn<>("Tag", String.class));
                tblLines.loadRow(10);
                tblLines.loadRow(20);
                tblTags.loadRow(10, "A");
                tblTags.loadRow(20, "B");
                tblTags.setMasterField("Id");
                tblTags.setDetailField("LineId");
                tblLines.addDetail(tblTags);
                tblLines.setDetailsActive(true);
                var context = page.context();
                context.bindDataSource(def, source);
                UiItemDetails.createFirstLevelDetails(context);
                var infos = context.topTableUiInfo().detailList();
                var gridTags = infos.getLast().grid();
                assertEquals("A", gridTags.getItems().getFirst().get("Tag"));
                infos.getFirst().grid().getSelectionModel().clearAndSelect(1);
                assertEquals(1, gridTags.getItems().size());
                assertEquals("B", gridTags.getItems().getFirst().get("Tag"));
                assertSame(tblTags.currentRow(), gridTags.getSelectionModel().getSelectedItem());
            }
            return null;
        });
    }
    /** Exercises both timestamp columns against the same physical cell without losing precision. */
    @Test
    void editsTimestamps() throws Exception {
        onFx(() -> {
            var def = new ModuleDef();
            def.table().setName("Orders");
            var lines = def.table().addDetail("Lines", "Id", "OrderId");
            lines.addDateTime("Starts").setDateTimeDisplayMode(DateTimeDisplayMode.SeparateDateAndTime);
            lines.addDateTime("Day").setDateTimeDisplayMode(DateTimeDisplayMode.DateOnly);
            lines.addDateTime("Clock").setDateTimeDisplayMode(DateTimeDisplayMode.TimeOnly);
            lines.addDateTime("Stamp");
            var stage = new Stage();
            try (var source = new Source(def); var page = new ItemPage()) {
                var tbl = source.getTable("Lines");
                var original = LocalDateTime.parse("2026-03-05T07:08:09.123456789");
                for (String name : List.of("Starts", "Day", "Clock", "Stamp")) {
                    tbl.addColumn(new DataColumn<>(name, LocalDateTime.class));
                }
                tbl.loadRow(original, original, original, original);
                var context = page.context();
                context.bindDataSource(def, source);
                context.setParentControl(page);
                UiItemPage.createTabbedTopLayout(context);
                stage.setScene(new Scene(page, 900, 520));
                stage.show();
                var info = context.topTableUiInfo().detailList().getFirst();
                var grid = info.grid();
                assertEquals(List.of("Starts", "Starts_Time", "Day", "Clock", "Stamp"),
                        grid.getColumns().stream().map(col -> col.getId()).toList());
                assertEquals(original.toLocalDate(), grid.getColumns().get(2).getCellData(0));
                assertEquals(original.toLocalTime(), grid.getColumns().get(3).getCellData(0));
                assertEquals(original, grid.getColumns().get(4).getCellData(0));
                var edt = EditableGridTest.editor(grid, 0, TextField.class);
                edt.setText("2026-03-06");
                assertTrue(info.gridBinder().applyPendingEdits());
                assertEquals(original.plusDays(1), tbl.currentRow().get("Starts"));
                edt = EditableGridTest.editor(grid, 1, TextField.class);
                edt.setText("25:10");
                assertFalse(info.gridBinder().applyPendingEdits());
                assertEquals(original.plusDays(1), tbl.currentRow().get("Starts"));
                edt.setText("15:16:17");
                assertTrue(info.gridBinder().applyPendingEdits());
                assertEquals(LocalDateTime.parse("2026-03-06T15:16:17"), tbl.currentRow().get("Starts"));
            } finally {
                stage.close();
            }
            return null;
        });
    }
    /** Loads registered choices from SQLite and posts a key and snapshot to the edited row. */
    @Test
    void editsLookup(@TempDir Path directory) throws Exception {
        var connection = new DbConnectionInfo();
        connection.setName("Details." + UUID.randomUUID());
        connection.setConnectionString("Database=" + directory.resolve("details.db"));
        var store = new SqlStore(connection);
        store.execSql("create table Country (Id integer primary key, Name text, Code text)");
        store.execSql("insert into Country values (10,'Greece','GR'),(20,'Italy','IT')");
        Db.connections().add(connection);
        var lookup = DataRegistry.addLookup("DetailCountries").setConnectionName(connection.name())
                .setTableName("Country").setUseNullItem(false);
        try {
            onFx(() -> {
                var def = new ModuleDef();
                def.table().setName("Orders");
                var lines = def.table().addDetail("Lines", "Id", "OrderId");
                lines.addInteger("CountryId").setLookupSource("detailcountries");
                lines.addString("Code").setSnapshotOf("Country.Code");
                var stage = new Stage();
                try (var source = new Source(def); var page = new ItemPage()) {
                    var tbl = source.getTable("Lines");
                    tbl.addColumn(new DataColumn<>("CountryId", Integer.class));
                    tbl.addColumn(new DataColumn<>("Code", String.class));
                    var first = tbl.loadRow(10, "Old");
                    var second = tbl.loadRow(20, "Other");
                    var context = page.context();
                    context.bindDataSource(def, source);
                    page.bind();
                    page.applyIdColumnsVisible(false);
                    assertTrue(page.getDetailInfo("Lines").grid().getColumns().getFirst().isVisible());
                    stage.setScene(new Scene(page, 700, 500));
                    stage.show();
                    var info = context.topTableUiInfo().detailList().getFirst();
                    var grid = info.grid();
                    assertFalse(grid.getColumns().getLast().isEditable());
                    var cbo = EditableGridTest.editor(grid, 0, ComboBox.class);
                    assertEquals("Greece", cbo.getValue().toString());
                    cbo.getSelectionModel().selectLast();
                    assertTrue(info.gridBinder().applyPendingEdits());
                    assertEquals(20, first.get("CountryId"));
                    assertEquals("IT", first.get("Code"));
                    assertEquals("Other", second.get("Code"));
                } finally {
                    stage.close();
                }
                return null;
            });
        } finally {
            DataRegistry.lookups().remove(lookup);
            Db.connections().remove(connection.name());
            DbSchemas.remove(connection.name());
        }
    }
    /** Failure while opening a sibling releases the already attached grid and permits retry. */
    @Test
    void rollsBackGrids() throws Exception {
        onFx(() -> {
            var def = new ModuleDef();
            def.table().setName("Orders");
            def.table().addDetail("Lines", "Id", "OrderId").addString("Title");
            def.table().addDetail("Tags", "Id", "OrderId").addString("Tag");
            try (var source = new Source(def); var page = new ItemPage()) {
                var tbl = source.getTable("Tags");
                tbl.addColumn(new DataColumn<>("Id", Integer.class));
                var context = page.context();
                context.bindDataSource(def, source);
                context.setParentControl(page);
                assertThrows(IllegalArgumentException.class, () -> UiItemPage.createTabbedTopLayout(context));
                assertNull(context.topTableUiInfo().detailList().getFirst().grid());
                assertNull(page.getCenter());
                tbl.addColumn(new DataColumn<>("Tag", String.class));
                UiItemPage.createTabbedTopLayout(context);
                assertNotNull(context.topTableUiInfo().detailList().getLast().gridBinder());
            }
            return null;
        });
    }

    //  ● Page lifetime
    /** Relays master navigation, posts one-to-one edits and detaches on close. */
    @Test
    void bindsPageOnce() throws Exception {
        onFx(() -> {
            var def = new ModuleDef();
            def.table().setName("Orders");
            def.table().addString("Title");
            var extra = def.table().addDetail("Extra", "Id", "OrderId");
            extra.setOneToOne(true);
            extra.addInteger("Qty");
            try (var source = new Source(def); var page = new ItemPage()) {
                assertThrows(IllegalStateException.class, page::bind);
                var tbl = source.getTable("Orders");
                tbl.addColumn(new DataColumn<>("Title", String.class));
                var first = tbl.loadRow("First");
                var second = tbl.loadRow("Second");
                var tblExtra = source.getTable("Extra");
                tblExtra.addColumn(new DataColumn<>("Qty", Integer.class));
                var row = tblExtra.loadRow(1);
                page.context().bindDataSource(def, source);
                page.bind(2);
                assertInstanceOf(ScrollPane.class, assertInstanceOf(SplitPane.class, page.getCenter()).getItems().getFirst());
                assertTrue(page.isBindingDone());
                assertThrows(TripousDesktopException.class, page::bind);
                assertEquals(2, page.binders().size());
                assertSame(page.itemBinder(), page.binders().getFirst());
                var events = new ArrayList<Object>();
                page.addCurrentRowChangingListener(args -> events.add(page.currentRow()));
                page.addCurrentRowChangedListener(args -> events.add(page.currentRow()));
                tbl.dataView().last();
                assertEquals(List.of(first, second), events);
                var info = page.context().topTableUiInfo().oneToOneList().getFirst();
                var edt = (TextField) info.fieldList().getFirst().control();
                edt.setText("bad");
                assertFalse(page.applyPendingEdits());
                edt.setText("12");
                assertTrue(page.applyPendingEdits());
                assertEquals(12, row.get("Qty"));
                page.setReadOnly(true);
                assertFalse(edt.isEditable());
                page.context().close();
                tbl.dataView().first();
                assertEquals(2, events.size());
                assertNull(page.getCenter());
                assertFalse(page.isBindingDone());
                assertThrows(IllegalStateException.class, page::bind);
            }
            return null;
        });
    }
    /** Applies field and column policies across mode changes and temporary locks. */
    @Test
    void restoresPagePolicy() throws Exception {
        onFx(() -> {
            var def = new ModuleDef();
            def.table().setName("Orders");
            def.table().addString("Title").setFlags(FieldFlags.ReadOnlyEdit);
            var lines = def.table().addDetail("Lines", "Id", "OrderId");
            lines.addInteger("OtherId");
            lines.addString("Code").setFlags(FieldFlags.ReadOnlyEdit);
            lines.addString("Locked").setFlags(FieldFlags.ReadOnlyUI);
            try (var source = new Source(def); var page = new ItemPage()) {
                var tbl = source.getTable("Orders");
                tbl.addColumn(new DataColumn<>("Title", String.class));
                tbl.loadRow("First");
                var tblLines = source.getTable("Lines");
                tblLines.addColumn(new DataColumn<>("OtherId", Integer.class));
                tblLines.addColumn(new DataColumn<>("Code", String.class));
                tblLines.addColumn(new DataColumn<>("Locked", String.class));
                tblLines.loadRow(1, "A", "B");
                page.context().bindDataSource(def, source);
                page.setReadOnly(true);
                page.bind();
                var edt = (TextField) page.context().topTableUiInfo().fieldList().getFirst().control();
                var info = page.getDetailInfo("Lines");
                var grid = info.grid();
                assertFalse(grid.isEditable());
                assertFalse(info.toolBar().isVisible());
                page.setReadOnly(false);
                assertTrue(grid.isEditable());
                assertTrue(info.toolBar().isVisible());
                assertFalse(edt.isEditable());
                assertFalse(grid.getColumns().get(1).isEditable());
                source.changeMode(DataMode.Insert);
                page.refresh();
                assertTrue(edt.isEditable());
                assertTrue(grid.getColumns().get(1).isEditable());
                page.applyIdColumnsVisible(false);
                assertFalse(grid.getColumns().getFirst().isVisible());
                assertTrue(grid.getColumns().get(1).isVisible());
                page.applyIdColumnsVisible(true);
                assertTrue(grid.getColumns().getFirst().isVisible());
                page.setReadOnly(true);
                page.setReadOnly(false);
                assertTrue(edt.isEditable());
                assertFalse(grid.getColumns().getLast().isEditable());
                source.changeMode(DataMode.Edit);
                page.refresh();
                assertFalse(edt.isEditable());
                assertFalse(grid.getColumns().get(1).isEditable());
            }
            return null;
        });
    }
    /** Restores the saved row and column on the next JavaFX turn. */
    @Test
    void restoresDetailCell() throws Exception {
        var def = new ModuleDef();
        def.table().setName("Orders");
        var lines = def.table().addDetail("Lines", "Id", "OrderId");
        lines.addString("Code");
        lines.addString("Title");
        try (var source = new Source(def)) {
            var page = onFx(ItemPage::new);
            try {
                onFx(() -> {
                    var tbl = source.getTable("Lines");
                    tbl.addColumn(new DataColumn<>("Code", String.class));
                    tbl.addColumn(new DataColumn<>("Title", String.class));
                    tbl.loadRow("1", "First");
                    tbl.loadRow("2", "Second");
                    page.context().bindDataSource(def, source);
                    page.bind();
                    var grid = page.getDetailInfo("Lines").grid();
                    grid.getSelectionModel().clearAndSelect(1, grid.getColumns().getLast());
                    grid.getFocusModel().focus(1, grid.getColumns().getLast());
                    var cells = page.captureDetailGridSelection();
                    assertEquals(new ItemPage.DetailGridSelection(1, "Title"), cells.get(grid));
                    grid.getSelectionModel().clearAndSelect(0, grid.getColumns().getFirst());
                    page.restoreDetailGridSelection(cells);
                    cells.clear();
                    return null;
                });
                onFx(() -> {
                    var grid = page.getDetailInfo("Lines").grid();
                    assertEquals(1, grid.getSelectionModel().getSelectedIndex());
                    assertSame(grid.getColumns().getLast(), grid.getFocusModel().getFocusedCell().getTableColumn());
                    return null;
                });
            } finally {
                onFx(() -> {
                    page.close();
                    return null;
                });
            }
        }
    }
}
