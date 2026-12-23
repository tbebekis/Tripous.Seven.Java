/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.tests.fx;

import java.util.List;

import javafx.css.PseudoClass;
import javafx.event.EventType;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.MenuButton;
import javafx.scene.control.TextArea;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.stage.Screen;
import javafx.stage.Stage;
import javafx.stage.Window;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import tripous.desktop.demo.CustomerDemo;
import tripous.desktop.fx.DesktopNote;
import tripous.desktop.fx.DesktopNoteType;
import tripous.desktop.fx.Ui;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises stacking, input, expiration and styling with live desktop windows. */
class DesktopNoteTest extends FxTest {
    //  ● Private methods
    /** Returns the visible notes without exposing the implementation's stack. */
    private static List<DesktopNote> visibleNotes() {
        return Window.getWindows().stream().filter(DesktopNote.class::isInstance)
                .map(DesktopNote.class::cast).toList();
    }
    /** Sends a primary pointer event in screen coordinates to a note control. */
    private static void pointer(Node target, EventType<MouseEvent> type, double x, double y) {
        target.fireEvent(new MouseEvent(type, 2, 2, x, y, MouseButton.PRIMARY, 1, false, false, false, false,
                type != MouseEvent.MOUSE_RELEASED, false, false, false, false, true, null));
    }
    /** Drags the requested region by a relative amount. */
    private static void drag(DesktopNote note, String selector, double dx, double dy) {
        var node = note.getScene().lookup(selector);
        pointer(node, MouseEvent.MOUSE_PRESSED, 200, 200);
        pointer(node, MouseEvent.MOUSE_DRAGGED, 200 + dx, 200 + dy);
        pointer(node, MouseEvent.MOUSE_RELEASED, 200 + dx, 200 + dy);
    }
    /** Reads the rendered note background after JavaFX CSS resolution. */
    private static Color background(DesktopNote note) {
        note.getScene().getRoot().applyCss();
        var box = (VBox) note.getScene().lookup(".note-box");
        return (Color) box.getBackground().getFills().getFirst().getFill();
    }

    //  ● Cleanup
    /** Releases all note windows, including pinned notes, after every test. */
    @AfterEach
    void closeNotes() throws Exception {
        onFx(() -> {
            visibleNotes().forEach(DesktopNote::close);
            return null;
        });
    }

