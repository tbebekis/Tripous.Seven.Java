/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.tests.fx;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.PasswordField;
import javafx.scene.control.TextField;
import javafx.stage.Stage;
import javafx.stage.Window;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import tripous.desktop.fx.ChangePasswordDialog;
import tripous.desktop.fx.DialogWindow;
import tripous.desktop.fx.FirstRunDialog;
import tripous.desktop.fx.ModalResult;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises both account creation prompts and both password change modes. */
public class AccountDialogsTest extends FxTest {
    private Stage owner;

    //  ● Private methods
    /** Finds the active account dialog. */
    private static DialogWindow dialog() {
        return Window.getWindows().stream().filter(DialogWindow.class::isInstance)
                .map(DialogWindow.class::cast).findFirst().orElseThrow();
    }
    /** Finds an editor by its accessible caption. */
    private static TextField editor(String caption) {
        return dialog().getScene().getRoot().lookupAll(".label").stream().map(Label.class::cast)
                .filter(label -> caption.equals(label.getText())).map(Label::getLabelFor)
                .map(TextField.class::cast).findFirst().orElseThrow();
    }
    /** Fires the default or cancel button. */
    private static void click(boolean accept) {
        dialog().getScene().getRoot().lookupAll(".button").stream().map(Button.class::cast)
                .filter(button -> accept ? button.isDefaultButton() : button.isCancelButton())
                .findFirst().orElseThrow().fire();
    }
    /** Checks that validation leaves the form open with an explanation. */
    private static void rejected(String message) {
        click(true);
        assertEquals(message, ((Label) dialog().getScene().lookup("#lblMessage")).getText());
    }
    /** Generates a distinctive value with significant whitespace on both sides. */
    private static String sample() {
        return "  " + UUID.randomUUID() + "\u00a0 ";
    }

    //  ● Cleanup
    /** Closes any windows left by a failed assertion. */
    @AfterEach
    void cleanup() throws Exception {
        onFx(() -> {
            for (var window : List.copyOf(Window.getWindows())) {
                if (window instanceof FirstRunDialog || window instanceof ChangePasswordDialog) {
                    window.hide();
                }
            }
            if (owner != null) {
                owner.close();
            }
            return null;
        });
    }

    //  ● Account creation
    /** The first account requires both names and exact password confirmation. */
    @Test
    void firstRun() throws Exception {
        String value = sample();
        var result = onFx(() -> FirstRunDialog.showModal().toCompletableFuture());
        onFx(() -> {
            assertEquals("First Application Run", dialog().getTitle());
            assertSame(editor("Full Name"), dialog().getScene().getFocusOwner());
            editor("Full Name").setText("\u00a0 Alex Doe  ");
            editor("User Name").setText("\u00a0 ");
            var password = assertInstanceOf(PasswordField.class, editor("Password"));
            var confirmation = assertInstanceOf(PasswordField.class, editor("Confirm Password"));
            password.setText(value);
            confirmation.setText(value);
            rejected("Incomplete input");
            editor("User Name").setText("  alex\u00a0");
            password.setText("\u00a0 ");
            confirmation.setText("\u00a0 ");
            rejected("Incomplete input");
            password.setText(value);
            confirmation.setText(value.substring(1));
            rejected("Passwords differ");
            confirmation.setText(value);
            click(true);
            assertTrue(password.getText().isEmpty() && confirmation.getText().isEmpty());
            return null;
        });
        var data = result.get(5, TimeUnit.SECONDS);
        assertTrue(data.result());
        assertSame(data, data.info().resultData());
        assertEquals("Alex Doe", data.fullName());
        assertEquals("alex", data.userName());
        assertTrue(value.equals(data.password()));
    }
    /** The standard user prompt respects its owner and discards cancelled input. */
    @Test
    void standardAccount() throws Exception {
        var result = onFx(() -> {
            owner = new Stage();
            owner.show();
            return FirstRunDialog.showModal(owner, true).toCompletableFuture();
        });
        onFx(() -> {
            assertSame(owner, dialog().getOwner());
            assertEquals("Create User", dialog().getTitle());
            editor("Password").setText(sample());
            click(false);
            return null;
        });
        var data = result.get(5, TimeUnit.SECONDS);
        assertFalse(data.result());
        assertEquals(ModalResult.Cancel, data.info().modalResult());
        assertTrue(data.password() == null);
    }

    //  ● Password changes
    /** Personal changes preserve the current and new passwords independently. */
    @Test
    void personalChange() throws Exception {
        String old = sample();
        String value = sample();
        var result = onFx(() -> ChangePasswordDialog.showModal("alex").toCompletableFuture());
        onFx(() -> {
            var current = assertInstanceOf(PasswordField.class, editor("Current Password"));
            assertSame(current, dialog().getScene().getFocusOwner());
            var password = assertInstanceOf(PasswordField.class, editor("New Password"));
            var confirmation = assertInstanceOf(PasswordField.class, editor("Confirm Password"));
            password.setText(value);
            confirmation.setText(value);
            current.setText("\u00a0 ");
            rejected("All password fields are required.");
            current.setText(old);
            confirmation.setText(value.substring(1));
            rejected("Passwords differ.");
            confirmation.setText(value);
            click(true);
            assertTrue(current.getText().isEmpty() && password.getText().isEmpty() && confirmation.getText().isEmpty());
            return null;
        });
        var change = result.get(5, TimeUnit.SECONDS);
        assertTrue(change.result());
        assertTrue(old.equals(change.currentPassword()));
        assertTrue(value.equals(change.newPassword()) && value.equals(change.confirmPassword()));
    }
    /** An administrative reset requires only the new password and confirmation. */
    @Test
    void reset() throws Exception {
        String value = sample();
        var result = onFx(() -> ChangePasswordDialog.showModal("alex", null, false).toCompletableFuture());
        onFx(() -> {
            assertEquals(2, dialog().getScene().getRoot().lookupAll(".password-field").size());
            assertSame(editor("New Password"), dialog().getScene().getFocusOwner());
            editor("New Password").setText(value);
            rejected("All password fields are required.");
            editor("Confirm Password").setText(value);
            click(true);
            return null;
        });
        var change = result.get(5, TimeUnit.SECONDS);
        assertTrue(change.result());
        assertTrue(change.currentPassword().isEmpty());
        assertTrue(value.equals(change.newPassword()));
    }
    /** Window closure discards even valid input. */
    @Test
    void closeWithoutAcceptance() throws Exception {
        var result = onFx(() -> ChangePasswordDialog.showModal("alex", null).toCompletableFuture());
        onFx(() -> {
            var current = editor("Current Password");
            current.setText(sample());
            String value = sample();
            editor("New Password").setText(value);
            editor("Confirm Password").setText(value);
            dialog().close();
            assertTrue(current.getText().isEmpty());
            return null;
        });
        var change = result.get(5, TimeUnit.SECONDS);
        assertFalse(change.result());
        assertTrue(change.currentPassword().isEmpty() && change.newPassword().isEmpty());
    }
}
