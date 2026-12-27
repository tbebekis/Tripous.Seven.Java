/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package passwordmanager;

import java.io.IOException;
import java.sql.SQLException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CompletionStage;

import javafx.application.Platform;
import javafx.fxml.FXML;
import javafx.fxml.FXMLLoader;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.PasswordField;
import javafx.stage.Modality;
import javafx.stage.Stage;
import passwordmanager.services.VaultService;
import tripous.data.TripousBusinessException;
import tripous.desktop.fx.TripousDesktopException;

/** Shares the modal lifecycle and background password work of both vault dialogs. */
abstract class VaultDialog extends Stage {
    @FXML private PasswordField edtPassword;
    @FXML private Label lblMessage;
    @FXML private Button btnOK;
    @FXML private Button btnCancel;

    private final CompletableFuture<Boolean> result = new CompletableFuture<>();
    private boolean accepted;
    private boolean busy;

    //  ● Submission
    /** Displays validation errors without closing the modal owner. */
    private void retry(String message) {
        busy = false;
        getScene().getRoot().setDisable(false);
        lblMessage.setText(message);
        edtPassword.requestFocus();
        edtPassword.selectAll();
    }
    /** Runs password derivation away from the JavaFX thread. */
    private void submit() {
        String password = edtPassword.getText();
        if (!matches(password)) {
            retry("The two passwords do not match.");
            return;
        }
        busy = true;
        getScene().getRoot().setDisable(true);
        lblMessage.setText("Please wait…");
        CompletableFuture.supplyAsync(() -> {
            try {
                return verify(password);
            } catch (SQLException failure) {
                throw new CompletionException(failure);
            }
        }).whenCompleteAsync((valid, failure) -> {
            busy = false;
            if (!isShowing()) {
                VaultService.lock();
            } else if (failure != null) {
                var cause = failure instanceof CompletionException ? failure.getCause() : failure;
                if (cause instanceof TripousBusinessException) {
                    retry(cause.getMessage());
                } else {
                    result.completeExceptionally(cause);
                    close();
                }
            } else if (!valid) {
                retry("Invalid master password.");
            } else {
                accepted = true;
                close();
            }
        }, Platform::runLater);
    }

    //  ● Construction
    /** Loads the concrete dialog layout and connects its buttons in Java. */
    VaultDialog(Stage owner, String title) {
        initOwner(owner);
        initModality(Modality.WINDOW_MODAL);
        setTitle(title);
        setResizable(false);
        var loader = new FXMLLoader(getClass().getResource(getClass().getSimpleName() + ".fxml"));
        loader.setController(this);
        try {
            setScene(new Scene(loader.load()));
        } catch (IOException failure) {
            throw new TripousDesktopException(failure);
        }
        btnOK.setOnAction(event -> submit());
        btnCancel.setOnAction(event -> close());
        setOnShown(event -> edtPassword.requestFocus());
        setOnCloseRequest(event -> {
            if (busy) {
                event.consume();
            }
        });
        setOnHidden(event -> {
            edtPassword.clear();
            clearConfirmation();
            result.complete(accepted);
        });
    }

    //  ● Dialog hooks
    /** Checks an optional confirmation field on the UI thread. */
    boolean matches(String password) {
        return true;
    }
    /** Clears any additional password editor. */
    void clearConfirmation() {
    }
    /** Creates or opens the vault on the worker thread. */
    abstract boolean verify(String password) throws SQLException;
    /** Completes after the dialog closes. */
    final CompletionStage<Boolean> open() {
        show();
        return result.minimalCompletionStage();
    }
}
