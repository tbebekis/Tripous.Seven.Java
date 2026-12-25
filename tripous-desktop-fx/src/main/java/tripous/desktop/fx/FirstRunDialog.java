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
import javafx.scene.control.TextField;
import tripous.Strings;
import tripous.Texts;

/** Collects details for the initial God account or a standard active user. */
public class FirstRunDialog extends DialogWindow {
    private final AccountDialogPane pane = new AccountDialogPane(this);
    private final TextField edtFullName = new TextField();
    private final TextField edtUserName = new TextField();
    private final PasswordField edtPassword = new PasswordField();
    private final PasswordField edtConfirmPassword = new PasswordField();
    private FirstRunBoxData data;

    //  ● Construction
    /** Builds the account editors. */
    public FirstRunDialog() {
        pane.addField("Full Name", edtFullName);
        pane.addField("User Name", edtUserName);
        pane.addField("Password", edtPassword);
        pane.addField("Confirm Password", edtConfirmPassword);
    }

    //  ● Initialization and transfer
    /** Selects the prompt for the requested account type. */
    @Override
    protected CompletionStage<Void> windowInitialize() {
        data = (FirstRunBoxData) inputData();
        setResultData(data);
        setTitle(Texts.L(data.isStandardAccount() ? "Create User" : "First Application Run"));
        pane.initialize(Texts.L(data.isStandardAccount() ? "Create an active account with the User role."
                : "Create the first account with God privileges."), edtFullName);
        return CompletableFuture.completedFuture(null);
    }
    /** Accepts trimmed names and an exactly confirmed password. */
    @Override
    protected CompletionStage<Void> controlsToItem() {
        String fullName = Strings.trim(edtFullName.getText());
        String userName = Strings.trim(edtUserName.getText());
        String password = edtPassword.getText();
        String confirmation = edtConfirmPassword.getText();
        if (fullName.isEmpty() || userName.isEmpty() || Strings.trim(password).isEmpty()
                || Strings.trim(confirmation).isEmpty()) {
            pane.error("Incomplete input");
        } else if (!password.equals(confirmation)) {
            pane.error("Passwords differ");
        } else {
            data.setFullName(fullName).setUserName(userName).setPassword(password);
            setModalResult(ModalResult.Ok);
        }
        return CompletableFuture.completedFuture(null);
    }

    //  ● Modal display
    /** Prompts for the first account with the default owner. */
    public static CompletionStage<FirstRunBoxData> showModal() {
        return showModal((EventTarget) null, false);
    }
    /** Prompts for the first account with the supplied caller. */
    public static CompletionStage<FirstRunBoxData> showModal(EventTarget caller) {
        return showModal(caller, false);
    }
    /** Collects account details without creating the account. */
    public static CompletionStage<FirstRunBoxData> showModal(EventTarget caller, boolean isStandardAccount) {
        var data = new FirstRunBoxData(isStandardAccount);
        return DialogWindow.showModal(FirstRunDialog.class, data, caller).thenApply(info -> {
            data.setInfo(info);
            return data;
        });
    }
}
