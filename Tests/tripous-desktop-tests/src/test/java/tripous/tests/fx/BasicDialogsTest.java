/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.tests.fx;

import java.util.List;
import java.util.concurrent.TimeUnit;

import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressBar;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.image.ImageView;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.stage.Modality;
import javafx.stage.Stage;
import javafx.stage.StageStyle;
import javafx.stage.Window;
import javafx.stage.WindowEvent;
import org.junit.jupiter.api.Test;
import tripous.desktop.fx.InputBox;
import tripous.desktop.fx.InputBoxData;
import tripous.desktop.fx.MessageBox;
import tripous.desktop.fx.MessageBoxMode;
import tripous.desktop.fx.ModalResult;
import tripous.desktop.fx.PleaseWaitDialog;
import tripous.desktop.fx.TripousAboutDialog;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises the basic desktop dialogs through their visible JavaFX controls. */
public class BasicDialogsTest extends FxTest {
    //  ● Private methods
    /** Finds the displayed dialog of the requested type. */
    private static <T extends Stage> T current(Class<T> type) {
        return Window.getWindows().stream().filter(type::isInstance).map(type::cast).findFirst().orElseThrow();
    }
    /** Finds a visible dialog button by its caption. */
    private static Button button(Stage dialog, String text) {
        return dialog.getScene().getRoot().lookupAll(".button").stream().map(Button.class::cast)
                .filter(btn -> text.equals(btn.getText())).findFirst().orElseThrow();
    }
    /** Sends a key through the focused control and the scene accelerators. */
    private static void press(Stage dialog, KeyCode code) {
        var focused = dialog.getScene().getFocusOwner();
        assertNotNull(focused);
        focused.fireEvent(new KeyEvent(KeyEvent.KEY_PRESSED, "", "", code, false, false, false, false));
        focused.fireEvent(new KeyEvent(KeyEvent.KEY_RELEASED, "", "", code, false, false, false, false));
    }

    //  ● About
    /** Measures the visible dialog and checks that wrapping leaves room for the link and button. */
    private static double aboutHeight(String description) throws Exception {
        var result = onFx(() -> TripousAboutDialog.showAsync(null, "Orders", description, BasicDialogsTest.class)
                .toCompletableFuture());
        double height = onFx(() -> {
            var dialog = current(TripousAboutDialog.class);
            try {
                var scene = dialog.getScene();
                var root = scene.getRoot();
                root.applyCss();
                root.layout();
                var label = root.lookupAll(".label").stream().filter(Label.class::isInstance)
                        .map(Label.class::cast).filter(item -> description.equals(item.getText())).findFirst().orElseThrow();
                var link = root.lookup(".hyperlink");
                var close = button(dialog, "Close");
                assertEquals(480, scene.getWidth(), 1);
                assertTrue(label.getHeight() >= label.prefHeight(label.getWidth()) - 1);
                assertTrue(link.localToScene(link.getLayoutBounds()).getMaxY()
                        <= close.localToScene(close.getLayoutBounds()).getMinY());
                assertTrue(close.localToScene(close.getLayoutBounds()).getMaxY() <= scene.getHeight());
                return scene.getHeight();
            } finally {
                dialog.close();
            }
        });
        result.get(5, TimeUnit.SECONDS);
        return height;
    }
    /** Longer descriptions increase only the height of the window. */
    @Test
    void aboutDescriptionHeight() throws Exception {
        double shortHeight = aboutHeight("Sales");
        assertTrue(aboutHeight("A description that wraps across multiple lines. ".repeat(8)) > shortHeight);
    }
    /** Displays the host module version, packaged logo, description and Java repository. */
    @Test
    void aboutApplication() throws Exception {
        var owner = onFx(() -> {
            var stage = new Stage();
            stage.show();
            return stage;
        });
        try {
            String description = "A description that wraps across multiple lines. ".repeat(5);
            var result = onFx(() -> TripousAboutDialog.showAsync(owner, "Orders", description, String.class)
                    .toCompletableFuture());
            onFx(() -> {
                var dialog = current(TripousAboutDialog.class);
                assertFalse(result.isDone());
                assertSame(owner, dialog.getOwner());
                assertEquals(Modality.WINDOW_MODAL, dialog.getModality());
                assertFalse(dialog.isResizable());
                assertEquals("About Orders", dialog.getTitle());
                var root = dialog.getScene().getRoot();
                var labels = root.lookupAll(".label").stream().filter(Label.class::isInstance)
                        .map(Label.class::cast).map(Label::getText).toList();
                String version = String.class.getModule().getDescriptor().rawVersion().orElseThrow().split("\\+", 2)[0];
                assertTrue(labels.containsAll(List.of("Orders v" + version, description, "Built with Tripous.Seven")));
                var lblDescription = root.lookupAll(".label").stream().filter(Label.class::isInstance)
                        .map(Label.class::cast).filter(lbl -> description.equals(lbl.getText())).findFirst().orElseThrow();
                root.applyCss();
                root.layout();
                assertTrue(lblDescription.isWrapText());
                assertTrue(lblDescription.getHeight() >= lblDescription.prefHeight(lblDescription.getWidth()) - 1);
                var logo = ((ImageView) root.lookup(".image-view")).getImage();
                assertFalse(logo.isError());
                assertEquals(104, logo.getWidth());
                assertEquals(104, logo.getHeight());
                var link = (Hyperlink) root.lookup(".hyperlink");
                assertEquals("https://github.com/tbebekis/Tripous.Seven.Java", link.getTooltip().getText());
                var btnClose = button(dialog, "Close");
                assertTrue(btnClose.isDefaultButton() && btnClose.isCancelButton());
                btnClose.fire();
                return null;
            });
            result.get(5, TimeUnit.SECONDS);
        } finally {
            onFx(() -> {
                owner.close();
                return null;
            });
        }
    }
    /** An unversioned application shows just its name and supports Escape. */
    @Test
    void aboutWithoutVersion() throws Exception {
        var result = onFx(() -> TripousAboutDialog.showAsync(null, "Orders", "Sales", BasicDialogsTest.class)
                .toCompletableFuture());
        onFx(() -> {
            var dialog = current(TripousAboutDialog.class);
            try {
                assertTrue(dialog.getScene().getRoot().lookupAll(".label").stream()
                        .anyMatch(node -> node instanceof Label lbl && "Orders".equals(lbl.getText())));
                press(dialog, KeyCode.ESCAPE);
                assertFalse(dialog.isShowing());
            } finally {
                dialog.hide();
            }
            return null;
        });
        result.get(5, TimeUnit.SECONDS);
    }

