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
import java.util.regex.Pattern;

import javafx.event.EventTarget;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextField;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import javafx.stage.WindowEvent;

/** Prompts for a nonblank string and preserves the initial value on cancellation. */
public class InputBox extends DialogWindow {
    // Match each Unicode whitespace run only at its start, including nonbreaking spaces.
    private static final Pattern whitespace = Pattern.compile("(?U)^\\s++|(?<!\\s)\\s++$");
    private final Label lblMessage = new Label();
    private final TextField edtValue = new TextField();
    private final Button btnOK = new Button("OK");
    private InputBoxData data;

    //  ● Construction
    /** Builds the prompt and standard acceptance and cancellation controls. */
    public InputBox() {
        setTitle("Input a Value");
        setResizable(false);
        setWidth(460);
        setHeight(180);
        setMinWidth(450);
        setMinHeight(170);
        setMaxWidth(800);
        setMaxHeight(1000);
        lblMessage.setWrapText(true);
        lblMessage.setLabelFor(edtValue);
        edtValue.setPromptText("Enter value here...");
        var scroll = new ScrollPane(lblMessage);
        scroll.setFitToWidth(true);
        scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        scroll.setMaxHeight(46);
        scroll.setStyle("-fx-background-color: transparent; -fx-background: transparent;");
        btnOK.setDefaultButton(true);
        btnOK.setDisable(true);
        btnOK.setOnAction(event -> controlsToItem());
        var btnCancel = new Button("Cancel");
        btnCancel.setCancelButton(true);
        btnCancel.setOnAction(event -> setModalResult(ModalResult.Cancel));
        var buttons = new HBox(10, btnOK, btnCancel);
        buttons.setAlignment(Pos.CENTER_RIGHT);
        var content = new VBox(10, scroll, edtValue, buttons);
        content.setPadding(new Insets(10));
        setScene(new Scene(content));
        addEventHandler(WindowEvent.WINDOW_SHOWN, event -> DialogOwner.center(this));
    }

    //  ● Initialization and transfer
    /** Loads the request without changing its initial value. */
    @Override
    protected CompletionStage<Void> windowInitialize() {
        data = (InputBoxData) inputData();
        setResultData(data);
        lblMessage.setText(data.message());
        edtValue.setText(data.value() == null ? "" : data.value());
        edtValue.requestFocus();
        btnOK.setDisable(false);
        return CompletableFuture.completedFuture(null);
    }
    /** Trims Unicode whitespace and accepts only a nonempty value. */
    @Override
    protected CompletionStage<Void> controlsToItem() {
        String value = whitespace.matcher(edtValue.getText(0, edtValue.getLength())).replaceAll("");
        if (!value.isEmpty()) {
            data.setValue(value);
            setModalResult(ModalResult.Ok);
        } else {
            edtValue.requestFocus();
        }
        return CompletableFuture.completedFuture(null);
    }

    //  ● Modal display
    /** Prompts with an empty initial value. */
    public static CompletionStage<InputBoxData> showModal(String message) {
        return showModal(message, "", null);
    }
    /** Prompts with an initial value and the default owner. */
    public static CompletionStage<InputBoxData> showModal(String message, String value) {
        return showModal(message, value, null);
    }
    /** Returns the same input data with its dialog outcome after closure. */
    public static CompletionStage<InputBoxData> showModal(String message, String value, EventTarget caller) {
        var data = new InputBoxData().setMessage(message).setValue(value);
        return DialogWindow.showModal(InputBox.class, data, caller).thenApply(info -> {
            data.setInfo(info);
            return data;
        });
    }
}
