/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.desktop.fx;

import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Control;
import javafx.scene.control.Label;
import javafx.scene.control.PasswordField;
import javafx.scene.control.TextField;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.stage.WindowEvent;
import tripous.Texts;

/** Common account prompt layout and modal buttons. */
final class AccountDialogPane extends VBox {
    private final Label lblDescription = new Label();
    private final GridPane fields = new GridPane();
    private final Label lblMessage = new Label();
    private final HBox buttons = new HBox(10);
    private final Button btnOK = new Button(Texts.L("OK"));

    //  ● Construction
    /** Installs the form and clears masked editors before the caller receives the result. */
    AccountDialogPane(DialogWindow dialog) {
        setSpacing(12);
        setPadding(new Insets(16));
        fields.setHgap(12);
        fields.setVgap(8);
        lblMessage.setId("lblMessage");
        btnOK.setDefaultButton(true);
        btnOK.setDisable(true);
        btnOK.setOnAction(event -> dialog.controlsToItem());
        var btnCancel = new Button(Texts.L("Cancel"));
        btnCancel.setCancelButton(true);
        btnCancel.setOnAction(event -> dialog.setModalResult(ModalResult.Cancel));
        buttons.getChildren().addAll(btnOK, btnCancel);
        buttons.setAlignment(Pos.CENTER_RIGHT);
        getChildren().addAll(lblDescription, fields, lblMessage, buttons);
        dialog.setResizable(false);
        dialog.setScene(new Scene(this));
        dialog.addEventHandler(WindowEvent.WINDOW_HIDING, event -> {
            for (var node : fields.getChildren()) {
                if (node instanceof PasswordField password) {
                    password.clear();
                }
            }
        });
    }

    //  ● Layout
    /** Adds a localized caption and its editor in tab order. */
    void addField(String caption, Control editor) {
        var label = new Label(Texts.L(caption));
        label.setLabelFor(editor);
        if (editor instanceof TextField field) {
            field.setPrefColumnCount(22);
        }
        GridPane.setHgrow(editor, Priority.ALWAYS);
        fields.addRow(fields.getRowCount(), label, editor);
    }
    /** Places an optional action before the standard buttons. */
    void addAction(Button button) {
        buttons.getChildren().addFirst(button);
    }
    /** Displays a message supplied by the caller. */
    void setMessage(String message) {
        lblMessage.setText(message);
    }
    /** Enables acceptance after the dialog has selected its mode. */
    void initialize(String description, TextField first) {
        lblDescription.setText(description);
        var window = (DialogWindow) getScene().getWindow();
        window.sizeToScene();
        Ui.center(window);
        btnOK.setDisable(false);
        first.requestFocus();
    }
    /** Displays a localized validation failure without closing the dialog. */
    void error(String message) {
        lblMessage.setText(Texts.L(message));
    }
}