    //  ● Messages
    /** Information and exception messages are selectable, read-only and owned by the caller. */
    @Test
    void displaysMessagesAndIcons() throws Exception {
        for (var mode : MessageBoxMode.values()) {
            assertEquals(mode, MessageBoxMode.fromValue(mode.value()));
        }
        assertThrows(IllegalArgumentException.class, () -> MessageBoxMode.fromValue(3));
        onFx(() -> {
            var owner = new Stage();
            var btn = new Button();
            owner.setScene(new Scene(btn, 400, 250));
            owner.show();
            try {
                for (boolean error : List.of(false, true)) {
                    String message = error ? "Cannot load" : "Ready";
                    var result = (error ? MessageBox.error(new Exception(message), btn)
                            : MessageBox.info(message, btn)).toCompletableFuture();
                    var dialog = current(MessageBox.class);
                    try {
                        assertSame(owner, dialog.getOwner());
                        assertEquals(Modality.WINDOW_MODAL, dialog.getModality());
                        assertEquals(error ? "Error" : "Information", dialog.getTitle());
                        var edtMessage = (TextArea) dialog.getScene().lookup(".text-area");
                        assertFalse(edtMessage.isEditable());
                        assertTrue(edtMessage.isWrapText());
                        assertEquals(message, edtMessage.getText());
                        var icon = (ImageView) dialog.getScene().lookup(".image-view");
                        assertFalse(icon.getImage().isError());
                        assertFalse(result.isDone());
                        var btnClose = button(dialog, "Close");
                        assertTrue(btnClose.isDefaultButton());
                        assertTrue(btnClose.isCancelButton());
                        btnClose.fire();
                        assertTrue(result.isDone());
                        assertFalse(dialog.isShowing());
                    } finally {
                        dialog.close();
                    }
                }
            } finally {
                owner.close();
            }
            return null;
        });
    }
    /** Arrow keys move between answers and Escape always rejects the question. */
    @Test
    void navigatesAnswersAndCancels() throws Exception {
        var result = onFx(() -> MessageBox.yesNo("Continue?").toCompletableFuture());
        var dialog = onFx(() -> current(MessageBox.class));
        try {
            awaitFx(() -> dialog.getScene().getFocusOwner() != null, "Missing default focus");
            onFx(() -> {
                var btnNo = button(dialog, "No");
                var btnYes = button(dialog, "Yes");
                assertTrue(btnNo.isDefaultButton());
                assertTrue(btnNo.isCancelButton());
                assertSame(btnNo, dialog.getScene().getFocusOwner());
                for (var key : List.of(KeyCode.LEFT, KeyCode.RIGHT, KeyCode.UP, KeyCode.DOWN)) {
                    var previous = dialog.getScene().getFocusOwner();
                    press(dialog, key);
                    assertSame(previous == btnNo ? btnYes : btnNo, dialog.getScene().getFocusOwner());
                }
                press(dialog, KeyCode.LEFT);
                press(dialog, KeyCode.ESCAPE);
                return null;
            });
            assertFalse(result.get(2, TimeUnit.SECONDS));
        } finally {
            onFx(() -> {
                dialog.close();
                return null;
            });
        }
    }
    /** Only explicit acceptance returns true. */
    @Test
    void distinguishesYesFromDefaultAndWindowClose() throws Exception {
        onFx(() -> {
            for (String action : List.of("Yes", "No", "Close", "Enter")) {
                var result = MessageBox.yesNo("Proceed?").toCompletableFuture();
                var dialog = current(MessageBox.class);
                try {
                    switch (action) {
                        case "Close" -> dialog.fireEvent(new WindowEvent(dialog, WindowEvent.WINDOW_CLOSE_REQUEST));
                        case "Enter" -> press(dialog, KeyCode.ENTER);
                        default -> button(dialog, action).fire();
                    }
                    assertTrue(result.isDone(), action);
                    assertEquals(action.equals("Yes"), result.join());
                    assertEquals(result.join(), dialog.dialogResultValue());
                } finally {
                    dialog.close();
                }
            }
            return null;
        });
    }

