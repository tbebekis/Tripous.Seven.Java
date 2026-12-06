/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.desktop.fx;

import javafx.scene.control.TableCell;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import tripous.data.DataRow;

/** Edits a string in place and keeps the grid selection on the edited row. */
final class GridTextCell extends TableCell<DataRow, String> {
    private TextField edt;

    //  ● Editor keyboard handling
    /** Commits or cancels an active edit and restores focus to the grid. */
    private void editorKeyPressed(KeyEvent event) {
        if (!isEditing() || event.isControlDown() || event.isAltDown() || event.isMetaDown()) {
            return;
        }
        int direction = 0;
        switch (event.getCode()) {
            case TAB -> direction = event.isShiftDown() ? -1 : 1;
            case ENTER, ESCAPE -> { }
            default -> { return; }
        }
        event.consume();
        Runnable finish = event.getCode() == KeyCode.ESCAPE ? this::cancelEdit : () -> commitEdit(edt.getText());
        GridEditController.finishEdit(this, direction, finish);
    }

    //  ● Construction
    /** Creates a text cell whose editor is allocated on first use. */
    GridTextCell() {
    }

    //  ● Editing
    /** Opens the text editor with its entire value selected. */
    @Override
    public void startEdit() {
        super.startEdit();
        if (!isEditing()) {
            return;
        }
        if (edt == null) {
            edt = new TextField();
            edt.addEventFilter(KeyEvent.KEY_PRESSED, this::editorKeyPressed);
        }
        edt.setText(getItem());
        setText(null);
        setGraphic(edt);
        edt.requestFocus();
        edt.selectAll();
    }
    /** Restores the displayed value when editing is cancelled. */
    @Override
    public void cancelEdit() {
        super.cancelEdit();
        setGraphic(null);
        setText(isEmpty() ? null : getItem());
    }
    /** Displays the bound value whenever the cell has no active editor. */
    @Override
    protected void updateItem(String value, boolean empty) {
        super.updateItem(value, empty);
        if (empty || !isEditing()) {
            setGraphic(null);
            setText(empty ? null : value);
        }
    }
}
