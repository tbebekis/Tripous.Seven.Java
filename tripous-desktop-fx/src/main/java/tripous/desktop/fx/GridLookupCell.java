/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.desktop.fx;

import java.util.Objects;

import javafx.beans.binding.Bindings;
import javafx.scene.Node;
import javafx.scene.control.ComboBox;
import javafx.scene.control.ListCell;
import javafx.scene.control.TableCell;
import javafx.scene.control.skin.ComboBoxListViewSkin;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import tripous.data.DataColumn;
import tripous.data.DataRow;
import tripous.data.DataView;

/** Displays a lookup label and edits the stored key through a dropdown. */
final class GridLookupCell<T> extends TableCell<DataRow, T> {
    private final DataView dsChoices;
    private final DataColumn<T> colValue;
    private final DataColumn<String> colDisplay;
    private ComboBox<DataRow> cbo;

    //  ● Display and editing helpers
    /** Displays the label corresponding to the stored value. */
    private void showValue() {
        setText(isEmpty() ? null : displayText(dsChoices, colValue, colDisplay, getItem()));
        setGraphic(null);
    }
    /** Creates the dropdown editor and attaches keyboard rules to its popup. */
    private void createEditor() {
        cbo = new ComboBox<>();
        cbo.setMinWidth(0);
        cbo.setMaxWidth(Double.MAX_VALUE);
        cbo.prefWidthProperty().bind(Bindings.createDoubleBinding(
                () -> Math.max(0, getWidth() - snappedLeftInset() - snappedRightInset()),
                widthProperty(), insetsProperty()));
        cbo.setCellFactory(view -> new DisplayCell(colDisplay));
        cbo.setButtonCell(new DisplayCell(colDisplay));
        cbo.addEventFilter(KeyEvent.KEY_PRESSED, this::editorKeyPressed);
        cbo.skinProperty().addListener((observable, previous, skin) -> {
            if (skin instanceof ComboBoxListViewSkin<?> listSkin) {
                Node popupContent = listSkin.getPopupContent();
                popupContent.addEventFilter(KeyEvent.KEY_PRESSED, this::editorKeyPressed);
            }
        });
    }
    /** Handles commit and cancel while leaving list navigation to the dropdown. */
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
        DataRow choice = cbo.getValue();
        T key = choice == null ? getItem() : choice.get(colValue);
        cbo.hide();
        Runnable finish = event.getCode() == KeyCode.ESCAPE ? this::cancelEdit : () -> commitEdit(key);
        GridEditController.finishEdit(this, direction, finish);
    }

    /** Finds the lookup row for a stored key in the underlying table. */
    private static <T> DataRow findChoice(DataView dsChoices, DataColumn<T> colValue, T key) {
        if (key != null) {
            for (DataRow row : dsChoices.table().rows()) {
                if (Objects.equals(key, row.get(colValue))) {
                    return row;
                }
            }
        }
        return null;
    }

    //  ● Construction
    /** Configures the source, stored key column, and visible label column. */
    GridLookupCell(DataView dsChoices, DataColumn<T> colValue, DataColumn<String> colDisplay) {
        this.dsChoices = dsChoices;
        this.colValue = colValue;
        this.colDisplay = colDisplay;
    }

    //  ● Lookup labels
    /** Returns the visible label, falling back to the key if its row is missing. */
    static <T> String displayText(DataView dsChoices, DataColumn<T> colValue,
                                  DataColumn<String> colDisplay, T key) {
        DataRow choice = findChoice(dsChoices, colValue, key);
        return choice == null ? Objects.toString(key, "") : Objects.toString(choice.get(colDisplay), "");
    }

    //  ● Pending edits
    /** Posts the current lookup choice before the view changes rows. */
    boolean postBeforeNavigation() {
        if (isEditing()) {
            DataRow choice = cbo.getValue();
            T key = choice == null ? getItem() : choice.get(colValue);
            commitEdit(key);
            cbo.hide();
        }
        return true;
    }

    //  ● Editing
    /** Opens the dropdown with the current value selected when it is available. */
    @Override
    public void startEdit() {
        super.startEdit();
        if (!isEditing()) {
            return;
        }
        if (cbo == null) {
            createEditor();
        }
        cbo.getItems().setAll(dsChoices.rows());
        DataRow choice = findChoice(dsChoices, colValue, getItem());
        cbo.setValue(cbo.getItems().contains(choice) ? choice : null);
        setText(null);
        setGraphic(cbo);
        cbo.requestFocus();
        cbo.show();
    }
    /** Discards the pending selection and displays the stored value. */
    @Override
    public void cancelEdit() {
        super.cancelEdit();
        if (cbo != null) {
            cbo.hide();
        }
        showValue();
    }
    /** Updates the label when the grid reuses this cell. */
    @Override
    protected void updateItem(T value, boolean empty) {
        super.updateItem(value, empty);
        if (empty || !isEditing()) {
            showValue();
        }
    }

    /** Displays a choice using its label column. */
    private static final class DisplayCell extends ListCell<DataRow> {
        private final DataColumn<String> colDisplay;

        //  ● Construction
        /** Creates a list cell for the lookup label. */
        DisplayCell(DataColumn<String> colDisplay) {
            this.colDisplay = colDisplay;
        }

        //  ● Display
        /** Displays the label of the current lookup row. */
        @Override
        protected void updateItem(DataRow row, boolean empty) {
            super.updateItem(row, empty);
            setText(empty || row == null ? null : row.get(colDisplay));
        }
    }
}
