/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.tests.fx;

import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;

import javafx.scene.Scene;
import javafx.scene.control.Label;
import javafx.scene.control.ListView;
import javafx.scene.control.SplitPane;
import javafx.scene.control.Tab;
import javafx.scene.control.TabPane;
import javafx.scene.control.TableView;
import javafx.scene.layout.BorderPane;
import javafx.stage.Stage;
import org.junit.jupiter.api.Test;
import tripous.AppUser;
import tripous.TypeStore;
import tripous.UserContext;
import tripous.UserLevel;
import tripous.data.DataColumn;
import tripous.data.DataModuleStructureFactBoxProvider;
import tripous.data.ItemFactBoxContext;
import tripous.data.ItemFactBoxProvider;
import tripous.data.ModuleDef;
import tripous.desktop.fx.FormDef;
import tripous.desktop.fx.ItemFactBoxControl;
import tripous.desktop.fx.ItemInfoFactBoxControl;
import tripous.desktop.fx.ItemPage;
import tripous.desktop.fx.Ui;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises local item inspectors through the public page and live JavaFX controls. */
public class ItemPageFactBoxTest extends FxTest {
    /** Reports the selected row or simulates a failure on the second order. */
    public static class OrderProvider extends ItemFactBoxProvider {
        /** Reads the captured key from the provider request. */
        @Override
        public Object getData(ItemFactBoxContext context) throws SQLException {
            if ("Failure".equals(context.factBoxDef().name()) && Integer.valueOf(1).equals(context.keyValue())) {
                throw new SQLException("Unavailable");
            }
            return context.factBoxDef().name() + "-" + context.keyValue();
        }
    }

    /** Displays the latest provider result as selectable section text. */
    public static class OrderControl extends ItemFactBoxControl {
        /** Replaces content on each refresh. */
        @Override
        public void bindFactBox(ItemFactBoxContext context, Object data) {
            super.bindFactBox(context, data);
            setCenter(new Label(data.toString()));
        }
    }

    /** Simulates the identity supplied by the local module. */
    private static class Source extends UiItemDetailsTest.Source {
        private UserLevel level;

        //  ● Construction
        /** Loads two orders in descending key order. */
        Source(ModuleDef def) {
            super(def);
            var tbl = getTable("Orders");
            tbl.addColumn(new DataColumn<>("Id", Integer.class));
            tbl.addColumn(new DataColumn<>("Title", String.class));
            tbl.loadRow(2, "Private order");
            tbl.loadRow(1, "Other order");
        }

        //  ● Identity
        /** Returns the current session, if any. */
        @Override
        public UserContext userContext() {
            return level == null ? null : new UserContext(AppUser.builder().userLevel(level).build());
        }
    }

    //  ● Setup
    /** Defines the master layout and registers application types. */
    private static ModuleDef definition() {
        TypeStore.register(OrderProvider.class);
        TypeStore.register(OrderControl.class);
        var def = new ModuleDef();
        def.table().setName("Orders");
        def.table().addString("Title");
        return def;
    }
    /** Returns the visible pane independently of the selected tab. */
    private static TabPane tabs(ItemPage page) {
        return (TabPane) ((SplitPane) page.getCenter()).getItems().getLast();
    }

