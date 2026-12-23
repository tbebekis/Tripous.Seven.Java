/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.desktop.fx;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;

import javafx.event.EventTarget;
import javafx.stage.Window;

/** Carries the caller, input and result of a standalone modal dialog. */
public class DialogInfo {
    private DialogWindow dialog;
    private Window parent;
    private EventTarget caller;
    private Object inputData;
    private ModalResult modalResult = ModalResult.None;
    private Object resultData;
    private Object tag;
    private final Map<String, Object> params = new LinkedHashMap<>();

    //  ● Construction
    /** Creates an empty request that can be configured before opening. */
    public DialogInfo() {
    }

    //  ● Modal display
    /** Opens the dialog using this request as input. */
    public CompletionStage<DialogInfo> showModal(Class<? extends DialogWindow> type) {
        return showModal(type, null, null);
    }
    /** Opens the dialog for the supplied caller using this request as input. */
    public CompletionStage<DialogInfo> showModal(Class<? extends DialogWindow> type, EventTarget caller) {
        return showModal(type, null, caller);
    }
    /** Opens the dialog with explicit input and the default owner. */
    public CompletionStage<DialogInfo> showModal(Class<? extends DialogWindow> type, Object inputData) {
        return showModal(type, inputData, null);
    }
    /** Constructs and shows a public no-argument dialog on the JavaFX thread. */
    public CompletionStage<DialogInfo> showModal(Class<? extends DialogWindow> type, Object inputData,
                                                 EventTarget caller) {
        AppForm.checkFxThread();
        Objects.requireNonNull(type, "type");
        if (dialog != null && dialog.isShowing()) {
            throw new IllegalStateException("This request already has an open dialog.");
        }
        try {
            dialog = type.getConstructor().newInstance();
            this.caller = caller == null ? Ui.mainWindow() : caller;
            parent = Ui.getOwnerWindow(this.caller);
            this.inputData = inputData == null ? this : inputData;
            modalResult = ModalResult.None;
            resultData = null;
            return dialog.open(this);
        } catch (ReflectiveOperationException failure) {
            return CompletableFuture.failedStage(new IllegalStateException(
                    "Cannot construct " + type.getName() + " using a public no-argument constructor.", failure));
        } catch (RuntimeException failure) {
            return CompletableFuture.failedStage(failure);
        }
    }

    //  ● Properties
    /** Returns the constructed dialog or null before opening. */
    public DialogWindow dialog() {
        return dialog;
    }
    /** Returns the resolved owner or null for application modality. */
    public Window parent() {
        return parent;
    }
    /** Returns the supplied control, window or other calling target. */
    public EventTarget caller() {
        return caller;
    }
    /** Returns the supplied input or this request when no input was supplied. */
    public Object inputData() {
        return inputData;
    }
    /** Returns the outcome selected by the dialog. */
    public ModalResult modalResult() {
        return modalResult;
    }
    /** Records the outcome before the dialog closes. */
    void setModalResult(ModalResult value) {
        modalResult = value;
    }
    /** Reports whether the user accepted the dialog. */
    public boolean result() {
        return modalResult == ModalResult.Ok;
    }
    /** Returns the payload supplied by the dialog. */
    public Object resultData() {
        return resultData;
    }
    /** Records the dialog's output. */
    void setResultData(Object value) {
        resultData = value;
    }
    /** Returns application-specific information. */
    public Object tag() {
        return tag;
    }
    /** Stores application-specific information. */
    public DialogInfo setTag(Object value) {
        tag = value;
        return this;
    }
    /** Returns the live, case-sensitive parameters of this request. */
    public Map<String, Object> params() {
        return params;
    }
}
