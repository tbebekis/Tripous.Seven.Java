/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.tests.fx;

import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.Map;

import javafx.scene.Scene;
import javafx.scene.control.Label;
import javafx.scene.control.PasswordField;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.control.TitledPane;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;
import org.junit.jupiter.api.Test;
import tripous.Json;
import tripous.TypeStore;
import tripous.data.DataColumn;
import tripous.data.DataColumnType;
import tripous.data.DataModuleStructureFactBoxData;
import tripous.data.DataModuleStructureFactBoxProvider;
import tripous.data.DataRow;
import tripous.data.FieldFlags;
import tripous.data.ItemFactBoxContext;
import tripous.data.ItemInfoFactBoxProvider;
import tripous.data.JsonItemFactBox;
import tripous.data.MemTable;
import tripous.data.ModuleDef;
import tripous.data.SelectDef;
import tripous.desktop.fx.FormDef;
import tripous.desktop.fx.GridBinder;
import tripous.desktop.fx.ItemFactBoxControl;
import tripous.desktop.fx.ItemInfoFactBoxControl;
import tripous.desktop.fx.ItemStandardInfoFactBoxData;
import tripous.desktop.fx.ItemStructureFactBoxControl;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises desktop FactBoxes using real providers and the public clipboard text API. */
class FactBoxControlTest extends FxTest {
    //  ● Fixture
    /** Defines three levels with a hidden table and a required field. */
    private static ModuleDef definition() {
        var def = new ModuleDef();
        def.setName("SalesOrders");
        def.table().setName("Orders");
        def.table().addString("Reference").setFlags(FieldFlags.Required);
        var lines = def.table().addDetail("Lines", "Id", "OrderId");
        lines.addInteger("Quantity");
        var parts = lines.addDetail("Parts", "Id", "LineId");
        parts.setUiVisible(false);
        parts.addString("PartNumber");
        return def;
    }
    /** Decodes a packet using the same untyped data property as RemoteOps. */
    private static Object packet(Object data) {
        var result = new JsonItemFactBox();
        result.setName("Info");
        result.setData(data);
        return Json.deserialize(Json.serialize(result), JsonItemFactBox.class).data();
    }

