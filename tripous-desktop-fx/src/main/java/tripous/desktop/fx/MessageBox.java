/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.desktop.fx;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;

import javafx.event.EventTarget;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.TextArea;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import javafx.scene.text.Font;
import javafx.scene.text.Text;
import javafx.stage.Modality;
import javafx.stage.Stage;
import javafx.stage.WindowEvent;
import tripous.TripousImages;

/** Displays selectable messages and Yes/No questions without blocking the JavaFX thread. */
public class MessageBox extends Stage {
    private boolean dialogResultValue;

    //  ● Private methods
    /** Loads the same message icons used by the desktop reference implementation. */
    private static ImageView icon(MessageBoxMode mode) {
        String file = switch (mode) {
            case Info -> "information.png";
            case Error -> "error.png";
            case Question -> "emotion_question.png";
        };
        try (var stream = TripousImages.open(file)) {
            return new ImageView(new Image(Objects.requireNonNull(stream, file)));
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
    }
    /** Sizes short messages to their content and keeps long messages scrollable. */
    private static TextArea messageArea(String message) {
        var edtMessage = new TextArea(message);
        edtMessage.setEditable(false);
        edtMessage.setWrapText(true);
        edtMessage.setFont(Font.font(14));
        var text = new Text(message);
        text.setFont(edtMessage.getFont());
        double width = Math.clamp(text.getLayoutBounds().getWidth() + 30, 300, 620);
        text.setWrappingWidth(width - 30);
        edtMessage.setPrefSize(width, Math.clamp(text.getLayoutBounds().getHeight() + 20, 42, 420));
        return edtMessage;
    }
    /** Moves focus between the two answers for any arrow key. */
    private static void connectButtons(Button btn, Button other) {
        btn.addEventFilter(KeyEvent.KEY_PRESSED, event -> {
            if (event.getCode().isArrowKey()) {
                other.requestFocus();
                event.consume();
            }
        });
    }
    /** Builds a modal window and completes the result only when the window closes. */
    private static CompletionStage<Boolean> showDialog(MessageBoxMode mode, String message, EventTarget caller) {
        AppForm.checkFxThread();
        var dialog = new MessageBox();
        var owner = DialogOwner.findOwner(caller);
        dialog.initOwner(owner);
        dialog.initModality(owner == null ? Modality.APPLICATION_MODAL : Modality.WINDOW_MODAL);
        dialog.setTitle(switch (mode) {
            case Info -> "Information";
            case Error -> "Error";
            case Question -> "Question";
        });
        var buttons = new HBox(10);
        buttons.setAlignment(Pos.CENTER_RIGHT);
        var btnDefault = new Button(mode == MessageBoxMode.Question ? "No" : "Close");
        btnDefault.setPrefWidth(70);
        btnDefault.setDefaultButton(true);
        btnDefault.setCancelButton(true);
        btnDefault.setOnAction(event -> dialog.close());
        if (mode == MessageBoxMode.Question) {
            var btnYes = new Button("Yes");
            btnYes.setPrefWidth(70);
            btnYes.setOnAction(event -> {
                dialog.dialogResultValue = true;
                dialog.close();
            });
            connectButtons(btnYes, btnDefault);
            connectButtons(btnDefault, btnYes);
            buttons.getChildren().add(btnYes);
        }
        buttons.getChildren().add(btnDefault);
        var content = new VBox(20, new HBox(15, icon(mode), messageArea(message)), buttons);
        content.setPadding(new Insets(20));
        content.getStyleClass().addAll("modal-dialog", "modal-dialog-border");
        dialog.setScene(new Scene(content));
        var result = new CompletableFuture<Boolean>();
        dialog.addEventHandler(WindowEvent.WINDOW_SHOWN, event -> {
            DialogOwner.center(dialog);
            btnDefault.requestFocus();
        });
        dialog.addEventHandler(WindowEvent.WINDOW_HIDDEN, event -> result.complete(dialog.dialogResultValue()));
        dialog.show();
        return result.minimalCompletionStage();
    }

    //  ● Construction
    /** Creates a non-resizable message window. */
    public MessageBox() {
        setResizable(false);
        setMinWidth(380);
        setMaxWidth(720);
    }

    //  ● Messages
    /** Displays an informational message with the default owner. */
    public static CompletionStage<Void> info(String message) {
        return info(message, null);
    }
    /** Displays an informational message for the caller. */
    public static CompletionStage<Void> info(String message, EventTarget caller) {
        return showDialog(MessageBoxMode.Info, message, caller).thenApply(ignored -> null);
    }
    /** Displays an error message with the default owner. */
    public static CompletionStage<Void> error(String message) {
        return error(message, null);
    }
    /** Displays an error message for the caller. */
    public static CompletionStage<Void> error(String message, EventTarget caller) {
        return showDialog(MessageBoxMode.Error, message, caller).thenApply(ignored -> null);
    }
    /** Displays the exception message with the default owner. */
    public static CompletionStage<Void> error(Exception failure) {
        return error(failure, null);
    }
    /** Displays only the exception message for the caller. */
    public static CompletionStage<Void> error(Exception failure, EventTarget caller) {
        return error(failure.getMessage(), caller);
    }
    /** Asks a question with the default owner. */
    public static CompletionStage<Boolean> yesNo(String message) {
        return yesNo(message, null);
    }
    /** Returns true only for an explicit Yes. */
    public static CompletionStage<Boolean> yesNo(String message, EventTarget caller) {
        return showDialog(MessageBoxMode.Question, message, caller);
    }

    //  ● Properties
    /** Reports whether Yes was chosen. */
    public boolean dialogResultValue() {
        return dialogResultValue;
    }
}
