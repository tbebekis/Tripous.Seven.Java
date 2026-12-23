/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.desktop.fx;

import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;

import javafx.application.Platform;
import javafx.event.EventTarget;
import javafx.scene.Scene;
import javafx.scene.layout.StackPane;
import javafx.stage.Modality;
import javafx.stage.Stage;
import javafx.stage.WindowEvent;

/** Base window for standalone modal dialogs with asynchronous control initialization. */
public class DialogWindow extends Stage {
    private final CompletableFuture<DialogInfo> completion = new CompletableFuture<>();
    private DialogInfo info;
    private Throwable initializationFailure;
    private boolean initialized;

    //  ● Private methods
    /** Sequences the hooks on JavaFX even if a subclass finishes loading on another thread. */
    private void initialize() {
        if (initialized || !isShowing()) {
            return;
        }
        initialized = true;
        try {
            windowInitialize().thenComposeAsync(ignored -> {
                if (!isShowing()) {
                    return CompletableFuture.completedFuture(null);
                }
                return itemToControls();
            }, Platform::runLater).whenCompleteAsync((ignored, failure) -> {
                if (failure != null) {
                    failInitialization(failure);
                }
            }, Platform::runLater);
        } catch (RuntimeException failure) {
            failInitialization(failure);
        }
    }
    /** Closes a failed opening without changing a result already returned to the caller. */
    private void failInitialization(Throwable failure) {
        if (!completion.isDone()) {
            initializationFailure = failure;
            hide();
        }
    }
    /** Completes the caller's stage only after the dialog disappears. */
    private void finish() {
        if (initializationFailure == null) {
            completion.complete(info);
        } else {
            completion.completeExceptionally(initializationFailure);
        }
    }

    //  ● Construction
    /** Installs one-time initialization and completion for the window. */
    public DialogWindow() {
        addEventHandler(WindowEvent.WINDOW_SHOWN, event -> Platform.runLater(this::initialize));
        addEventHandler(WindowEvent.WINDOW_HIDDEN, event -> finish());
    }

    //  ● Initialization
    /** Adds a styleable border around the existing content without nesting repeated wrappers. */
    protected void ensureModalBorder() {
        var scene = getScene();
        if (scene != null && scene.getRoot().getStyleClass().contains("modal-dialog-border")) {
            return;
        }
        var border = new StackPane();
        border.getStyleClass().addAll("modal-dialog", "modal-dialog-border");
        if (scene == null) {
            setScene(new Scene(border));
        } else {
            var content = scene.getRoot();
            scene.setRoot(border);
            border.getChildren().add(content);
        }
    }
    /** Initializes dialog-specific state once after the window opens. */
    protected CompletionStage<Void> windowInitialize() {
        return CompletableFuture.completedFuture(null);
    }
    /** Loads the input into controls after window initialization succeeds. */
    protected CompletionStage<Void> itemToControls() {
        return CompletableFuture.completedFuture(null);
    }
    /** Copies values back when explicitly invoked by the dialog's acceptance handler. */
    protected CompletionStage<Void> controlsToItem() {
        return CompletableFuture.completedFuture(null);
    }

    //  ● Modal display
    /** Associates the request and opens this stage without a nested event loop. */
    final CompletionStage<DialogInfo> open(DialogInfo value) {
        info = value;
        initOwner(info.parent());
        initModality(info.parent() == null ? Modality.APPLICATION_MODAL : Modality.WINDOW_MODAL);
        ensureModalBorder();
        show();
        return completion.minimalCompletionStage();
    }
    /** Opens the requested dialog with default input and ownership. */
    public static CompletionStage<DialogInfo> showModal(Class<? extends DialogWindow> type) {
        return showModal(type, null, null);
    }
    /** Uses the caller for ownership and leaves input at its default. */
    public static CompletionStage<DialogInfo> showModal(Class<? extends DialogWindow> type, EventTarget caller) {
        return showModal(type, null, caller);
    }
    /** Opens the dialog with explicit input and the default owner. */
    public static CompletionStage<DialogInfo> showModal(Class<? extends DialogWindow> type, Object inputData) {
        return showModal(type, Objects.requireNonNull(inputData, "inputData"), null);
    }
    /** Opens the dialog with independent input and caller arguments. */
    public static CompletionStage<DialogInfo> showModal(Class<? extends DialogWindow> type, Object inputData,
                                                        EventTarget caller) {
        return new DialogInfo().showModal(type, inputData, caller);
    }

    //  ● Properties
    /** Returns the associated modal request. */
    public DialogInfo info() {
        return info;
    }
    /** Returns the current result or None before an outcome is selected. */
    public ModalResult modalResult() {
        return info == null ? ModalResult.None : info.modalResult();
    }
    /** Records the result and closes the window for Ok or Cancel. */
    public void setModalResult(ModalResult value) {
        AppForm.checkFxThread();
        if (info != null && !completion.isDone()) {
            info.setModalResult(Objects.requireNonNull(value, "modal result"));
            if (value != ModalResult.None) {
                close();
            }
        }
    }
    /** Returns the input of this opening. */
    public Object inputData() {
        return info == null ? null : info.inputData();
    }
    /** Returns the current output of this opening. */
    public Object resultData() {
        return info == null ? null : info.resultData();
    }
    /** Stores output for the caller before closing. */
    public void setResultData(Object value) {
        AppForm.checkFxThread();
        if (info != null && !completion.isDone()) {
            info.setResultData(value);
        }
    }
}
