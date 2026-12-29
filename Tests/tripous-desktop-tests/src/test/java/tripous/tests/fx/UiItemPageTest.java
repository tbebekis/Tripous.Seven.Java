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

import javafx.scene.Scene;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.Tab;
import javafx.scene.control.TabPane;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.control.TitledPane;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.shape.MoveTo;
import javafx.scene.text.Text;
import javafx.stage.Stage;
import org.junit.jupiter.api.Test;
import tripous.data.DataColumn;
import tripous.data.DataModule;
import tripous.data.FieldFlags;
import tripous.data.MemTable;
import tripous.data.ModuleDef;
import tripous.data.TableDef;
import tripous.desktop.fx.ItemPage;
import tripous.desktop.fx.Ui;
import tripous.desktop.fx.UiItemPage;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises field grouping, layout thresholds and editing through live resizes. */
class UiItemPageTest extends FxTest {
    //  ● Setup
    /** Connects a page to a single in-memory table. */
    private static void connect(ItemPage page, ModuleDef def, MemTable tbl) {
        def.table().setName(tbl.name());
        page.context().bindDataSource(def, new DataModule() {
            /** Supplies the master work table. */
            @Override
            public MemTable getTable(String name) {
                return tbl;
            }
        });
    }

    //  ● Distribution
    /** Honors the configured width, margins, gaps and requested maximum. */
    @Test
    void fitsColumns() throws Exception {
        onFx(() -> {
            var settings = Ui.settings();
            double original = settings.formColumnWidth();
            try {
                settings.setFormColumnWidth(400);
                assertEquals(3, UiItemPage.getFittedColumnCount(0, 4));
                assertEquals(1, UiItemPage.getFittedColumnCount(827.9, 3));
                assertEquals(2, UiItemPage.getFittedColumnCount(828, 3));
                assertEquals(2, UiItemPage.getFittedColumnCount(1243, 3));
                assertEquals(3, UiItemPage.getFittedColumnCount(1244, 3));
                assertEquals(2, UiItemPage.getFittedColumnCount(1500, 2));
                assertEquals(1, UiItemPage.getFittedColumnCount(1500, 0));
                settings.setFormColumnWidth(250);
                assertEquals(3, UiItemPage.getFittedColumnCount(828, 3));
            } finally {
                settings.setFormColumnWidth(original);
            }
            return null;
        });
    }
    /** Distributes fields down each column in definition order without a fixed row limit. */
    @Test
    void splitsGroups() {
        var table = new TableDef();
        table.fieldGroups().add("Contact");
        table.addString("Note").setGroup("Notes");
        table.addString("Email").setGroup("Contact");
        table.addString("Private").setFlags(FieldFlags.Hidden);
        table.addString("Memo").setGroup("Text").setLargeMemo();
        for (int i = 0; i < 29; i++) {
            table.addString("Field" + i);
        }
        var groups = UiItemPage.splitBindableGroups(table, 3);
        assertEquals(List.of("General", "Contact", "Notes"), List.copyOf(groups.keySet()));
        var columns = groups.get("General");
        assertEquals(List.of(10, 10, 9), columns.stream().map(List::size).toList());
        assertEquals("Field10", columns.get(1).getFirst().name());
        assertEquals("Field28", columns.getLast().getLast().name());
        assertEquals(List.of(1, 0, 0), groups.get("Notes").stream().map(List::size).toList());
        var detail = table.addDetail("Lines", "Id", "OrderId");
        assertFalse(UiItemPage.isDetailGridField(detail.addInteger("OrderId")));
        assertFalse(UiItemPage.isDetailGridField(detail.addString("Memo").setMemo()));
        assertTrue(UiItemPage.isDetailGridField(detail.addInteger("Amount")));
    }

