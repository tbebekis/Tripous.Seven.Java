/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.desktop.fx;

import javafx.geometry.Insets;
import javafx.scene.Scene;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressBar;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;
import javafx.stage.StageStyle;
import javafx.stage.WindowEvent;

/** Non-modal progress window whose lifetime is controlled by the operation's host. */
public class PleaseWaitDialog extends Stage {
    private final Label lblMessage = new Label();

    //  ● Construction
    /** Creates a progress window without an additional message. */
    public PleaseWaitDialog() {
        this(null);
    }
    /** Creates an undecorated progress window with an optional message. */
    public PleaseWaitDialog(String message) {
        super(StageStyle.UNDECORATED);
        setTitle("Please wait");
        setResizable(false);
        var lblTitle = new Label("Please wait...");
        lblTitle.setStyle("-fx-font-weight: bold; -fx-font-size: 15px;");
        lblMessage.setWrapText(true);
        var progress = new ProgressBar(ProgressBar.INDETERMINATE_PROGRESS);
        progress.setMaxWidth(Double.MAX_VALUE);
        progress.setPrefHeight(18);
        VBox.setMargin(progress, new Insets(12, 0, 0, 0));
        var content = new VBox(8, lblTitle, lblMessage, progress);
        content.getStyleClass().addAll("modal-dialog", "modal-dialog-border");
        content.setPadding(new Insets(20));
        content.setPrefWidth(420);
        content.setStyle("-fx-border-color: -fx-box-border;");
        setScene(new Scene(content));
        setMessage(message);
        addEventFilter(WindowEvent.WINDOW_CLOSE_REQUEST, event -> event.consume());
        addEventHandler(WindowEvent.WINDOW_SHOWN, event -> DialogOwner.center(this));
    }

    //  ● Lifetime
    /** Prevents direct hide and close requests until the operation finishes. */
    @Override
    public void hide() {
        // Only closeDialog can dismiss a running operation's window.
    }
    /** Releases the progress window when the operation finishes. */
    public void closeDialog() {
        AppForm.checkFxThread();
        super.hide();
    }

    //  ● Properties
    /** Returns the optional operation message. */
    public String message() {
        return lblMessage.getText();
    }
    /** Updates the message and adjusts the window height to the wrapped text. */
    public void setMessage(String value) {
        AppForm.checkFxThread();
        lblMessage.setText(value);
        lblMessage.setVisible(value != null && !value.isBlank());
        lblMessage.setManaged(lblMessage.isVisible());
        if (isShowing()) {
            sizeToScene();
            DialogOwner.center(this);
        }
    }
}
