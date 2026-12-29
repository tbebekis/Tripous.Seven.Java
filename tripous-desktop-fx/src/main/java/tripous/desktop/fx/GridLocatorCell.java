/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.desktop.fx;

import java.util.function.Function;

import javafx.application.Platform;
import javafx.scene.control.Button;
import javafx.scene.control.TableCell;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import tripous.Texts;
import tripous.data.DataColumn;
import tripous.data.DataRow;
import tripous.data.DataView;

/** Edits a mapped detail column by selecting a locator row, never by writing the search text. */
final class GridLocatorCell extends TableCell<DataRow, Object> {
    private final GridLocator locator;
    private final DataColumn<?> colKey;
    private final DataView DS;
    private final Function<Object, String> display;
    private TextField edt;
    private LocatorSearch search;
    private GridEditorError error;
    private DataRow editingRow;
    private String initialText;
    private String rejection;
    private ReferenceContextMenu menu;

    //  ● Selection
    /** Rejects obsolete searches after a cell, row or column has been recycled or locked. */
    private boolean active() {
        var grid = getTableView();
        var column = getTableColumn();
        var position = grid == null ? null : grid.getEditingCell();
        return editingRow != null && isEditing() && !isDisabled() && isEditable() && grid != null
                && !colKey.readOnly() && !colKey.isComputed() && editingRow.findColumn(colKey.name()) == colKey
                && grid.isEditable() && column != null && column.isEditable() && column.isVisible()
                && position != null && position.getTableColumn() == column && position.getRow() == getIndex()
                && getTableRow() != null && getTableRow().getItem() == editingRow
                && grid.getSelectionModel().getSelectedItem() == editingRow && DS.current() == editingRow;
    }
    /** Validates the selected source row before assigning any work column. */
    private void select(DataRow source) {
        postReference(source, null, null);
    }
    /** Rechecks the original command after validation callbacks have run. */
    private void postReference(DataRow source, ReferenceMenuCommandContext command, Object fallback) {
        if (!active()) {
            return;
        }
        var row = editingRow;
        var previous = row.get(colKey);
        var key = LookupValues.key(colKey.type(), source == null ? fallback : source.get(locator.definition().keyField()));
        if (key == null && !FieldBinding.allowsNull(colKey, locator.reference())) {
            rejection = Texts.L("A value is required.");
            error.show(rejection);
            return;
        }
        String message = GridCellEditEvent.check(this, source);
        if (!active() || row != editingRow || !LookupValues.retainsKey(row, colKey, previous)
                || command != null && !command.isCurrent()) {
            return;
        }
        if (message != null) {
            rejection = message.isBlank() ? Texts.L("Select a locator result.") : message;
            error.show(rejection);
            return;
        }
        var grid = getTableView();
        var column = getTableColumn();
        var value = source == null ? null : source.get(locator.sourceField());
        releaseEditor();
        commitEdit(value);
        if (LookupValues.retainsKey(row, colKey, previous) && grid.isEditable() && column.isEditable()
                && column.getTableView() == grid && grid.getItems().contains(row)) {
            if (source == null && key != null) {
                row.set(colKey.name(), key);
            } else {
                locator.apply(row, colKey, key, source);
            }
            GridEditController.resume(grid, column, row, 0);
        }
    }
    /** Releases search results and listeners before this cell is reused. */
    private void releaseEditor() {
        editingRow = null;
        rejection = null;
        if (menu != null) {
            menu.close();
            menu = null;
        }
        if (search != null) {
            search.close();
            search = null;
            error.clear();
            error = null;
            edt = null;
        }
        setGraphic(null);
    }

    //  ● Keyboard handling
    /** Gives the popup first choice of Enter and Escape, then follows normal grid traversal. */
    private void editorKeyPressed(KeyEvent event) {
        if (event.isConsumed() || event.getSource() != edt || !isEditing() || event.isControlDown()
                || event.isAltDown() || event.isMetaDown()) {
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
            GridEditController.finishEdit(this, 0, this::cancelEdit);
            return;
        }
        var grid = getTableView();
        var column = getTableColumn();
        var row = editingRow;
        if (postBeforeNavigation()) {
            GridEditController.resume(grid, column, row, direction);
        }
    }

