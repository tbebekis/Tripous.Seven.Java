/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.tests.fx;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.NoSuchElementException;

import javafx.geometry.Pos;
import javafx.scene.Scene;
import javafx.scene.control.ComboBox;
import javafx.scene.control.DatePicker;
import javafx.scene.control.Label;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.image.ImageView;
import javafx.scene.layout.HBox;
import javafx.scene.layout.StackPane;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tripous.TripousImages;
import tripous.TypeStore;
import tripous.data.DataColumn;
import tripous.data.DataModule;
import tripous.data.DataRegistry;
import tripous.data.DateTimeDisplayMode;
import tripous.data.FieldFlags;
import tripous.data.MemTable;
import tripous.data.ModuleDef;
import tripous.data.TableDef;
import tripous.desktop.fx.ImageStretch;
import tripous.desktop.fx.ItemBinder;
import tripous.desktop.fx.ItemPage;
import tripous.desktop.fx.Ui;
import tripous.desktop.fx.UiFactory;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises generated JavaFX controls through the same callback used by the layout. */
class ItemPageTest extends FxTest {
    private enum Level {
        Low, High
    }

    //  ● Layout
    /** Places children in panels and single-content containers and formats lookup labels. */
    @Test
    void createsGroupsAndLabels() throws Exception {
        onFx(() -> {
            var scroll = UiFactory.createScrollViewer();
            var panel = UiFactory.createStackPanel();
            UiFactory.addChild(scroll, panel);
            assertSame(panel, scroll.getContent());
            assertTrue(scroll.isFitToWidth());
            var group = UiFactory.createExpander(panel, "General");
            assertTrue(group.isExpanded());
            assertSame(group, panel.getChildren().getFirst());
            var tabs = UiFactory.createTabControl();
            UiFactory.addChild(group, tabs);
            assertSame(tabs, group.getContent());
            var border = UiFactory.createToolBarBorder();
            var bar = UiFactory.createToolBarPanel();
            UiFactory.addChild(border, bar);
            assertSame(bar, border.getCenter());
            var field = new TableDef().addInteger("CityId").setLookupSource("Cities")
                    .setFlags(FieldFlags.Required).setToolTip("Pick a city");
            field.setTitleKey("City Id");
            var lbl = UiFactory.createFieldLabel(field);
            assertEquals("City\u00A0*", lbl.getText());
            assertEquals("Pick a city", lbl.getTooltip().getText());
            field.setToolTip("");
            assertEquals("CityId", field.toolTip());
            assertEquals("City", UiFactory.createFieldLabel(field).getTooltip().getText());
            field.setFlags(FieldFlags.Required, FieldFlags.Boolean);
            assertEquals("City", UiFactory.createFieldLabel(field).getText());
            assertThrows(IllegalArgumentException.class, () -> UiFactory.addChild(lbl, panel));
            return null;
        });
    }

