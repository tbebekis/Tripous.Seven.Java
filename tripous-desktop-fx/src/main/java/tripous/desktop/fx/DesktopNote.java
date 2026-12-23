/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.desktop.fx;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import javafx.animation.PauseTransition;
import javafx.css.PseudoClass;
import javafx.event.EventHandler;
import javafx.geometry.Pos;
import javafx.geometry.Rectangle2D;
import javafx.scene.Cursor;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TextArea;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.stage.Screen;
import javafx.stage.Stage;
import javafx.stage.StageStyle;
import javafx.stage.WindowEvent;
import javafx.util.Duration;

/** A transient desktop message that becomes a movable, persistent note on first interaction. */
public class DesktopNote extends Stage {
    private static final List<DesktopNote> notes = new ArrayList<>();
    private static final PseudoClass selected = PseudoClass.getPseudoClass("selected");
    private static DesktopNote selectedNote;

    private final DesktopNoteType type;
    private final StackPane root = new StackPane();
    private final PauseTransition timer;
    private final EventHandler<WindowEvent> ownerHidden = event -> close();
    private double startX;
    private double startY;
    private double initialX;
    private double initialY;

    //  ● Appearance
    /** Converts C# ARGB to JavaFX RGBA and only passes parsed colors to CSS. */
    private static String color(String value, String fallback) {
        try {
            String text = value.strip();
            if (text.startsWith("#") && text.length() == 9) {
                text = "#" + text.substring(3) + text.substring(1, 3);
            }
            return "#" + Color.web(text).toString().substring(2);
        } catch (IllegalArgumentException failure) {
            return "#" + fallback.substring(3) + fallback.substring(1, 3);
        }
    }
    /** Resolves the configured background for this type, including invalid color fallback. */
    private String background() {
        var settings = Ui.settings();
        return switch (type) {
            case Information -> color(settings.noteInfoBackground(), UiGlobalSettings.defaultNoteInfoBackground);
            case Success -> color(settings.noteSuccessBackground(), UiGlobalSettings.defaultNoteSuccessBackground);
            case Warning -> color(settings.noteWarningBackground(), UiGlobalSettings.defaultNoteWarningBackground);
            case Error -> color(settings.noteErrorBackground(), UiGlobalSettings.defaultNoteErrorBackground);
        };
    }
    /** Returns the reference border color independently of the current application theme. */
    private String border() {
        return switch (type) {
            case Information -> "#FFEB3B";
            case Success -> "#2196F3";
            case Warning -> "#4CAF50";
            case Error -> "#F44336";
        };
    }

    //  ● Stacking and lifetime
    /** Uses the main window's client area or the primary screen's usable logical bounds. */
    private static Rectangle2D ownerArea() {
        var owner = Ui.mainWindow();
        if (owner != null && owner.isShowing()) {
            var scene = owner.getScene();
            if (scene != null && scene.getWidth() > 0 && scene.getHeight() > 0) {
                return new Rectangle2D(owner.getX() + scene.getX(), owner.getY() + scene.getY(),
                        scene.getWidth(), scene.getHeight());
            }
        }
        return Screen.getPrimary().getVisualBounds();
    }
    /** Places the newest transient note nearest the lower right corner. */
    private static void reposition() {
        if (notes.isEmpty()) {
            return;
        }
        var area = ownerArea();
        double bottom = area.getMaxY() - 16;
        for (var note : notes) {
            bottom -= note.getHeight();
            note.setX(area.getMaxX() - 16 - note.getWidth());
            note.setY(bottom);
            bottom -= 8;
        }
    }
    /** Stops expiration and removes the note from automatic positioning. */
    private void detach() {
        timer.stop();
        if (notes.remove(this)) {
            reposition();
        }
    }
    /** Selects one note at a time while leaving earlier pinned notes open. */
    private void selectAndPin() {
        if (selectedNote != null && selectedNote != this) {
            selectedNote.root.pseudoClassStateChanged(selected, false);
        }
        selectedNote = this;
        root.pseudoClassStateChanged(selected, true);
        detach();
        toFront();
        requestFocus();
    }
    /** Removes listeners and references even when the owner hides the window. */
    private void release() {
        detach();
        if (selectedNote == this) {
            selectedNote = null;
            root.pseudoClassStateChanged(selected, false);
        }
        if (getOwner() != null) {
            getOwner().removeEventHandler(WindowEvent.WINDOW_HIDDEN, ownerHidden);
        }
    }