    //  ● Construction
    /** Uses the projected value for display and the original work column for key conversion. */
    GridLocatorCell(GridLocator locator, DataColumn<?> colKey, DataView ds, Function<Object, String> display) {
        this.locator = locator;
        this.colKey = colKey;
        this.DS = ds;
        this.display = display;
    }

    //  ● Pending edits
    /** Selections post immediately. Only an unchanged display can leave without a selection. */
    boolean postBeforeNavigation() {
        if (!isEditing()) {
            return true;
        }
        if (editingRow == null || getTableRow().getItem() != editingRow || search.isPending()) {
            return false;
        }
        if (rejection != null || !initialText.equals(edt.getText())) {
            error.show(rejection == null ? Texts.L("Select a locator result.") : rejection);
            return false;
        }
        cancelEdit();
        return !isEditing();
    }

    //  ● Editing
    /** Opens the editor for this column's locator source field. */
    @Override
    public void startEdit() {
        if (isEditing()) {
            return;
        }
        super.startEdit();
        if (!isEditing()) {
            return;
        }
        editingRow = getTableRow().getItem();
        edt = new TextField();
        edt.setMinWidth(0);
        edt.setMaxWidth(Double.MAX_VALUE);
        error = new GridEditorError(this, edt);
        search = new LocatorSearch(this, DS::current, this::active, this::select);
        search.setDetailGrid(true);
        if (locator.references() != null) {
            search.setRemoteSearchAsync(request -> locator.references().searchLocatorAsync(locator.reference(), request));
        }
        search.attach(edt, locator.definition(), locator.sourceField());
        search.display(edt, display.apply(getItem()));
        initialText = edt.getText();
        var editor = edt;
        editor.addEventFilter(KeyEvent.KEY_PRESSED, this::editorKeyPressed);
        editor.textProperty().addListener((sender, previous, text) -> {
            if (edt == editor) {
                rejection = null;
                error.clear();
            }
        });
        editor.focusedProperty().addListener((sender, previous, focused) -> {
            if (!focused && !DataForm.isConfirmingDiscard(editor) && edt == editor && editingRow != null && !search.isPending()
                    && (menu == null || !menu.isBusy())) {
                postBeforeNavigation();
            }
        });
        setText(null);
        var binder = ((GridDisplayColumn) getTableColumn()).referenceBinder();
        if (binder == null || locator.definition().allowedActions().isEmpty()) {
            setGraphic(edt);
        } else {
            var btnMenu = new Button("...");
            btnMenu.setFocusTraversable(false);
            btnMenu.setMinWidth(Button.USE_PREF_SIZE);
            btnMenu.getStyleClass().add("locator-box-menu-button");
            menu = binder.attachMenu(this, btnMenu, locator, (command, selection) -> postReference(selection.row(), command, selection.key()));
            HBox.setHgrow(edt, Priority.ALWAYS);
            setGraphic(new HBox(edt, btnMenu));
        }
        edt.requestFocus();
        edt.selectAll();
        Platform.runLater(() -> {
            if (edt == editor && active() && !search.isPending() && !editor.isFocused()) {
                editor.requestFocus();
            }
        });
    }
    /** Discards unselected search text. */
    @Override
    public void cancelEdit() {
        if (GridEditController.restoreVetoedFocus(this, editingRow)) {
            return;
        }
        super.cancelEdit();
        releaseEditor();
        setText(isEmpty() ? null : display.apply(getItem()));
    }
    /** Restores the stored display value outside the active edit. */
    @Override
    protected void updateItem(Object value, boolean empty) {
        super.updateItem(value, empty);
        if (empty || !isEditing()) {
            releaseEditor();
            setText(empty ? null : display.apply(value));
        }
    }
}
