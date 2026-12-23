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
import java.util.ArrayList;
import java.util.List;

import javafx.scene.control.ComboBox;
import javafx.scene.control.ListView;
import javafx.scene.image.ImageView;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tripous.TripousImages;
import tripous.data.DataColumn;
import tripous.data.FieldDef;
import tripous.data.FieldFlags;
import tripous.data.MemTable;
import tripous.desktop.fx.Binder;
import tripous.desktop.fx.ItemBinder;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Exercises plain value selections and display-only images on the JavaFX thread. */
class AdditionalEditorsTest extends FxTest {
    //  ● Private methods
    /** Loads a packaged PNG for both storage representations. */
    private static byte[] imageBytes() throws Exception {
        try (var stream = TripousImages.open("accept.png")) {
            assertNotNull(stream);
            return stream.readAllBytes();
        }
    }

    //  ● Choices
    /** Shows stored values, preserves missing choices and synchronizes edits in both directions. */
    @Test
    void bindsSimpleValues() throws Exception {
        onFx(() -> {
            var tbl = new MemTable("Items");
            var colColor = new DataColumn<>("Color", String.class);
            tbl.addColumn(colColor);
            var items = new ArrayList<>(List.of("Red", "Blue"));
            var cbo = new ComboBox<String>();
            var lbo = new ListView<String>();
            try (var binder = new ItemBinder(tbl.dataView())) {
                binder.bind(cbo, colColor, items);
                binder.bind(lbo, colColor, items);
                items.clear();
                assertTrue(cbo.isDisabled());
                assertTrue(lbo.isDisabled());
                tbl.loadRow("Red");
                tbl.loadRow("Green");
                tbl.loadRow((Object) null);
                binder.dataSource().first();
                assertFalse(cbo.isDisabled());
                assertEquals("Red", cbo.getValue());
                assertEquals(0, lbo.getSelectionModel().getSelectedIndex());
                cbo.getSelectionModel().select(1);
                assertEquals("Blue", tbl.currentRow().get(colColor));
                assertEquals(1, lbo.getSelectionModel().getSelectedIndex());
                lbo.getSelectionModel().select(0);
                assertEquals("Red", tbl.currentRow().get(colColor));
                assertEquals("Red", cbo.getValue());
                binder.dataSource().next();
                assertNull(cbo.getValue());
                assertTrue(lbo.getSelectionModel().isEmpty());
                assertTrue(binder.applyPendingEdits());
                assertEquals("Green", tbl.currentRow().get(colColor));
                binder.dataSource().next();
                assertNull(cbo.getValue());
                assertTrue(lbo.getSelectionModel().isEmpty());
                tbl.currentRow().set(colColor, "Blue");
                assertEquals("Blue", cbo.getValue());
                lbo.getSelectionModel().clearSelection();
                assertNull(tbl.currentRow().get(colColor));
                assertNull(cbo.getValue());
            }
            cbo.getSelectionModel().select(0);
            lbo.getSelectionModel().select(1);
            assertNull(tbl.currentRow().get(colColor));
            return null;
        });
    }
    /** Uses integer values rather than indices and enforces field restrictions. */
    @Test
    void appliesFieldConstraints() throws Exception {
        onFx(() -> {
            var tbl = new MemTable("Items");
            var colRank = new DataColumn<>("Rank", Integer.class);
            tbl.addColumn(colRank);
            tbl.loadRow(20);
            var items = List.of(10, 20);
            var cbo = new ComboBox<Integer>();
            var lbo = new ListView<Integer>();
            try (var binder = new ItemBinder(tbl.dataView())) {
                binder.bind(cbo, colRank, items, new FieldDef().setNullable(false));
                binder.bind(lbo, colRank, items, new FieldDef().setFlags(FieldFlags.ReadOnlyUI));
                assertTrue(lbo.isDisabled());
                cbo.getSelectionModel().clearSelection();
                assertEquals(20, cbo.getValue());
                assertEquals(20, tbl.currentRow().get(colRank));
                cbo.getSelectionModel().select(0);
                assertEquals(10, tbl.currentRow().get(colRank));
                assertEquals(0, lbo.getSelectionModel().getSelectedIndex());
            }
            assertFalse(lbo.isDisabled());
            try (var binder = new ItemBinder(tbl.dataView())) {
                binder.bind(lbo, colRank, items, new FieldDef().setNullable(false));
                lbo.getSelectionModel().clearSelection();
                assertEquals(10, tbl.currentRow().get(colRank));
                assertEquals(0, lbo.getSelectionModel().getSelectedIndex());
            }
            try (var binding = Binder.bind(lbo, tbl.dataView(), colRank, items)) {
                lbo.getSelectionModel().select(1);
                assertEquals(20, tbl.currentRow().get(colRank));
            }
            return null;
        });
    }

    //  ● Images
    /** Follows byte array changes without posting changes to the image view. */
    @Test
    void displaysStoredBytes() throws Exception {
        var bytes = imageBytes();
        onFx(() -> {
            var tbl = new MemTable("Items");
            var colPhoto = new DataColumn<>("Photo", byte[].class);
            var colId = new DataColumn<>("Id", Integer.class);
            tbl.addColumn(colPhoto);
            tbl.addColumn(colId);
            tbl.loadRow(bytes, 1);
            tbl.loadRow(null, 2);
            var view = new ImageView();
            view.setFitHeight(90);
            view.setPreserveRatio(true);
            try (var binder = new ItemBinder(tbl.dataView())) {
                assertThrows(IllegalArgumentException.class, () -> binder.bindImage(view, colId));
                assertTrue(binder.bindings().isEmpty());
                binder.bindImage(view, colPhoto, new FieldDef().setNullable(false));
                assertNotNull(view.getImage());
                assertEquals(90, view.getFitHeight());
                assertTrue(view.isPreserveRatio());
                view.setImage(null);
                assertTrue(binder.applyPendingEdits());
                binder.refresh();
                assertNotNull(view.getImage());
                binder.dataSource().next();
                assertNull(view.getImage());
                assertTrue(binder.applyPendingEdits());
                tbl.currentRow().set(colPhoto, bytes);
                assertNotNull(view.getImage());
                tbl.currentRow().set(colPhoto, new byte[] {1, 2, 3});
                assertNull(view.getImage());
                tbl.currentRow().set(colPhoto, new byte[0]);
                assertNull(view.getImage());
                binder.clear();
                binder.dataSource().first();
                assertNull(view.getImage());
            }
            return null;
        });
    }
    /** Clears missing, invalid and non-file paths and reloads a changed file on refresh. */
    @Test
    void displaysLocalFiles(@TempDir Path directory) throws Exception {
        Path file = Files.write(directory.resolve("photo.png"), imageBytes());
        onFx(() -> {
            var tbl = new MemTable("Items");
            var colPath = new DataColumn<>("Path", String.class);
            tbl.addColumn(colPath);
            tbl.loadRow(file.toString());
            var view = new ImageView();
            try (var binder = new ItemBinder(tbl.dataView())) {
                binder.bindImage(view, colPath);
                assertNotNull(view.getImage());
                Files.delete(file);
                binder.refresh();
                assertNull(view.getImage());
                assertEquals(file.toString(), tbl.currentRow().get(colPath));
                for (String text : List.of(directory.toString(), " ", "bad\0path")) {
                    tbl.currentRow().set(colPath, text);
                    assertNull(view.getImage());
                }
            }
            return null;
        });
    }
}