    //  ● Control binding
    /** Form initialization registers both concrete controls for descriptor construction. */
    @Test
    void createsRegisteredControls() throws Exception {
        onFx(() -> {
            new FormDef();
            assertInstanceOf(ItemInfoFactBoxControl.class,
                    TypeStore.createInstance("ItemInfoFactBoxControl", ItemFactBoxControl.class));
            assertInstanceOf(ItemStructureFactBoxControl.class,
                    TypeStore.createInstance(ItemStructureFactBoxControl.class.getName(), ItemFactBoxControl.class));
            return null;
        });
    }
    /** The base control keeps the latest context and accepts decoded remote values. */
    @Test
    void replacesContext() throws Exception {
        onFx(() -> {
            var box = new ItemFactBoxControl();
            var context = new ItemFactBoxContext(null, null, definition(), null);
            var data = Map.of("Field", "Value");
            box.bindRemoteFactBox(context, data);
            assertSame(data, box.data());
            assertSame(context, box.context());
            box.bindFactBox(null, null);
            assertNull(box.data());
            assertNull(box.context());
            return null;
        });
    }
    /** A plain dictionary preserves label order, punctuation, nulls and alignment. */
    @Test
    void formatsItemValues() throws Exception {
        onFx(() -> {
            var box = new ItemInfoFactBoxControl();
            var values = new LinkedHashMap<String, Object>();
            values.put("Id: ", 42);
            values.put("Notes", "Line\r\nTwo\tEnd");
            values.put("Blank", null);
            box.bindFactBox(null, values);
            assertEquals("Id:     42\nNotes:  Line Two End\nBlank:", box.getClipboardText().replace("\r\n", "\n"));
            box.bindRemoteFactBox(null, packet(Map.of("Client", "Athens")));
            assertEquals("Client:  Athens", box.getClipboardText());
            box.bindFactBox(null, null);
            assertEquals("", box.getClipboardText());
            return null;
        });
    }
    /** Standard Info combines actual provider output without repeating the module heading. */
    @Test
    void combinesInfoAndStructure() throws Exception {
        onFx(() -> {
            try (var tbl = new MemTable("Orders")) {
                tbl.addColumn(new DataColumn<>("Id", Long.class));
                var row = tbl.loadRow(123456789012345L);
                var context = new ItemFactBoxContext(null, null, definition(), row);
                var data = new ItemStandardInfoFactBoxData();
                data.setItemInfo(new ItemInfoFactBoxProvider().getData(context));
                data.setStructure(new DataModuleStructureFactBoxProvider().getData(context));
                var box = new ItemInfoFactBoxControl();
                box.bindFactBox(context, data);
                var text = box.getClipboardText();
                assertEquals(text.indexOf("Module:"), text.lastIndexOf("Module:"));
                assertTrue(text.contains("SalesOrders"));
                assertTrue(text.contains("123456789012345"));
                assertTrue(text.contains("Unchanged"));
                assertTrue(text.contains("2/3 visible"));
                assertTrue(text.contains("PartNumber"));
                box.bindRemoteFactBox(context, packet(data));
                assertEquals(text, box.getClipboardText());
            }
            return null;
        });
    }
    /** All declared tables and fields remain copyable after the skin collapses a section. */
    @Test
    void rendersNestedTables() throws Exception {
        onFx(() -> {
            var context = new ItemFactBoxContext(null, null, definition(), null);
            var data = new DataModuleStructureFactBoxProvider().getData(context);
            var box = new ItemStructureFactBoxControl();
            box.bindRemoteFactBox(context, packet(data));
            assertInstanceOf(DataModuleStructureFactBoxData.class, box.data());
            var stage = new Stage();
            try {
                stage.setScene(new Scene(box, 280, 560));
                stage.show();
                box.applyCss();
                box.layout();
                var panel = (VBox) ((ScrollPane) box.getCenter()).getContent();
                var sections = panel.getChildren().stream().filter(TitledPane.class::isInstance)
                        .map(TitledPane.class::cast).toList();
                assertEquals(3, sections.size());
                assertTrue(sections.getFirst().isExpanded());
                assertFalse(sections.get(1).isExpanded());
                assertEquals(32, VBox.getMargin(sections.getLast()).getLeft());
                var fields = (GridPane) box.lookup(".fact-box-fields");
                assertEquals(18, fields.getColumnCount());
                assertEquals(2, fields.getRowCount());
                assertEquals("x", ((Label) fields.getChildren().get(23)).getText());
                String text = box.getClipboardText();
                assertTrue(text.contains("PartNumber"), text);
                assertTrue(text.contains("LineId"), text);
                assertTrue(text.contains("hidden, detail"));
                assertTrue(text.contains("Reference"));
                assertTrue(text.contains("SnapshotOf"));
                sections.getFirst().setExpanded(false);
                box.layout();
                assertEquals(text, box.getClipboardText());
                box.bindRemoteFactBox(null, null);
                assertEquals("", box.getClipboardText());
            } finally {
                stage.close();
            }
            return null;
        });
    }

    //  ● Clipboard
    /** Handles custom content in logical order without exposing hidden or password values. */
    @Test
    void omitsPrivateControls() throws Exception {
        onFx(() -> {
            var box = new ItemFactBoxControl();
            var edtPassword = new PasswordField();
            edtPassword.setText("Secret");
            var lblHidden = new Label("Hidden");
            lblHidden.setVisible(false);
            var grid = new GridPane();
            grid.add(new TextField("Second"), 1, 0);
            grid.add(edtPassword, 2, 0);
            grid.add(lblHidden, 0, 1);
            grid.add(new Label("First"), 0, 0);
            box.setCenter(new VBox(grid, new Label("Last")));
            assertEquals("First  Second" + System.lineSeparator() + "Last", box.getClipboardText());
            return null;
        });
    }
    /** Uses formatted visible columns and all rows without selecting a different work row. */
    @Test
    void copiesManagedGrid() throws Exception {
        onFx(() -> {
            try (var tbl = new MemTable("Orders")) {
                tbl.addColumn(new DataColumn<>("Name", String.class));
                tbl.addColumn(new DataColumn<>("Flag", Integer.class));
                tbl.addColumn(new DataColumn<>("Extra", String.class));
                tbl.loadRow("First", 1, "Secret");
                var last = tbl.loadRow("Second", 0, "Hidden");
                var select = new SelectDef();
                select.columnTypes().put("Flag", EnumSet.of(DataColumnType.Boolean));
                var grid = new TableView<DataRow>();
                try (var binder = GridBinder.bindGrid(grid, tbl.dataView(), select, null)) {
                    grid.getColumns().getLast().setVisible(false);
                    tbl.setCurrentRow(last);
                    var box = new ItemFactBoxControl();
                    box.setCenter(grid);
                    assertEquals("Name    Flag\nFirst   x\nSecond", box.getClipboardText().replace("\r\n", "\n"));
                    assertSame(last, tbl.currentRow());
                }
            }
            return null;
        });
    }
}
