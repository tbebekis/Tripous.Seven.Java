/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.desktop.fx;

import java.util.Arrays;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;

import javafx.event.EventTarget;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.PasswordField;
import javafx.scene.control.TextField;
import tripous.Strings;
import tripous.Texts;

/** Collects credentials and a language preference for authentication by the caller. */
public class LoginDialog extends DialogWindow {
    private final AccountDialogPane pane = new AccountDialogPane(this);
    private final TextField edtUserName = new TextField();
    private final PasswordField edtPassword = new PasswordField();
    private final ComboBox<String> cboLanguage = new ComboBox<>();
    private LoginBoxData data;

    //  ● Construction
    /** Builds the login fields in tab order. */
    public LoginDialog() {
        setTitle(Texts.L("Login"));
        pane.addField("User Name", edtUserName);
        pane.addField("Password", edtPassword);
        cboLanguage.setMaxWidth(Double.MAX_VALUE);
        pane.addField("Language", cboLanguage);
    }

    //  ● Initialization and transfer
    /** Adds the server action only for remote clients that request it. */
    @Override
    protected CompletionStage<Void> windowInitialize() {
        data = (LoginBoxData) inputData();
        setResultData(data);
        if (data.canChangeServer()) {
            var btnChangeServer = new Button(Texts.L("Change Server"));
            btnChangeServer.setOnAction(event -> {
                data.setChangeServerRequested(true);
                setModalResult(ModalResult.Cancel);
            });
            pane.addAction(btnChangeServer);
        }
        return CompletableFuture.completedStage(null);
    }
    /** Defaults to the profile language when the supplied culture is unavailable. */
    @Override
    protected CompletionStage<Void> itemToControls() {
        var cultures = data.supportedCultures();
        cboLanguage.getItems().add(Texts.L("Use profile language"));
        cboLanguage.getItems().addAll(cultures);
        cboLanguage.getSelectionModel().select(Arrays.asList(cultures).indexOf(data.cultureCode()) + 1);
        pane.setMessage(data.message());
        edtUserName.setText(Strings.trim(data.userName()).isEmpty() ? "" : data.userName());
        pane.initialize(Texts.L("Please enter your credentials."), edtUserName);
        edtUserName.selectAll();
        return CompletableFuture.completedStage(null);
    }
    /** Transfers complete credentials only on OK and preserves password whitespace. */
    @Override
    protected CompletionStage<Void> controlsToItem() {
        String userName = Strings.trim(edtUserName.getText());
        String password = edtPassword.getText();
        if (userName.isEmpty() || Strings.trim(password).isEmpty()) {
            pane.error("Incomplete input");
        } else {
            data.setUserName(userName).setPassword(password)
                    .setCultureCode(cboLanguage.getSelectionModel().getSelectedIndex() > 0 ? cboLanguage.getValue() : null);
            setModalResult(ModalResult.Ok);
        }
        return CompletableFuture.completedStage(null);
    }

    //  ● Modal display
    /** Opens the login prompt with the default owner. */
    public static CompletionStage<LoginBoxData> showModal(LoginBoxData data) {
        return showModal(data, null);
    }
    /** Returns the supplied data with the outcome of this opening. */
    public static CompletionStage<LoginBoxData> showModal(LoginBoxData data, EventTarget caller) {
        Objects.requireNonNull(data, "data").setChangeServerRequested(false);
        return DialogWindow.showModal(LoginDialog.class, data, caller).thenApply(info -> {
            data.setInfo(info);
            return data;
        });
    }
}