    //  ● Pointer handling
    /** Uses screen coordinates so the drag remains stable as the window moves. */
    private void enableDrag(Node target, boolean resize) {
        target.setCursor(resize ? Cursor.SE_RESIZE : Cursor.MOVE);
        target.setOnMousePressed(event -> {
            startX = event.getScreenX();
            startY = event.getScreenY();
            initialX = resize ? getWidth() : getX();
            initialY = resize ? getHeight() : getY();
        });
        target.setOnMouseDragged(event -> {
            if (event.isPrimaryButtonDown()) {
                double x = initialX + event.getScreenX() - startX;
                double y = initialY + event.getScreenY() - startY;
                if (resize) {
                    setWidth(Math.max(getMinWidth(), x));
                    setHeight(Math.max(getMinHeight(), y));
                } else {
                    setX(x);
                    setY(y);
                }
                event.consume();
            }
        });
    }

    //  ● Construction
    /** Prepares an undecorated note. Use the static show method for timed stacking. */
    public DesktopNote(String message, DesktopNoteType type) {
        super(StageStyle.TRANSPARENT);
        this.type = Objects.requireNonNull(type, "type");
        var settings = Ui.settings();
        timer = new PauseTransition(Duration.seconds(settings.noteDurationSeconds()));
        timer.setOnFinished(event -> close());
        setTitle(type.name());
        setWidth(settings.noteWidth());
        setHeight(settings.noteHeight());
        setMinWidth(180);
        setMinHeight(70);
        setAlwaysOnTop(true);
        if (Ui.mainWindow() != null && Ui.mainWindow().isShowing()) {
            initOwner(Ui.mainWindow());
        }
        root.getStyleClass().add("desktop-note");
        root.setStyle("-note-background: " + background() + "; -note-border: " + border()
                + "; -note-text: " + color(settings.noteForeground(), UiGlobalSettings.defaultNoteForeground) + ";");
        root.addEventFilter(MouseEvent.MOUSE_PRESSED, event -> selectAndPin());
        var scene = new Scene(root, Color.TRANSPARENT);
        scene.getStylesheets().add(DesktopNote.class.getResource("desktop-note.css").toExternalForm());
        setScene(scene);
        addEventFilter(KeyEvent.KEY_PRESSED, event -> {
            if (event.getCode() == KeyCode.ESCAPE) {
                event.consume();
                close();
            }
        });
        addEventHandler(WindowEvent.WINDOW_SHOWING, event -> {
            if (root.getChildren().isEmpty()) {
                root.getChildren().add(createContent(message));
            }
        });
        addEventHandler(WindowEvent.WINDOW_SHOWN, event -> {
            if (getOwner() != null) {
                getOwner().addEventHandler(WindowEvent.WINDOW_HIDDEN, ownerHidden);
            }
        });
        addEventHandler(WindowEvent.WINDOW_HIDDEN, event -> release());
    }

    //  ● Display
    /** Displays a timed note on the JavaFX application thread. */
    public static DesktopNote show(String message, DesktopNoteType type) {
        AppForm.checkFxThread();
        var note = new DesktopNote(message, type);
        notes.addFirst(note);
        try {
            reposition();
            note.show();
            if (notes.contains(note)) {
                note.timer.playFromStart();
            }
            return note;
        } catch (RuntimeException | Error failure) {
            note.release();
            throw failure;
        }
    }

    //  ● Content
    /** Builds a draggable caption, selectable read-only message and resize grip. */
    protected Parent createContent(String message) {
        var lblTitle = new Label(type.name());
        lblTitle.getStyleClass().add("note-title");
        lblTitle.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(lblTitle, Priority.ALWAYS);
        enableDrag(lblTitle, false);
        var btnClose = new Button("×");
        btnClose.setAccessibleText("Close");
        btnClose.setOnAction(event -> close());
        var caption = new HBox(lblTitle, btnClose);
        caption.getStyleClass().add("note-caption");
        caption.setAlignment(Pos.CENTER_LEFT);

        var edtMessage = new TextArea(message == null ? "" : message);
        edtMessage.setEditable(false);
        edtMessage.setWrapText(true);
        edtMessage.setMinSize(0, 0);
        var grip = new Region();
        grip.getStyleClass().add("note-grip");
        grip.setMaxSize(18, 18);
        grip.setPrefSize(18, 18);
        enableDrag(grip, true);
        StackPane.setAlignment(grip, Pos.BOTTOM_RIGHT);
        var body = new StackPane(edtMessage, grip);
        VBox.setVgrow(body, Priority.ALWAYS);
        var box = new VBox(caption, body);
        box.getStyleClass().add("note-box");
        return box;
    }
}