    //  ● Display
    /** Checks the default colors and the gap left by closing the middle of a stack. */
    @Test
    void stacksNewestAtBottomAndReflowsOnClose() throws Exception {
        onFx(() -> {
            var owner = new Stage();
            var previous = Ui.mainWindow();
            owner.setScene(new Scene(new StackPane(), 600, 540));
            owner.show();
            Ui.setMainWindow(owner);
            try {
                var notes = List.of(Ui.infoNote("Info"), Ui.successNote("Success"),
                        Ui.warningNote("Warning"), Ui.errorNote("Error"));
                var colors = List.of("#FFFFD7", "#E7FFFF", "#E7FFE7", "#FFE7E7");
                double x = owner.getX() + owner.getScene().getX() + 600 - 16 - 350;
                double y = owner.getY() + owner.getScene().getY() + 540 - 16 - 100;
                for (int i = 0; i < notes.size(); i++) {
                    var note = notes.get(i);
                    assertSame(owner, note.getOwner());
                    assertTrue(note.isAlwaysOnTop());
                    assertEquals(DesktopNoteType.fromValue(i).name(), note.getTitle());
                    assertEquals(Color.web(colors.get(i)), background(note));
                    assertEquals(x, note.getX(), 1);
                    assertEquals(y - (3 - i) * 108, note.getY(), 1);
                }
                ((Button) notes.get(1).getScene().lookup(".button")).fire();
                assertEquals(3, visibleNotes().size());
                assertEquals(y - 216, notes.getFirst().getY(), 1);
                assertEquals(y, notes.getLast().getY(), 1);
            } finally {
                owner.close();
                Ui.setMainWindow(previous);
            }
            assertTrue(visibleNotes().isEmpty());
            return null;
        });
    }
    /** Clicking the read-only editor pins a note while an untouched note expires. */
    @Test
    void pinsOnPressAndExpiresOnlyTransientNotes() throws Exception {
        var settings = Ui.settings();
        int seconds = settings.noteDurationSeconds();
        try {
            settings.setNoteDurationSeconds(1);
            var pair = onFx(() -> {
                var pinned = Ui.infoNote("Copy this text");
                var edtMessage = (TextArea) pinned.getScene().lookup(".text-area");
                assertFalse(edtMessage.isEditable());
                assertTrue(edtMessage.isWrapText());
                pointer(edtMessage, MouseEvent.MOUSE_PRESSED, 2, 2);
                pointer(edtMessage, MouseEvent.MOUSE_RELEASED, 2, 2);
                edtMessage.selectAll();
                assertEquals("Copy this text", edtMessage.getSelectedText());
                var timed = Ui.successNote("Expires");
                assertEquals(pinned.getY(), timed.getY(), 1);
                return List.of(pinned, timed);
            });
            awaitFx(() -> !pair.getLast().isShowing(), "The transient notification did not expire");
            onFx(() -> {
                var pinned = pair.getFirst();
                assertTrue(pinned.isShowing());
                pinned.getScene().lookup(".text-area").fireEvent(new KeyEvent(KeyEvent.KEY_PRESSED, "", "",
                        KeyCode.ESCAPE, false, false, false, false));
                assertFalse(pinned.isShowing());
                return null;
            });
        } finally {
            settings.setNoteDurationSeconds(seconds);
        }
    }
    /** Pinned notes keep their position and only one receives the selection border. */
    @Test
    void movesAndResizesPinnedNotes() throws Exception {
        onFx(() -> {
            var note = Ui.warningNote("Move me");
            var bounds = Screen.getPrimary().getVisualBounds();
            double x = bounds.getMaxX() - 366;
            double y = bounds.getMaxY() - 116;
            assertEquals(x, note.getX(), 1);
            assertEquals(y, note.getY(), 1);
            drag(note, ".note-title", -125, -95);
            assertEquals(x - 125, note.getX(), 1);
            assertEquals(y - 95, note.getY(), 1);
            drag(note, ".note-grip", 65, 30);
            assertEquals(415, note.getWidth(), 1);
            assertEquals(130, note.getHeight(), 1);
            drag(note, ".note-grip", -500, -500);
            assertEquals(180, note.getWidth(), 1);
            assertEquals(70, note.getHeight(), 1);
            var selected = PseudoClass.getPseudoClass("selected");
            assertTrue(note.getScene().getRoot().getPseudoClassStates().contains(selected));
            var other = Ui.errorNote("Other");
            drag(other, ".note-title", -20, -40);
            assertFalse(note.getScene().getRoot().getPseudoClassStates().contains(selected));
            assertTrue(other.getScene().getRoot().getPseudoClassStates().contains(selected));
            assertEquals(x - 125, note.getX(), 1);
            assertEquals(y - 95, note.getY(), 1);
            return null;
        });
    }
    /** Settings use ARGB order and invalid colors fall back to the type defaults. */
    @Test
    void preservesConfiguredColorsAcrossThemeChanges() throws Exception {
        onFx(() -> {
            var settings = Ui.settings();
            var themes = Ui.supportedThemes();
            String info = settings.noteInfoBackground();
            String foreground = settings.noteForeground();
            double width = settings.noteWidth();
            double height = settings.noteHeight();
            try {
                settings.setNoteForeground("#FF114488");
                settings.setNoteInfoBackground("#80AA7733");
                settings.setNoteWidth(405);
                settings.setNoteHeight(145);
                Ui.setSupportedThemes(Ui.standardThemes());
                var note = DesktopNote.show("Message", DesktopNoteType.Information);
                assertEquals(405, note.getWidth(), 1);
                assertEquals(145, note.getHeight(), 1);
                for (String theme : Ui.standardThemes()) {
                    Ui.applyTheme(theme);
                    assertEquals(Color.web("#AA773380"), background(note));
                    var edtMessage = (TextArea) note.getScene().lookup(".text-area");
                    assertEquals(Color.web("#114488"), edtMessage.lookup(".text") instanceof javafx.scene.text.Text text
                            ? text.getFill() : null);
                }
                settings.setNoteInfoBackground("invalid");
                settings.setNoteForeground("invalid");
                assertEquals(Color.web("#FFFFD7"), background(Ui.infoNote(null)));
            } finally {
                settings.setNoteForeground(foreground);
                settings.setNoteInfoBackground(info);
                settings.setNoteWidth(width);
                settings.setNoteHeight(height);
                Ui.setSupportedThemes(themes);
                Ui.applyTheme(Ui.DEFAULT_THEME);
            }
            return null;
        });
    }
    /** The demo menu displays all four types and closes pinned notes with its owner. */
    @Test
    void previewsNotificationsInCustomerDemo() throws Exception {
        onFx(() -> {
            var demo = new CustomerDemo();
            var stage = new Stage();
            var previous = Ui.mainWindow();
            var themes = Ui.supportedThemes();
            try {
                demo.start(stage);
                var menu = (MenuButton) stage.getScene().lookup("#btnNotes");
                menu.getItems().getLast().fire();
                var notes = visibleNotes();
                assertEquals(4, notes.size());
                drag(notes.getFirst(), ".note-title", -10, -20);
                stage.close();
                assertTrue(visibleNotes().isEmpty());
            } finally {
                stage.close();
                demo.stop();
                Ui.setMainWindow(previous);
                Ui.setSupportedThemes(themes);
                Ui.applyTheme(Ui.DEFAULT_THEME);
            }
            return null;
        });
    }
}
