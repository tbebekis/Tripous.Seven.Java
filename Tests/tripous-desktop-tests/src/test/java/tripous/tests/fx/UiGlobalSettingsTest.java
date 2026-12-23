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
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.DoubleConsumer;
import java.util.function.DoubleSupplier;
import java.util.function.IntConsumer;
import java.util.function.IntSupplier;

import javafx.scene.Scene;
import javafx.scene.layout.StackPane;
import javafx.stage.Screen;
import javafx.stage.Stage;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tripous.Json;
import tripous.PropertyChangedArgs;
import tripous.desktop.fx.ImageStretch;
import tripous.desktop.fx.Ui;
import tripous.desktop.fx.UiGlobalSettings;

import static org.junit.jupiter.api.Assertions.*;

/** Verifies the shared settings, desktop geometry and C# JSON conventions. */
public class UiGlobalSettingsTest extends FxTest {
    private final UiGlobalSettings settings = Ui.settings();

    //  ● Private methods
    /** Checks both inclusive boundaries and values immediately outside them. */
    private static void checkInt(IntConsumer set, IntSupplier get, int min, int max, int fallback) {
        set.accept(min);
        assertEquals(min, get.getAsInt());
        set.accept(max);
        assertEquals(max, get.getAsInt());
        set.accept(max + 1);
        assertEquals(fallback, get.getAsInt());
        set.accept(min - 1);
        assertEquals(fallback, get.getAsInt());
    }
    /** Checks inclusive bounds, fractional values and non-finite fallback. */
    private static void checkDouble(DoubleConsumer set, DoubleSupplier get, double min, double max, double fallback) {
        for (double value : new double[]{ min, min + 0.5, max }) {
            set.accept(value);
            assertEquals(value, get.getAsDouble());
        }
        for (double value : new double[]{ min - 0.1, max + 0.1, Double.NaN, Double.POSITIVE_INFINITY }) {
            set.accept(value);
            assertEquals(fallback, get.getAsDouble());
        }
    }

    //  ● Shared state
    /** Restores the initial values including automatic column sizing. */
    @AfterEach
    void restore() {
        Json.populateObject(settings, """
                {"FormImageStretch":"Uniform","ShowDataFormLog":true,"ShowDataFormFactBoxPane":true}
                """);
    }

    //  ● Defaults and limits
    /** Checks all 19 effective settings before a main window is assigned. */
    @Test
    void usesDesktopDefaults() {
        assertSame(settings, Ui.settings());
        assertEquals("UiGlobalSettings.json", Ui.uiGlobalSettingsFileName());
        assertEquals(2, settings.formColumnCount());
        assertEquals(337, settings.formColumnWidth());
        assertEquals(3, settings.formMemoRowCount());
        assertEquals(8, settings.formMaxControlsPerColumn());
        assertEquals(160, settings.formImageHeight());
        assertEquals(ImageStretch.Uniform, settings.formImageStretch());
        assertFalse(settings.showIdColumnsInGrids());
        assertEquals(240, settings.detailGridMinHeight());
        assertFalse(settings.showLocatorGridFilterPanel());
        assertTrue(settings.showDataFormLog());
        assertTrue(settings.showDataFormFactBoxPane());
        assertEquals(10, settings.noteDurationSeconds());
        assertEquals(350, settings.noteWidth());
        assertEquals(100, settings.noteHeight());
        assertEquals("#FF000000", settings.noteForeground());
        assertEquals("#FFFFFFD7", settings.noteInfoBackground());
        assertEquals("#FFE7FFFF", settings.noteSuccessBackground());
        assertEquals("#FFE7FFE7", settings.noteWarningBackground());
        assertEquals("#FFFFE7E7", settings.noteErrorBackground());
        for (var stretch : ImageStretch.values()) {
            assertEquals(stretch, ImageStretch.fromValue(stretch.value()));
        }
        assertThrows(IllegalArgumentException.class, () -> ImageStretch.fromValue(4));
    }
    /** Out-of-range inputs select defaults rather than the nearest endpoint. */
    @Test
    void appliesLimitsAndBlankColorFallbacks() {
        checkInt(settings::setFormColumnCount, settings::formColumnCount, 1, 3, 2);
        checkDouble(settings::setFormColumnWidth, settings::formColumnWidth, 250, 600, 337);
        checkInt(settings::setFormMemoRowCount, settings::formMemoRowCount, 3, 5, 3);
        checkInt(settings::setFormMaxControlsPerColumn, settings::formMaxControlsPerColumn, 4, 12, 8);
        checkInt(settings::setFormImageHeight, settings::formImageHeight, 80, 300, 160);
        checkDouble(settings::setDetailGridMinHeight, settings::detailGridMinHeight, 180, 350, 240);
        checkInt(settings::setNoteDurationSeconds, settings::noteDurationSeconds, 1, 30, 10);
        checkDouble(settings::setNoteWidth, settings::noteWidth, 220, 600, 350);
        checkDouble(settings::setNoteHeight, settings::noteHeight, 70, 220, 100);
        settings.setNoteForeground(" ");
        settings.setNoteInfoBackground(null);
        settings.setNoteSuccessBackground("");
        settings.setNoteWarningBackground("\t");
        settings.setNoteErrorBackground("  ");
        assertEquals("#FF000000", settings.noteForeground());
        assertEquals("#FFFFFFD7", settings.noteInfoBackground());
        assertEquals("#FFE7FFFF", settings.noteSuccessBackground());
        assertEquals("#FFE7FFE7", settings.noteWarningBackground());
        assertEquals("#FFFFE7E7", settings.noteErrorBackground());
    }
    /** A main window uses its screen's logical working width without applying a second scale factor. */
    @Test
    void sizesColumnsFromTheMainWindow() throws Exception {
        onFx(() -> {
            var stage = new Stage();
            var bounds = Screen.getPrimary().getVisualBounds();
            stage.setScene(new Scene(new StackPane(), 260, 160));
            stage.setX(bounds.getMinX() + 30);
            stage.setY(bounds.getMinY() + 30);
            Ui.setMainWindow(stage);
            try {
                stage.show();
                double width = bounds.getWidth() - 350;
                int count = width > 1100 ? 3 : 2;
                assertEquals(count, settings.formColumnCount());
                assertEquals(width / count, settings.formColumnWidth());
                settings.setFormColumnCount(1);
                assertEquals(1, settings.formColumnCount());
                assertEquals(width / count, settings.formColumnWidth());
                settings.setFormColumnWidth(390.5);
                assertEquals(390.5, settings.formColumnWidth());
            } finally {
                Ui.setMainWindow(null);
                stage.close();
            }
            return null;
        });
    }

