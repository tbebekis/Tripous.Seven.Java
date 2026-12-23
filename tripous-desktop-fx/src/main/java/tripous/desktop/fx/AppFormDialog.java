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

import javafx.event.EventTarget;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Tab;
import javafx.stage.Modality;
import javafx.stage.Stage;
import javafx.stage.Window;
import javafx.stage.WindowEvent;

/** Hosts a single modal AppForm without blocking the JavaFX application thread. */
public class AppFormDialog extends Stage {
    private FormContext context;
    private boolean initialized;

    //  ● Private methods
    /** Resolves the caller before falling back to the currently focused stage. */
    private static Window findOwner(EventTarget caller) {
        if (caller instanceof Tab tab) {
            caller = tab.getTabPane();
        }
        if (caller instanceof Node node) {
            caller = node.getScene();
        }
        if (caller instanceof Scene scene) {
            caller = scene.getWindow();
        }
        if (caller instanceof Window window) {
            return window;
        }
        for (var window : Window.getWindows()) {
            if (window instanceof Stage && window.isFocused()) {
                return window;
            }
        }
        return null;
    }
    /** Prepares the owner, modality and initial dimensions before the form starts. */
    private void configure(FormContext value) {
        context = value;
        context.setDisplayMode(FormDisplayMode.Dialog);
        context.setParentControl(this);
        var owner = findOwner(context.caller());
        initOwner(owner);
        initModality(owner == null ? Modality.APPLICATION_MODAL : Modality.WINDOW_MODAL);
        setTitle(context.title());
        setWidth(960);
        setHeight(640);
        setMinWidth(800);
        setMinHeight(500);
        if (owner != null && owner.isShowing()) {
            setX(owner.getX() + (owner.getWidth() - getWidth()) / 2);
            setY(owner.getY() + (owner.getHeight() - getHeight()) / 2);
        }
    }
    /** Opens the stage only if setup has neither failed nor closed the form. */
    private CompletionStage<FormContext> open() {
        var form = context.createForm();
        var result = form.closure().thenApply(ignored -> context);
        form.setup(context);
        if (!form.isDisposed()) {
            try {
                // Hiding the owner can remove the window without a close request.
                addEventHandler(WindowEvent.WINDOW_HIDDEN, event -> form.hostHidden());
                form.getStyleClass().add("modal-dialog");
                show();
            } catch (RuntimeException failure) {
                form.endOpening(failure);
            }
        }
        return result;
    }

    //  ● Construction
    /** Installs one-time initialization on the first opening of this window. */
    public AppFormDialog() {
        addEventHandler(WindowEvent.WINDOW_SHOWN, event -> {
            if (!initialized) {
                initialized = true;
                windowInitialize();
            }
        });
    }

    //  ● Initialization
    /** Initializes window-specific controls once the stage is visible. */
    protected void windowInitialize() {
    }

    //  ● Modal display
    /** Opens the form on the JavaFX thread and returns its context after closure or a failed stage on error. */
    public static CompletionStage<FormContext> showModal(FormContext context) {
        AppForm.checkFxThread();
        Objects.requireNonNull(context, "context");
        var dialog = new AppFormDialog();
        try {
            dialog.configure(context);
            return dialog.open();
        } catch (RuntimeException failure) {
            return CompletableFuture.failedStage(failure);
        }
    }

    //  ● Properties
    /** Returns the opening context, or null for a standalone window. */
    public FormContext context() {
        return context;
    }
    /** Returns the owner or null for an application-modal opening. */
    public Window ownerWindow() {
        return getOwner();
    }
}
