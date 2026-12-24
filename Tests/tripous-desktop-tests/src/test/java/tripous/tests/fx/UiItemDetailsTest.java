/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.tests.fx;

import java.util.List;
import java.util.NoSuchElementException;
import java.util.TreeMap;

import javafx.geometry.Orientation;
import javafx.scene.Scene;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.SplitPane;
import javafx.scene.control.Tab;
import javafx.scene.control.TabPane;
import javafx.scene.control.TextField;
import javafx.scene.control.TitledPane;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.VBox;
import org.junit.jupiter.api.Test;
import tripous.data.DataColumn;
import tripous.data.DataModule;
import tripous.data.MemTable;
import tripous.data.ModuleDef;
import tripous.desktop.fx.ItemPage;
import tripous.desktop.fx.Ui;
import tripous.desktop.fx.UiItemDetails;
import tripous.desktop.fx.UiItemPage;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises automatic detail layout with real work views and JavaFX controls. */
class UiItemDetailsTest extends FxTest {
    /** Supplies a distinct work table for each definition without requiring a database. */
    private static final class Source extends DataModule {
        private final TreeMap<String, MemTable> tables = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);

        //  ● Construction
        /** Creates empty tables for the complete tree. */
        Source(ModuleDef def) {
            for (var table : def.getTables()) {
                tables.put(table.name(), new MemTable(table.name()));
            }
        }

        //  ● Work tables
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
}