    //  ● Local controls
    /** Combines metadata, preserves precedence and protects copy during a row notification. */
    @Test
    void mergesAndRefreshesHiddenControls() throws Exception {
        onFx(() -> {
            var def = definition();
            var form = new FormDef();
            def.factBoxes().findOrAdd("Structure").setProviderClassName(DataModuleStructureFactBoxProvider.class.getName());
            def.factBoxes().findOrAdd("Hidden").setVisible(false);
            def.factBoxes().findOrAdd("Extra").setProviderClassName(OrderProvider.class.getName())
                    .setDesktopControlClassName(OrderControl.class.getName());
            form.factBoxes().findOrAdd("extra");
            form.factBoxes().findOrAdd("Failure").setProviderClassName(OrderProvider.class.getName())
                    .setDesktopControlClassName(OrderControl.class.getName());
            form.factBoxes().findOrAdd("Missing");
            boolean enabled = Ui.settings().showDataFormFactBoxPane();
            try (var source = new Source(def); var page = new ItemPage()) {
                assertFalse(page.hasFactBoxPane());
                page.setFormDef(form);
                page.context().bindDataSource(def, source);
                page.bind();
                assertTrue(page.hasFactBoxPane());
                assertFalse(page.isFactBoxPaneVisible());
                assertTrue(page.getFactBoxText().contains("Structure"));
                assertTrue(page.getFactBoxText().contains("Failure-2"));
                Ui.settings().setShowDataFormFactBoxPane(false);
                page.toggleFactBoxPane();
                assertFalse(page.isFactBoxPaneVisible());
                Ui.settings().setShowDataFormFactBoxPane(true);
                page.toggleFactBoxPane();
                var items = tabs(page).getTabs();
                assertEquals(List.of("Info", "Extra", "Failure", "Missing"), items.stream().map(Tab::getText).toList());
                assertInstanceOf(ItemInfoFactBoxControl.class, items.getFirst().getContent());
                var control = assertInstanceOf(OrderControl.class, items.get(1).getContent());
                assertInstanceOf(Label.class, items.getLast().getContent());
                page.toggleFactBoxPane();
                var copies = new ArrayList<String>();
                page.addCurrentRowChangedListener(args -> copies.add(page.getFactBoxText()));
                source.getTable("Orders").dataView().moveTo(1);
                assertEquals(List.of(""), copies);
                assertSame(control, items.get(1).getContent());
                assertSame(page.currentRow(), control.context().row());
                assertTrue(page.getFactBoxText().contains("Extra-1"));
                assertFalse(page.getFactBoxText().contains("Failure-2"));
                assertEquals("Unavailable", ((Label) items.get(2).getContent()).getText());
                source.getTable("Orders").dataView().moveTo(0);
                assertTrue(page.getFactBoxText().contains("Failure-2"));
            } finally {
                Ui.settings().setShowDataFormFactBoxPane(enabled);
            }
            return null;
        });
    }
    /** Rechecks raw table access on copy and on refresh for every account level. */
    @Test
    void restrictsDataToAdminAndGod() throws Exception {
        onFx(() -> {
            var def = definition();
            try (var source = new Source(def); var page = new ItemPage()) {
                page.context().bindDataSource(def, source);
                page.bind();
                page.setFactBoxPaneVisible(true);
                assertEquals(1, tabs(page).getTabs().size());
                for (var level : UserLevel.values()) {
                    source.level = level;
                    boolean allowed = level == UserLevel.Admin || level == UserLevel.God;
                    if (!allowed) {
                        assertFalse(page.getFactBoxText().contains("Private order"));
                    }
                    page.refresh();
                    assertEquals(allowed ? 2 : 1, tabs(page).getTabs().size(), level.name());
                    assertEquals(allowed, page.getFactBoxText().contains("Private order"));
                }
            }
            return null;
        });
    }
    /** Sorts and browses both tables without moving a work cursor or changing its sort. */
    @Test
    void inspectsIndependentViews() throws Exception {
        onFx(() -> {
            var def = definition();
            def.table().addDetail("Lines", "Id", "OrderId").addString("Product");
            var stage = new Stage();
            try (var source = new Source(def); var page = new ItemPage()) {
                source.level = UserLevel.Admin;
                var tbl = source.getTable("Orders");
                var tblLines = source.getTable("Lines");
                tblLines.addColumn(new DataColumn<>("OrderId", Integer.class));
                tblLines.addColumn(new DataColumn<>("Product", String.class));
                tblLines.loadRow(2, "Pencil");
                tblLines.loadRow(2, "Paper");
                tblLines.setMasterField("Id");
                tblLines.setDetailField("OrderId");
                tbl.addDetail(tblLines);
                tbl.setDetailsActive(true);
                page.context().bindDataSource(def, source);
                page.bind();
                var master = page.currentRow();
                var detail = tblLines.dataView().current();
                page.setFactBoxPaneVisible(true);
                stage.setScene(new Scene(page, 920, 580));
                stage.show();
                tabs(page).getSelectionModel().select(1);
                var pane = (BorderPane) tabs(page).getTabs().get(1).getContent();
                var grid = (TableView<?>) pane.getCenter();
                var lboTables = (ListView<?>) pane.getTop();
                assertFalse(grid.isEditable());
                assertEquals(List.of("Orders", "Lines"), lboTables.getItems());
                assertEquals(2, grid.getVisibleLeafColumns().size());
                sortFirstColumn(grid);
                assertNotSame(master, grid.getItems().getFirst());
                grid.getSelectionModel().select(0);
                assertSame(master, tbl.dataView().rows().getFirst());
                assertSame(master, page.currentRow());
                lboTables.getSelectionModel().select(1);
                grid.getSelectionModel().select(1);
                assertSame(detail, tblLines.dataView().current());
                tblLines.loadRow(2, "Pen");
                assertEquals(3, grid.getItems().size());
                assertTrue(page.getFactBoxText().contains("Pencil"));
                page.setFactBoxPaneVisible(false);
                assertTrue(grid.getItems().isEmpty());
                assertTrue(page.getFactBoxText().contains("Private order"));
                page.setFactBoxPaneVisible(true);
                assertEquals(1, lboTables.getSelectionModel().getSelectedIndex());
                page.close();
                assertFalse(page.hasFactBoxPane());
                assertEquals("", page.getFactBoxText());
                assertTrue(grid.getItems().isEmpty());
            } finally {
                stage.close();
            }
            return null;
        });
    }
    /** Captures the row type for JavaFX sort order. */
    private static <T> void sortFirstColumn(TableView<T> grid) {
        grid.getSortOrder().add(grid.getColumns().getFirst());
    }
}
