/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.desktop.fx;

import javafx.application.Platform;
import javafx.scene.control.Control;
import javafx.scene.control.TableCell;
import javafx.scene.control.Tooltip;
import tripous.data.DataRow;

/** Keeps rejected input visible and focused until the user corrects or cancels it. */
final class GridEditorError {
    private final TableCell<DataRow, ?> cell;
    private final Control editor;
    private final Tooltip message = new Tooltip();

    //  ● Construction
    /** Associates feedback with one reusable editor. */
    GridEditorError(TableCell<DataRow, ?> cell, Control editor) {
        this.cell = cell;
        this.editor = editor;
        message.setStyle("-fx-background-color: #b71c1c; -fx-text-fill: white;");
        message.setHideOnEscape(false);
    }

    //  ● Feedback
    /** Reports the failure and restores focus after a pending JavaFX focus transfer. */
    void show(String text) {
        editor.setStyle("-fx-border-color: #c62828; -fx-border-radius: 3;");
        editor.setAccessibleHelp(text);
        message.setText(text);
        var bounds = editor.localToScreen(editor.getBoundsInLocal());
        if (bounds != null && editor.getScene().getWindow().isShowing()) {
            message.show(editor, bounds.getMinX(), bounds.getMaxY() + 4);
        }
        if (!editor.isFocused()) {
            editor.requestFocus();
            Platform.runLater(() -> {
                if (cell.isEditing() && editor.getAccessibleHelp() != null && !editor.isFocused()) {
                    editor.requestFocus();
                }
            });
        }
    }
    /** Removes feedback on correction, cancellation or cell reuse. */
    void clear() {
        editor.setAccessibleHelp(null);
        editor.setStyle("");
        message.hide();
    }
}
