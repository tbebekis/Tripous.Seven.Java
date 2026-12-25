/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.desktop.fx;

import java.util.List;
import java.util.Objects;
import java.util.function.Function;
import java.util.function.Supplier;

import javafx.beans.binding.Bindings;
import javafx.scene.Node;
import javafx.scene.control.ComboBox;
import javafx.scene.control.ListCell;
import javafx.scene.control.TableCell;
import javafx.scene.control.skin.ComboBoxListViewSkin;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import tripous.Texts;
import tripous.data.DataColumn;
import tripous.data.DataRow;
import tripous.data.DataView;
import tripous.data.LookupItem;

/** Displays a lookup label and edits the stored key through a dropdown. */
final class GridLookupCell<T, U> extends TableCell<DataRow, T> {
    private final Supplier<List<U>> items;
    private final Function<T, U> find;
    private final Function<U, T> key;
    private final Function<U, String> label;
    private final boolean managed;
    private ComboBox<U> cbo;
    private U original;
    private GridEditorError error;
    private boolean posting;
    private ReferenceContextMenu menu;
    private DataRow editingRow;

    //  ● Display and editing helpers
    /** Displays the label corresponding to the stored value. */
    private void showValue() {
        U choice = isEmpty() ? null : find.apply(getItem());
        setText(isEmpty() ? null : choice == null ? Objects.toString(getItem(), "") : label.apply(choice));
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
        cbo.setCellFactory(view -> new DisplayCell());
        cbo.setButtonCell(new DisplayCell());
        error = new GridEditorError(this, cbo);
        cbo.valueProperty().addListener((sender, previous, value) -> error.clear());
        cbo.focusedProperty().addListener((sender, previous, focused) -> {
            if (!focused && isEditing() && (menu == null || !menu.isBusy())) {
                postBeforeNavigation();
            }
        });
        if (managed) {
            cbo.setOnHidden(event -> {
                if (isEditing() && cbo.getValue() != original) {
                    postBeforeNavigation();
                }
            });
        }
        cbo.addEventFilter(KeyEvent.KEY_PRESSED, this::editorKeyPressed);
        cbo.skinProperty().addListener((observable, previous, skin) -> {
            if (skin instanceof ComboBoxListViewSkin<?> listSkin) {
                Node popupContent = listSkin.getPopupContent();
                popupContent.addEventFilter(KeyEvent.KEY_PRESSED, this::editorKeyPressed);
            }
        });
    }
    /** Displays a form rejection or a generic constraint error on the active choice. */
    private void reject(String message) {
        String caption = getTableColumn() instanceof GridDisplayColumn column ? column.caption() : getTableColumn().getText();
        String fallback = Texts.L("Enter a valid value for") + " " + caption + ".";
        error.show(message.isBlank() ? fallback : message);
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
        if (event.getCode() != KeyCode.ESCAPE) {
            var row = editingRow;
            if (postBeforeNavigation()) {
                GridEditController.resume(getTableView(), getTableColumn(), row, direction);
            }
            return;
        }
        GridEditController.finishEdit(this, direction, this::cancelEdit);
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

    //  ● Reference commands
    /** Managed cells store the key using the underlying column's runtime type. */
    @SuppressWarnings("unchecked")
    private void postReference(ReferenceMenuCommandContext command, ReferenceContextMenu.Selection selection) {
        T value = (T) LookupValues.key(command.menu().target().col().type(), selection.key());
        var message = GridCellEditEvent.check(this, value);
        if (!command.isCurrent()) {
            return;
        }
        if (message != null) {
            reject(message);
            return;
        }
        var grid = getTableView();
        commitEdit(value);
        editingRow = null;
        cbo.hide();
        if (value != null && grid.getEditingCell() == null) {
            grid.refresh();
        }
    }
    /** Detaches a menu when JavaFX completes or recycles its cell. */
    private void releaseMenu() {
        if (menu != null) {
            menu.close();
            menu = null;
        }
    }

    //  ● Construction
    /** Shares dropdown navigation across data-view and descriptor-backed choices. */
    private GridLookupCell(Supplier<List<U>> items, Function<T, U> find, Function<U, T> key,
                           Function<U, String> label, boolean managed) {
        this.items = items;
        this.find = find;
        this.key = key;
        this.label = label;
        this.managed = managed;
    }

    //  ● Factories
    /** Uses a live view for the original manually configured grid editor. */
    static <T> GridLookupCell<T, DataRow> forRows(DataView dsChoices, DataColumn<T> colValue,
                                                  DataColumn<String> colDisplay) {
        return new GridLookupCell<>(dsChoices::rows, value -> findChoice(dsChoices, colValue, value),
                row -> row.get(colValue), row -> Objects.toString(row.get(colDisplay), ""), false);
    }
    /** Uses typed lookup items for a generated column. */
    static GridLookupCell<Object, LookupItem> forSource(GridLookup lookup) {
        return new GridLookupCell<>(lookup::items, lookup::findItem, lookup::key, LookupItem::toString, true);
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
        if (!isEditing()) {
            return true;
        }
        if (posting || getTableRow().getItem() != editingRow) {
            return false;
        }
        U choice = cbo.getValue();
        if (managed && (choice == null || choice == original)) {
            cancelEdit();
            return true;
        }
        posting = true;
        try {
            T value = choice == null ? getItem() : key.apply(choice);
            String rejection = GridCellEditEvent.check(this, value);
            if (rejection != null) {
                reject(rejection);
                return false;
            }
            error.clear();
            commitEdit(value);
            editingRow = null;
            cbo.hide();
            return true;
        } catch (IllegalArgumentException exception) {
            if (!isEditing()) {
                super.startEdit();
                setText(null);
                setGraphic(cbo);
            }
            reject("");
            return false;
        } finally {
            posting = false;
        }
    }

    //  ● Editing
    /** Opens the dropdown with the current value selected when it is available. */
    @Override
    public void startEdit() {
        if (isEditing()) {
            return;
        }
        super.startEdit();
        if (!isEditing()) {
            return;
        }
        if (cbo == null) {
            createEditor();
        }
        editingRow = getTableRow().getItem();
        cbo.getItems().setAll(items.get());
        U choice = find.apply(getItem());
        original = cbo.getItems().contains(choice) ? choice : null;
        cbo.setValue(original);
        setText(null);
        setGraphic(cbo);
        if (getTableColumn() instanceof GridDisplayColumn column && column.referenceBinder() != null) {
            menu = column.referenceBinder().attachMenu(this, cbo, null, this::postReference);
        }
        cbo.requestFocus();
        cbo.show();
    }
    /** Discards the pending selection and displays the stored value. */
    @Override
    public void cancelEdit() {
        if (GridEditController.restoreVetoedFocus(this, editingRow)) {
            return;
        }
        releaseMenu();
        super.cancelEdit();
        editingRow = null;
        if (cbo != null) {
            error.clear();
            cbo.hide();
        }
        showValue();
    }
    /** Updates the label when the grid reuses this cell. */
    @Override
    protected void updateItem(T value, boolean empty) {
        super.updateItem(value, empty);
        if (empty || !isEditing()) {
            releaseMenu();
            showValue();
        }
    }

    /** Displays a choice using its label column. */
    private final class DisplayCell extends ListCell<U> {
        //  ● Display
        /** Displays the label of the current lookup row. */
        @Override
        protected void updateItem(U row, boolean empty) {
            super.updateItem(row, empty);
            setText(empty || row == null ? null : label.apply(row));
        }
    }
}
