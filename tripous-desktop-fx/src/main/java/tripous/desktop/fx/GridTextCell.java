/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.desktop.fx;

import java.time.DateTimeException;
import java.util.function.Function;

import javafx.application.Platform;
import javafx.geometry.Bounds;
import javafx.scene.control.TableCell;
import javafx.scene.control.TextField;
import javafx.scene.control.Tooltip;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import tripous.data.DataRow;

/** Edits a typed cell value through a text field. */
final class GridTextCell<T> extends TableCell<DataRow, T> {
    private final Function<String, T> parse;
    private final Function<T, String> format;
    private final String invalidInputMessage;
    private final Function<T, String> editFormat;
    private String initialText;
    private DataRow editingRow;
    private TextField edt;
    private Tooltip validationMessage;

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
        if (event.getCode() == KeyCode.ESCAPE) {
            GridEditController.finishEdit(this, direction, this::cancelEdit);
            return;
        }
        if (editFormat != null) {
            var grid = getTableView();
            var column = getTableColumn();
            var row = editingRow;
            if (postBeforeNavigation()) {
                GridEditController.resume(grid, column, row, direction);
            }
            return;
        }
        T value;
        try {
            value = parse.apply(edt.getText());
        } catch (IllegalArgumentException | ArithmeticException | DateTimeException exception) {
            showValidation();
            return;
        }
        GridEditController.finishEdit(this, direction, () -> commitEdit(value));
    }
    /** Keeps invalid drafts in generated grids while retaining the manual editor policy. */
    private void editorFocusLost() {
        if (!isEditing()) {
            return;
        }
        if (editFormat != null) {
            postBeforeNavigation();
            return;
        }
        T value;
        try {
            value = parse.apply(edt.getText());
        } catch (IllegalArgumentException | ArithmeticException | DateTimeException exception) {
            cancelEdit();
            return;
        }
        commitEdit(value);
    }

    //  ● Validation feedback
    /** Shows a nearby validation message while keeping keyboard focus in the editor. */
    private void showValidation() {
        edt.setStyle("-fx-border-color: #c62828; -fx-border-radius: 3;");
        edt.setAccessibleHelp(invalidInputMessage);
        edt.selectAll();
        Bounds bounds = edt.localToScreen(edt.getBoundsInLocal());
        if (bounds != null && edt.getScene().getWindow().isShowing()) {
            if (validationMessage == null) {
                validationMessage = new Tooltip(invalidInputMessage);
                validationMessage.setStyle("-fx-background-color: #b71c1c; -fx-text-fill: white;");
                validationMessage.setHideOnEscape(false);
            }
            validationMessage.show(edt, bounds.getMinX(), bounds.getMaxY() + 4);
        }
    }
    /** Clears feedback when input changes or the cell leaves edit mode. */
    private void clearValidation() {
        if (edt != null && edt.getAccessibleHelp() != null) {
            edt.setAccessibleHelp(null);
            edt.setStyle("");
        }
        if (validationMessage != null) {
            validationMessage.hide();
        }
    }

    //  ● Construction
    /** Creates a text cell whose editor is allocated on first use. */
    GridTextCell(Function<String, T> parse, Function<T, String> format, String invalidInputMessage) {
        this(parse, format, null, invalidInputMessage);
    }
    /** Uses a separate editing representation for managed grid columns. */
    GridTextCell(Function<String, T> parse, Function<T, String> format, Function<T, String> editFormat,
                 String invalidInputMessage) {
        this.editFormat = editFormat;
        this.parse = parse;
        this.format = format;
        this.invalidInputMessage = invalidInputMessage;
    }

    //  ● Pending edits
    /** Posts the value before the view changes rows, preserving invalid text on failure. */
    boolean postBeforeNavigation() {
        if (!isEditing()) {
            return true;
        }
        String draft = edt.getText();
        try {
            if (editFormat != null) {
                if (getTableRow().getItem() != editingRow) {
                    return false;
                }
                if (!draft.isBlank() && draft.equals(initialText)) {
                    cancelEdit();
                    return true;
                }
            }
            commitEdit(parse.apply(draft));
            editingRow = null;
            return true;
        } catch (IllegalArgumentException | ArithmeticException | DateTimeException exception) {
            if (!isEditing()) {
                // JavaFX ends the cell edit before calling the column's commit handler.
                super.startEdit();
                setText(null);
                setGraphic(edt);
                edt.setText(draft);
                edt.requestFocus();
            }
            showValidation();
            return false;
        }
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
            edt.focusedProperty().addListener((observable, previous, focused) -> {
                if (!focused) {
                    editorFocusLost();
                }
            });
            edt.textProperty().addListener((observable, previous, text) -> clearValidation());
        }
        clearValidation();
        editingRow = editFormat == null ? null : getTableRow().getItem();
        initialText = (editFormat == null ? format : editFormat).apply(getItem());
        edt.setText(initialText);
        setText(null);
        setGraphic(edt);
        edt.requestFocus();
        edt.selectAll();
        Platform.runLater(() -> {
            if (isEditing() && getGraphic() == edt && edt.getScene() != null && !edt.isFocused()) {
                edt.requestFocus();
            }
        });
    }
    /** Restores the displayed value when editing is cancelled. */
    @Override
    public void cancelEdit() {
        if (editFormat != null && GridEditController.restoreVetoedFocus(this, editingRow)) {
            return;
        }
        clearValidation();
        super.cancelEdit();
        editingRow = null;
        setGraphic(null);
        setText(isEmpty() ? null : format.apply(getItem()));
    }
    /** Displays the bound value whenever the cell has no active editor. */
    @Override
    protected void updateItem(T value, boolean empty) {
        super.updateItem(value, empty);
        if (empty || !isEditing()) {
            clearValidation();
            setGraphic(null);
            setText(empty ? null : format.apply(value));
        }
    }
}