    //  ● Generation
    /** Builds special controls once and keeps large memos outside ordinary groups. */
    @Test
    void buildsSinglePage() throws Exception {
        onFx(() -> {
            var def = new ModuleDef();
            var table = def.table();
            table.addString("Photo").setGroup("Media").setFlags(FieldFlags.Image);
            table.addBoolean("Active");
            table.addString("Notes").setLargeMemo();
            table.addString("Hidden").setFlags(FieldFlags.Hidden);
            try (var tbl = new MemTable("Items"); var page = new ItemPage()) {
                tbl.addColumn(new DataColumn<>("Photo", String.class));
                var colActive = new DataColumn<>("Active", Integer.class);
                tbl.addColumn(colActive);
                tbl.addColumn(new DataColumn<>("Notes", String.class));
                tbl.loadRow(null, -2, "Details");
                connect(page, def, tbl);
                var panel = new VBox();
                var context = page.context();
                context.setParentControl(panel);
                UiItemPage.createSinglePageLayout(context);
                var groups = panel.getChildren().stream().map(TitledPane.class::cast).toList();
                assertEquals(List.of("General", "Media", "Notes"), groups.stream().map(TitledPane::getText).toList());
                assertEquals(List.of(true, false, false), groups.stream().map(TitledPane::isExpanded).toList());
                var fields = context.topTableUiInfo().fieldList();
                assertEquals(3, fields.size());
                var ch = (CheckBox) fields.getFirst().control();
                assertTrue(ch.isSelected());
                ch.fire();
                assertEquals(0, tbl.currentRow().get(colActive));
                var image = fields.get(1).control();
                assertEquals(2, GridPane.getColumnSpan(image));
                assertSame(groups.getLast().getContent(), fields.getLast().control());
                assertEquals("Details", ((TextArea) fields.getLast().control()).getText());
                assertEquals(3, context.itemBinder().bindings().size());
            }
            return null;
        });
    }
    /** Adds a main tab only when an application supplies more tabs. */
    @Test
    void createsOptionalTabs() throws Exception {
        onFx(() -> {
            var def = new ModuleDef();
            try (var tbl = new MemTable("Items"); var page = new ItemPage()) {
                connect(page, def, tbl);
                var context = page.context();
                context.setParentControl(page);
                UiItemPage.createTabbedTopLayout(context);
                assertInstanceOf(ScrollPane.class, page.getCenter());
                var extra = new Tab("History");
                UiItemPage.createTabbedTopLayout(context, List.of(extra));
                var tabs = ((TabPane) page.getCenter()).getTabs();
                assertEquals(2, tabs.size());
                assertInstanceOf(ScrollPane.class, tabs.getFirst().getContent());
                assertSame(extra, tabs.getLast());
            }
            return null;
        });
    }
    /** A missing column leaves no partial group and does not disconnect earlier bindings. */
    @Test
    void rollsBackIncompleteGroups() throws Exception {
        onFx(() -> {
            var def = new ModuleDef();
            def.table().addString("Name");
            def.table().addString("Missing");
            try (var tbl = new MemTable("Items"); var page = new ItemPage()) {
                var colName = new DataColumn<>("Name", String.class);
                tbl.addColumn(colName);
                connect(page, def, tbl);
                var context = page.context();
                var panel = new VBox();
                context.setParentControl(panel);
                var previous = context.itemBinder().bind(new TextField(), colName);
                assertThrows(NoSuchElementException.class, () -> UiItemPage.createSinglePageLayout(context));
                assertTrue(panel.getChildren().isEmpty());
                assertTrue(context.topTableUiInfo().fieldList().isEmpty());
                assertEquals(List.of(previous), context.itemBinder().bindings());
            }
            return null;
        });
    }