    //  ● Field editors
    /** Binds the generated controls to one work view and releases them with the page. */
    @Test
    void editsMasterFields() throws Exception {
        onFx(() -> {
            var def = new ModuleDef().setCodeProvider("Automatic").setCodeFieldName("code");
            def.table().setName("Orders");
            var code = def.table().addString("Code").setFlags(FieldFlags.ReadOnlyUI);
            var amount = def.table().addInteger("Amount");
            var memo = def.table().addString("Notes").setFlags(FieldFlags.Memo);
            var large = def.table().addString("Details").setFlags(FieldFlags.LargeMemo);
            try (var tbl = new MemTable("Orders"); var page = new ItemPage()) {
                tbl.addColumn(new DataColumn<>("Code", String.class));
                var colAmount = new DataColumn<>("Amount", Integer.class);
                tbl.addColumn(colAmount);
                tbl.addColumn(new DataColumn<>("Notes", String.class));
                tbl.addColumn(new DataColumn<>("Details", String.class));
                tbl.loadRow("A", 10, "Note", "Detail");
                var context = page.context();
                context.bindDataSource(def, new DataModule() {
                    /** Supplies the master work table. */
                    @Override
                    public MemTable getTable(String name) {
                        return tbl;
                    }
                });
                var binder = context.itemBinder();
                var factory = context.createEditorFunc();
                var edtCode = (TextField) factory.create(code, binder);
                assertFalse(edtCode.isEditable());
                assertEquals("A", edtCode.getText());
                assertTrue(edtCode.getStyleClass().contains("code-provider"));
                var edtAmount = (TextField) factory.create(amount, binder);
                assertEquals(Pos.CENTER_RIGHT, edtAmount.getAlignment());
                var edtNotes = (TextArea) factory.create(memo, binder);
                assertTrue(edtNotes.isWrapText());
                assertEquals(Ui.settings().formMemoRowCount(), edtNotes.getPrefRowCount());
                var edtDetails = UiFactory.createLargeMemoEditor(large, binder);
                assertFalse(edtDetails.isWrapText());
                assertEquals("Detail", edtDetails.getText());
                edtAmount.setText("42");
                assertTrue(binder.applyPendingEdits());
                assertEquals(42, tbl.currentRow().get(colAmount));
                assertThrows(NoSuchElementException.class, () -> factory.create(def.table().addString("Other"), binder));
                assertEquals(4, binder.bindings().size());
            }
            return null;
        });
    }
    /** Resolves a registered lookup before considering its numeric key type. */
    @Test
    void selectsLookup() throws Exception {
        onFx(() -> {
            TypeStore.register(Level.class);
            var lookup = DataRegistry.addLookup("FxItemLevel").setEnumTypeName(Level.class.getName());
            try (var tbl = new MemTable("Items"); var page = new ItemPage(); var binder = new ItemBinder(tbl.dataView())) {
                var colLevel = new DataColumn<>("LevelId", Integer.class);
                tbl.addColumn(colLevel);
                tbl.loadRow(1);
                var field = new TableDef().addInteger("LevelId").setLookupSource("fxitemlevel");
                var cbo = (ComboBox<?>) page.context().createEditorFunc().create(field, binder);
                assertEquals("High", cbo.getValue().toString());
                cbo.getSelectionModel().selectFirst();
                assertEquals(0, tbl.currentRow().get(colLevel));
            } finally {
                DataRegistry.lookups().remove(lookup);
            }
            return null;
        });
    }
    /** Uses one binding per timestamp, including the two-control presentation. */
    @Test
    void bindsDateAndTimeModes() throws Exception {
        onFx(() -> {
            var def = new TableDef();
            var date = def.addDate("Day");
            var stamp = def.addDateTime("Stamp");
            var now = LocalDateTime.of(2026, 12, 24, 10, 15);
            try (var tbl = new MemTable("Items"); var page = new ItemPage(); var binder = new ItemBinder(tbl.dataView())) {
                tbl.addColumn(new DataColumn<>("Day", LocalDate.class));
                tbl.addColumn(new DataColumn<>("Stamp", LocalDateTime.class));
                tbl.loadRow(now.toLocalDate(), now);
                var factory = page.context().createEditorFunc();
                assertEquals(now.toLocalDate(), ((DatePicker) factory.create(date, binder)).getValue());
                for (var mode : DateTimeDisplayMode.values()) {
                    binder.clear();
                    var node = factory.create(stamp.setDateTimeDisplayMode(mode), binder);
                    switch (mode) {
                        case Default, TimeOnly -> assertFalse(((TextField) node).getText().isBlank());
                        case DateOnly -> assertEquals(now.toLocalDate(), ((DatePicker) node).getValue());
                        case SeparateDateAndTime -> {
                            var children = ((HBox) node).getChildren();
                            assertEquals(now.toLocalDate(), ((DatePicker) children.getFirst()).getValue());
                            assertEquals("10:15", ((TextField) children.getLast()).getText());
                        }
                    }
                    assertEquals(1, binder.bindings().size());
                }
            }
            return null;
        });
    }

