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
import javafx.scene.control.TableCell;
import javafx.scene.control.TextField;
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
    private GridEditorError error;
    private boolean posting;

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
        var grid = getTableView();
        var column = getTableColumn();
        var row = editingRow;
        if (postBeforeNavigation()) {
            GridEditController.resume(grid, column, row, direction);
        }
    }
    /** Removes feedback on correction or when a virtualized cell is reused. */
    private void clearValidation() {
        if (error != null) {
            error.clear();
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
        if (posting || getTableRow().getItem() != editingRow) {
            return false;
        }
        posting = true;
        String draft = edt.getText();
        try {
            if (editFormat != null && !draft.isBlank() && draft.equals(initialText)) {
                cancelEdit();
                return true;
            }
            T value = parse.apply(draft);
            String rejection = GridCellEditEvent.check(this, value);
            if (rejection != null) {
                error.show(rejection.isBlank() ? invalidInputMessage : rejection);
                return false;
            }
            clearValidation();
            commitEdit(value);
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
            error.show(invalidInputMessage);
            edt.selectAll();
            return false;
        } finally {
            posting = false;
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
            error = new GridEditorError(this, edt);
            edt.addEventFilter(KeyEvent.KEY_PRESSED, this::editorKeyPressed);
            edt.focusedProperty().addListener((observable, previous, focused) -> {
                if (!focused && !DataForm.isConfirmingDiscard(edt)) {
                    postBeforeNavigation();
                }
            });
            edt.textProperty().addListener((observable, previous, text) -> clearValidation());
        }
        clearValidation();
        editingRow = getTableRow().getItem();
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
        if (GridEditController.restoreVetoedFocus(this, editingRow)) {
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
