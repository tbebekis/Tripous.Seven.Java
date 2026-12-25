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
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.PasswordField;
import javafx.scene.control.TextField;
import javafx.stage.Stage;
import javafx.stage.Window;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import tripous.Json;
import tripous.desktop.fx.ChangePasswordDialog;
import tripous.desktop.fx.DialogWindow;
import tripous.desktop.fx.FirstRunDialog;
import tripous.desktop.fx.LoginBoxData;
import tripous.desktop.fx.LoginDialog;
import tripous.desktop.fx.ModalResult;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises login, account creation and password changes. */
public class AccountDialogsTest extends FxTest {
    private Stage owner;

    //  ● Private methods
    /** Finds the active account dialog. */
    private static DialogWindow dialog() {
        return Window.getWindows().stream().filter(DialogWindow.class::isInstance)
                .map(DialogWindow.class::cast).findFirst().orElseThrow();
    }
    /** Finds an editor by its accessible caption. */
    static TextField editor(String caption) {
        return dialog().getScene().getRoot().lookupAll(".label").stream().map(Label.class::cast)
                .filter(label -> caption.equals(label.getText())).map(Label::getLabelFor)
                .map(TextField.class::cast).findFirst().orElseThrow();
    }
    /** Fires the default or cancel button. */
    static void click(boolean accept) {
        dialog().getScene().getRoot().lookupAll(".button").stream().map(Button.class::cast)
                .filter(button -> accept ? button.isDefaultButton() : button.isCancelButton())
                .findFirst().orElseThrow().fire();
    }
    /** Checks that validation leaves the form open with an explanation. */
    private static void rejected(String message) {
        click(true);
        assertEquals(message, ((Label) dialog().getScene().lookup("#lblMessage")).getText());
    }
    /** Waits for the separate itemToControls hook to enable the default action. */
    private static void loginReady() throws Exception {
        awaitFx(() -> dialog().getScene().getRoot().lookupAll(".button").stream()
                .filter(Button.class::isInstance).map(Button.class::cast)
                .anyMatch(btn -> btn.isDefaultButton() && !btn.isDisabled()), "Login ready");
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
                if (window instanceof LoginDialog || window instanceof FirstRunDialog || window instanceof ChangePasswordDialog) {
                    window.hide();
                }
            }
            if (owner != null) {
                owner.close();
            }
            return null;
        });
    }

    //  ● Login
    /** Shows a retry message, checks Unicode blanks and returns a selected language. */
    @Test
    void login() throws Exception {
        String value = sample();
        var data = new LoginBoxData().setUserName("alex").setMessage("Retry")
                .setSupportedCultures("en-US", "el-GR").setCultureCode("el-GR");
        var result = onFx(() -> {
            owner = new Stage();
            owner.show();
            return LoginDialog.showModal(data, owner).toCompletableFuture();
        });
        loginReady();
        onFx(() -> {
            assertSame(owner, dialog().getOwner());
            assertEquals("Retry", ((Label) dialog().getScene().lookup("#lblMessage")).getText());
            var edtUserName = editor("User Name");
            assertSame(edtUserName, dialog().getScene().getFocusOwner());
            assertEquals("alex", edtUserName.getSelectedText());
            var cboLanguage = (ComboBox<?>) dialog().getScene().lookup(".combo-box");
            assertEquals(List.of("Use profile language", "en-US", "el-GR"), cboLanguage.getItems());
            assertEquals("el-GR", cboLanguage.getValue());
            cboLanguage.getSelectionModel().select(1);
            var edtPassword = assertInstanceOf(PasswordField.class, editor("Password"));
            edtPassword.setText("\u00a0 ");
            rejected("Incomplete input");
            edtPassword.setText(value);
            edtUserName.setText(" \u00a0");
            rejected("Incomplete input");
            assertEquals("alex", data.userName());
            assertEquals("", data.password());
            edtUserName.setText("  alice\u00a0");
            click(true);
            assertTrue(edtPassword.getText().isEmpty());
            return null;
        });
        assertSame(data, result.get(5, TimeUnit.SECONDS));
        assertTrue(data.result());
        assertSame(data, data.info().resultData());
        assertEquals("alice", data.userName());
        assertEquals(value, data.password());
        assertEquals("en-US", data.cultureCode());
    }
    /** An unavailable preference falls back to the profile without selecting the first language. */
    @Test
    void profileLanguage() throws Exception {
        var data = new LoginBoxData().setUserName("alex").setCultureCode("el-GR");
        var result = onFx(() -> LoginDialog.showModal(data).toCompletableFuture());
        loginReady();
        onFx(() -> {
            var cboLanguage = (ComboBox<?>) dialog().getScene().lookup(".combo-box");
            assertEquals(List.of("Use profile language", "en-US"), cboLanguage.getItems());
            assertEquals(0, cboLanguage.getSelectionModel().getSelectedIndex());
            assertTrue(dialog().getScene().getRoot().lookupAll(".button").stream()
                    .noneMatch(node -> node instanceof Button btn && "Change Server".equals(btn.getText())));
            editor("Password").setText(sample());
            click(true);
            return null;
        });
        assertTrue(result.get(5, TimeUnit.SECONDS).result());
        assertNull(data.cultureCode());
    }
    /** Changing server cancels without transferring edits and a subsequent Cancel clears the request. */
    @Test
    void changeServer() throws Exception {
        var data = new LoginBoxData().setCanChangeServer(true).setUserName("alex");
        var result = onFx(() -> LoginDialog.showModal(data).toCompletableFuture());
        loginReady();
        onFx(() -> {
            editor("User Name").setText("draft");
            editor("Password").setText(sample());
            dialog().getScene().getRoot().lookupAll(".button").stream().filter(Button.class::isInstance)
                    .map(Button.class::cast).filter(btn -> "Change Server".equals(btn.getText()))
                    .findFirst().orElseThrow().fire();
            return null;
        });
        assertFalse(result.get(5, TimeUnit.SECONDS).result());
        assertTrue(data.changeServerRequested());
        assertEquals(ModalResult.Cancel, data.info().modalResult());
        assertEquals("alex", data.userName());
        assertEquals("", data.password());
        var retry = onFx(() -> LoginDialog.showModal(data).toCompletableFuture());
        loginReady();
        onFx(() -> {
            click(false);
            return null;
        });
        assertFalse(retry.get(5, TimeUnit.SECONDS).result());
        assertFalse(data.changeServerRequested());
    }
    /** An existing password never pre-fills the editor or enters Tripous JSON. */
    @Test
    void loginPassword() throws Exception {
        String value = UUID.randomUUID().toString();
        var data = new LoginBoxData().setPassword(value);
        assertFalse(Json.serialize(data).contains(value));
        var result = onFx(() -> LoginDialog.showModal(data).toCompletableFuture());
        loginReady();
        onFx(() -> {
            assertTrue(editor("Password").getText().isEmpty());
            dialog().close();
            return null;
        });
        assertFalse(result.get(5, TimeUnit.SECONDS).result());
        assertFalse(data.changeServerRequested());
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