    //  ● Input
    /** A null initial value behaves like an empty draft until accepted. */
    @Test
    void acceptsReplacementForMissingValue() throws Exception {
        var result = onFx(() -> InputBox.showModal("Name", null).toCompletableFuture());
        onFx(() -> {
            var dialog = current(InputBox.class);
            try {
                var edtValue = (TextField) dialog.getScene().lookup(".text-field");
                button(dialog, "OK").fire();
                assertFalse(result.isDone());
                edtValue.setText("\u00A0One  Two\u2003");
                button(dialog, "OK").fire();
                assertEquals("One  Two", result.getNow(null).value());
            } finally {
                dialog.close();
            }
            return null;
        });
    }
    /** Empty and whitespace-only drafts stay open. An accepted draft is trimmed. */
    @Test
    void rejectsBlankInputAndTrimsAcceptedValue() throws Exception {
        var result = onFx(() -> InputBox.showModal("Name", "Original").toCompletableFuture());
        onFx(() -> {
            var dialog = current(InputBox.class);
            try {
                var edtValue = (TextField) dialog.getScene().lookup(".text-field");
                assertSame(edtValue, dialog.getScene().getFocusOwner());
                assertEquals("Original", edtValue.getText());
                var data = (InputBoxData) dialog.inputData();
                assertSame(data, dialog.resultData());
                assertEquals("Name", data.message());
                data.setNumeric(true);
                for (String blank : List.of("", "   ", "\u00A0\u2003")) {
                    edtValue.setText(blank);
                    button(dialog, "OK").fire();
                    assertTrue(dialog.isShowing());
                    assertFalse(result.isDone());
                    assertEquals("Original", data.value());
                }
                edtValue.setText("  Sales Orders  ");
                press(dialog, KeyCode.ENTER);
                assertSame(data, result.getNow(null));
                assertTrue(data.result());
                assertTrue(data.isNumeric());
                assertEquals("Sales Orders", data.value());
                assertSame(dialog.info(), data.info());
            } finally {
                dialog.close();
            }
            return null;
        });
    }
    /** Escape discards the edited text and returns the original value untouched. */
    @Test
    void preservesInitialValueOnCancel() throws Exception {
        var result = onFx(() -> InputBox.showModal("Name", " Original ").toCompletableFuture());
        onFx(() -> {
            var dialog = current(InputBox.class);
            try {
                ((TextField) dialog.getScene().lookup(".text-field")).setText("Draft");
                press(dialog, KeyCode.ESCAPE);
                assertFalse(dialog.isShowing());
            } finally {
                dialog.close();
            }
            return null;
        });
        var data = result.get(2, TimeUnit.SECONDS);
        assertFalse(data.result());
        assertEquals(ModalResult.Cancel, data.info().modalResult());
        assertEquals(" Original ", data.value());
    }

    //  ● Progress
    /** A wait window remains non-modal, updates text and resists premature dismissal. */
    @Test
    void requiresExplicitProgressCompletion() throws Exception {
        onFx(() -> {
            var dialog = new PleaseWaitDialog();
            try {
                dialog.show();
                assertEquals(Modality.NONE, dialog.getModality());
                assertEquals(StageStyle.UNDECORATED, dialog.getStyle());
                var progress = (ProgressBar) dialog.getScene().lookup(".progress-bar");
                assertTrue(progress.isIndeterminate());
                dialog.setMessage("Loading orders");
                var lblMessage = dialog.getScene().getRoot().lookupAll(".label").stream()
                        .map(Label.class::cast).filter(lbl -> "Loading orders".equals(lbl.getText()))
                        .findFirst().orElseThrow();
                assertTrue(lblMessage.isVisible());
                assertEquals("Loading orders", dialog.message());
                dialog.setMessage("  ");
                assertFalse(lblMessage.isVisible());
                assertFalse(lblMessage.isManaged());
                dialog.fireEvent(new WindowEvent(dialog, WindowEvent.WINDOW_CLOSE_REQUEST));
                assertTrue(dialog.isShowing());
                dialog.close();
                dialog.hide();
                assertTrue(dialog.isShowing());
            } finally {
                dialog.closeDialog();
            }
            assertFalse(dialog.isShowing());
            return null;
        });
    }
}
