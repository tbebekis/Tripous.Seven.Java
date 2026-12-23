/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.desktop.fx;

import javafx.event.EventTarget;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Tab;
import javafx.stage.Stage;
import javafx.stage.Window;

/** Shared owner resolution for standalone dialogs and modal application forms. */
final class DialogOwner {
    //  ● Construction
    /** Prevents instantiation. */
    private DialogOwner() {
    }

    //  ● Ownership
    /** Resolves the caller before falling back to the currently focused stage. */
    static Window findOwner(EventTarget caller) {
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
    /** Centers a sized dialog over its visible owner, leaving ownerless placement to JavaFX. */
    static void center(Stage dialog) {
        var owner = dialog.getOwner();
        if (owner != null && owner.isShowing()) {
            dialog.setX(owner.getX() + (owner.getWidth() - dialog.getWidth()) / 2);
            dialog.setY(owner.getY() + (owner.getHeight() - dialog.getHeight()) / 2);
        }
    }
}