    //  ● Images
    /** Exercises each stretch mode in a laid-out frame wider than the square source image. */
    @Test
    void sizesImages() throws Exception {
        byte[] bytes;
        try (var stream = TripousImages.open("accept.png")) {
            bytes = stream.readAllBytes();
        }
        onFx(() -> {
            var original = Ui.settings().formImageStretch();
            var field = new TableDef().addBlob("Photo").setFlags(FieldFlags.Image);
            try (var tbl = new MemTable("Items"); var binder = new ItemBinder(tbl.dataView())) {
                tbl.addColumn(new DataColumn<>("Photo", byte[].class));
                tbl.loadRow((Object) bytes);
                for (var stretch : ImageStretch.values()) {
                    Ui.settings().setFormImageStretch(stretch);
                    var panel = UiFactory.createImageControl(field, binder);
                    var scene = new Scene(panel, 420, 350);
                    scene.getRoot().applyCss();
                    scene.getRoot().layout();
                    var frame = (StackPane) panel.getChildren().getLast();
                    var view = (ImageView) frame.getChildren().getFirst();
                    var size = view.getBoundsInLocal();
                    assertEquals(Ui.settings().formImageHeight(), frame.getHeight());
                    assertEquals(420, frame.getWidth());
                    switch (stretch) {
                        case None -> assertEquals(view.getImage().getWidth(), size.getWidth());
                        case Fill -> assertEquals(410, size.getWidth());
                        case Uniform -> assertEquals(frame.getHeight() - 10, size.getWidth());
                        case UniformToFill -> {
                            assertEquals(420, size.getWidth());
                            assertEquals(frame.getHeight(), frame.getClip().getBoundsInLocal().getHeight());
                        }
                    }
                    binder.clear();
                }
            } finally {
                Ui.settings().setFormImageStretch(original);
            }
            return null;
        });
    }
    /** Follows both storage types and clears stale images on null or unreadable values. */
    @Test
    void followsImages(@TempDir Path directory) throws Exception {
        byte[] bytes;
        try (var stream = TripousImages.open("accept.png")) {
            bytes = stream.readAllBytes();
        }
        var file = Files.write(directory.resolve("photo.png"), bytes);
        onFx(() -> {
            var def = new TableDef();
            var photo = def.addBlob("Photo").setFlags(FieldFlags.Image);
            var path = def.addString("Path").setFlags(FieldFlags.Image);
            try (var tbl = new MemTable("Items"); var binder = new ItemBinder(tbl.dataView())) {
                var colPhoto = new DataColumn<>("Photo", byte[].class);
                tbl.addColumn(colPhoto);
                tbl.addColumn(new DataColumn<>("Path", String.class));
                tbl.loadRow(bytes, file.toString());
                tbl.loadRow(null, file.resolveSibling("missing.png").toString());
                var frame = (StackPane) UiFactory.createImageControl(photo, binder).getChildren().getLast();
                var other = (StackPane) UiFactory.createImageControl(path, binder).getChildren().getLast();
                var view = (ImageView) frame.getChildren().getFirst();
                var lbl = (Label) frame.getChildren().getLast();
                var pathView = (ImageView) other.getChildren().getFirst();
                assertNotNull(view.getImage());
                assertNotNull(pathView.getImage());
                assertFalse(lbl.isVisible());
                tbl.dataView().last();
                assertTrue(lbl.isVisible());
                assertNull(view.getImage());
                assertNull(pathView.getImage());
                tbl.currentRow().set(colPhoto, bytes);
                assertFalse(lbl.isVisible());
                tbl.currentRow().set(colPhoto, new byte[]{1, 2});
                assertTrue(lbl.isVisible());
                binder.clear();
                tbl.dataView().first();
                assertNull(view.getImage());
                assertNull(pathView.getImage());
            }
            return null;
        });
    }
}