    //  ● Responsive layout
    /** Measures the rendered caption and editor after narrowing and widening a generated row. */
    @Test
    void wrapsRequiredCaption() throws Exception {
        onFx(() -> {
            try (var tbl = new MemTable("Items"); var page = new ItemPage()) {
                var def = new ModuleDef();
                var field = def.table().addString("Unit").setFlags(FieldFlags.Required);
                field.setTitleKey("Primary Unit Of Measure");
                tbl.addColumn(new DataColumn<>("Unit", String.class));
                tbl.loadRow("Piece");
                connect(page, def, tbl);
                var panel = new VBox();
                var context = page.context();
                context.setParentControl(panel);
                context.setColumnCount(1);
                UiItemPage.createSinglePageLayout(context);
                new Scene(panel, 1000, 400);
                panel.applyCss();
                var editor = (TextField) context.topTableUiInfo().fieldList().getFirst().control();
                var row = (GridPane) editor.getParent();
                var label = (Label) row.getChildren().getFirst();
                assertEquals("Primary Unit Of Measure\u00A0*", label.getText());
                assertEquals("Primary Unit Of Measure", label.getTooltip().getText());
                assertTrue(label.getStyle().contains("bold"));
                double wideHeight = 0;
                for (int width : List.of(1000, 420, 1000)) {
                    panel.resize(width, 400);
                    panel.layout();
                    var text = (Text) label.lookup(".text");
                    assertEquals(label.getText(), text.getText());
                    assertTrue(label.getHeight() + 1 >= text.getLayoutBounds().getHeight());
                    int lastWord = text.getText().indexOf("Measure");
                    int marker = text.getText().indexOf('*');
                    assertEquals(((MoveTo) text.caretShape(lastWord, true)[0]).getY(),
                            ((MoveTo) text.caretShape(marker, true)[0]).getY());
                    assertEquals(row.getHeight() / 2, editor.getLayoutY() + editor.getHeight() / 2, 1);
                    if (wideHeight == 0) {
                        wideHeight = row.getHeight();
                    } else if (width == 420) {
                        assertTrue(row.getHeight() > wideHeight);
                    } else {
                        assertEquals(wideHeight, row.getHeight());
                    }
                }
            }
            return null;
        });
    }
    /** Keeps focus, draft text and binding identity when a field moves to a different column. */
    @Test
    void preservesFocusedDraft() throws Exception {
        onFx(() -> {
            double original = Ui.settings().formColumnWidth();
            var stage = new Stage();
            try (var tbl = new MemTable("Items"); var page = new ItemPage()) {
                Ui.settings().setFormColumnWidth(250);
                var def = new ModuleDef();
                for (int i = 0; i < 7; i++) {
                    def.table().addString("Item" + i);
                    tbl.addColumn(new DataColumn<>("Item" + i, String.class));
                }
                tbl.loadRow("a", "b", "c", "d", "e", "f", "g");
                connect(page, def, tbl);
                var panel = new VBox();
                var context = page.context();
                context.setParentControl(panel);
                context.setColumnCount(3);
                UiItemPage.createSinglePageLayout(context);
                var root = ((TitledPane) panel.getChildren().getFirst()).getContent();
                var scene = new Scene(new StackPane(panel), 930, 400);
                stage.setScene(scene);
                stage.show();
                var edt = (TextField) context.topTableUiInfo().fieldList().getLast().control();
                var row = edt.getParent();
                var bindings = List.copyOf(context.itemBinder().bindings());
                edt.requestFocus();
                edt.setText("draft");
                edt.positionCaret(3);
                for (int width : List.of(930, 600, 450, 930)) {
                    panel.resize(width, 400);
                    panel.layout();
                    int count = width == 930 ? 3 : width == 600 ? 2 : 1;
                    assertEquals(count, context.topTableUiInfo().fieldList().stream()
                            .map(field -> field.control().getParent().getLayoutX()).distinct().count());
                    assertEquals(context.topTableUiInfo().fieldList().stream()
                            .mapToDouble(field -> field.control().getParent().getLayoutX()).max().orElseThrow(), row.getLayoutX());
                    assertSame(root, row.getParent());
                    assertSame(edt, scene.getFocusOwner());
                    assertEquals("draft", edt.getText());
                    assertEquals(3, edt.getCaretPosition());
                    assertEquals("g", tbl.currentRow().get("Item6"));
                    assertEquals(bindings, context.itemBinder().bindings());
                    assertEquals(7, context.topTableUiInfo().fieldList().size());
                }
            } finally {
                stage.close();
                Ui.settings().setFormColumnWidth(original);
            }
            return null;
        });
    }
}