    //  ● Persistence and notifications
    /** Saving and reloading preserves object identity, subscriptions and the PascalCase contract. */
    @Test
    void roundTripsSettings(@TempDir Path folder) throws Exception {
        var path = folder.resolve("desktop").resolve("ui.json");
        var changes = new ArrayList<PropertyChangedArgs>();
        Consumer<PropertyChangedArgs> listener = changes::add;
        var original = Ui.uiGlobalSettingsFileName();
        settings.addPropertyChangedListener(listener);
        try {
            Ui.setUiGlobalSettingsFileName(path.toString());
            settings.setNoteWidth(427.5);
            settings.setNoteWidth(427.5);
            settings.setFormImageStretch(ImageStretch.UniformToFill);
            settings.setShowIdColumnsInGrids(true);
            settings.setNoteInfoBackground("#7FABCDEF");
            assertEquals(List.of("noteWidth", "formImageStretch", "showIdColumnsInGrids", "noteInfoBackground"),
                    changes.stream().map(PropertyChangedArgs::propertyName).toList());
            assertTrue(changes.stream().allMatch(change -> change.source() == settings));
            settings.save();
            var properties = Json.deserialize(Files.readString(path), Map.class);
            assertEquals(19, properties.size());
            assertEquals("UniformToFill", properties.get("FormImageStretch"));
            assertEquals(true, properties.get("ShowIdColumnsInGrids"));
            assertEquals("#7FABCDEF", properties.get("NoteInfoBackground"));
            settings.setNoteWidth(350);
            settings.setFormImageStretch(ImageStretch.Fill);
            settings.setShowIdColumnsInGrids(false);
            settings.setNoteInfoBackground(null);
            changes.clear();
            settings.load();
            assertSame(settings, Ui.settings());
            assertEquals(427.5, settings.noteWidth());
            assertEquals(ImageStretch.UniformToFill, settings.formImageStretch());
            assertTrue(settings.showIdColumnsInGrids());
            assertEquals("#7FABCDEF", settings.noteInfoBackground());
            assertEquals(1, changes.stream().filter(change -> change.propertyName().equals("noteWidth")).count());
        } finally {
            settings.removePropertyChangedListener(listener);
            Ui.setUiGlobalSettingsFileName(original);
        }
    }
    /** A missing file leaves settings intact. A partial C# file resets omitted value types. */
    @Test
    void loadsPartialFiles(@TempDir Path folder) throws Exception {
        var path = folder.resolve("ui.json");
        settings.setNoteWidth(500);
        settings.load(path);
        assertEquals(500, settings.noteWidth());
        assertEquals(ImageStretch.Uniform, settings.formImageStretch());
        Files.writeString(path, "\uFEFF{\"NoteWidth\":222.5}");
        settings.load(path);
        assertEquals(222.5, settings.noteWidth());
        assertEquals(ImageStretch.None, settings.formImageStretch());
        assertFalse(settings.showDataFormLog());
        assertFalse(settings.showDataFormFactBoxPane());
        assertEquals(160, settings.formImageHeight());
        assertEquals("#FF000000", settings.noteForeground());
        settings.save(path);
        assertTrue(Files.readString(path).contains("\"None\""));
    }
}
