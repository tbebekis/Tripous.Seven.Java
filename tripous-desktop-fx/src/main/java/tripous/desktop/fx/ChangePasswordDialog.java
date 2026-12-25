/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.desktop.fx;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;

import javafx.event.EventTarget;
import javafx.scene.control.PasswordField;
import tripous.Strings;
import tripous.Texts;

/** Collects a personal password change or an administrative reset. */
public class ChangePasswordDialog extends DialogWindow {
    /** Identifies the target user and the required editors. */
    private record Request(String userName, boolean requireCurrentPassword) {
    }

    private final AccountDialogPane pane = new AccountDialogPane(this);
    private final PasswordField edtCurrentPassword = new PasswordField();
    private final PasswordField edtNewPassword = new PasswordField();
    private final PasswordField edtConfirmPassword = new PasswordField();
    private String currentPassword = "";
    private String newPassword = "";

    //  ● Construction
    /** Creates the password change prompt. */
    public ChangePasswordDialog() {
        setTitle(Texts.L("Change Password"));
    }

    //  ● Initialization and transfer
    /** Identifies the account and focuses the first required field. */
    @Override
    protected CompletionStage<Void> windowInitialize() {
        var request = (Request) inputData();
        if (request.requireCurrentPassword()) {
            pane.addField("Current Password", edtCurrentPassword);
        }
        pane.addField("New Password", edtNewPassword);
        pane.addField("Confirm Password", edtConfirmPassword);
        pane.initialize(Texts.L("User") + ": " + request.userName(),
                request.requireCurrentPassword() ? edtCurrentPassword : edtNewPassword);
        return CompletableFuture.completedFuture(null);
    }
    /** Validates required fields and preserves the exact accepted values. */
    @Override
    protected CompletionStage<Void> controlsToItem() {
        boolean required = ((Request) inputData()).requireCurrentPassword();
        String current = edtCurrentPassword.getText();
        String password = edtNewPassword.getText();
        String confirmation = edtConfirmPassword.getText();
        if ((required && Strings.trim(current).isEmpty()) || Strings.trim(password).isEmpty()
                || Strings.trim(confirmation).isEmpty()) {
            pane.error("All password fields are required.");
        } else if (!password.equals(confirmation)) {
            pane.error("Passwords differ.");
        } else {
            currentPassword = required ? current : "";
            newPassword = password;
            setModalResult(ModalResult.Ok);
        }
        return CompletableFuture.completedFuture(null);
    }

    //  ● Modal display
    /** Prompts for a personal password change with the default owner. */
    public static CompletionStage<ChangePasswordDialog> showModal(String userName) {
        return showModal(userName, null, true);
    }
    /** Prompts for a personal password change with the supplied caller. */
    public static CompletionStage<ChangePasswordDialog> showModal(String userName, EventTarget caller) {
        return showModal(userName, caller, true);
    }
    /** Omits the current password for administrative resets. */
    public static CompletionStage<ChangePasswordDialog> showModal(String userName, EventTarget caller,
                                                                  boolean requireCurrentPassword) {
        var request = new Request(userName, requireCurrentPassword);
        return DialogWindow.showModal(ChangePasswordDialog.class, request, caller)
                .thenApply(info -> (ChangePasswordDialog) info.dialog());
    }

    //  ● Properties
    /** Returns the accepted current password or an empty string for a reset or cancellation. */
    public String currentPassword() {
        return currentPassword;
    }
    /** Returns the accepted password or an empty string on cancellation. */
    public String newPassword() {
        return newPassword;
    }
    /** Returns the confirmation, which must exactly match the accepted password. */
    public String confirmPassword() {
        return newPassword;
    }
    /** Reports whether the user accepted the change. */
    public boolean result() {
        return modalResult() == ModalResult.Ok;
    }
}
