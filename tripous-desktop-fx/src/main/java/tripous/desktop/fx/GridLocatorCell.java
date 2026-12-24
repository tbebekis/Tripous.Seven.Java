/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.desktop.fx;

import java.util.function.Function;

import javafx.scene.control.TableCell;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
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

    //  ● Selection
    /** Rejects obsolete searches after a cell, row or column has been recycled or locked. */
    private boolean active() {
        var grid = getTableView();
        var column = getTableColumn();
        var position = grid == null ? null : grid.getEditingCell();
        return editingRow != null && isEditing() && !isDisabled() && isEditable() && grid != null
                && grid.isEditable() && column != null && column.isEditable() && column.isVisible()
                && position != null && position.getTableColumn() == column && position.getRow() == getIndex()
                && getTableRow() != null && getTableRow().getItem() == editingRow
                && grid.getSelectionModel().getSelectedItem() == editingRow && DS.current() == editingRow;
    }
    /** Validates the selected source row before assigning any work column. */
    private void select(DataRow source) {
        if (!active()) {
            return;
        }
        var row = editingRow;
        var previous = row.get(colKey);
        var key = LookupValues.key(colKey.type(), source.get(locator.definition().keyField()));
        if (key == null && !FieldBinding.allowsNull(colKey, locator.reference())) {
            error.show(Texts.L("A value is required."));
            return;
        }
        String rejection = GridCellEditEvent.check(this, source);
        if (!active() || row != editingRow || !LookupValues.retainsKey(row, colKey, previous)) {
            return;
        }
        if (rejection != null) {
            error.show(rejection);
            return;
        }
        var grid = getTableView();
        var column = getTableColumn();
        var value = key == null ? null : source.get(locator.sourceField());
        releaseEditor();
        commitEdit(value);
        if (LookupValues.retainsKey(row, colKey, previous) && grid.isEditable() && column.isEditable()
                && column.getTableView() == grid && grid.getItems().contains(row)) {
            locator.apply(row, colKey, key, source);
            GridEditController.resume(grid, column, row, 0);
        }
    }
    /** Releases search results and listeners before this cell is reused. */
    private void releaseEditor() {
        editingRow = null;
        if (search != null) {
            search.close();
            search = null;
            error.clear();
            error = null;
            edt = null;
        }
        setGraphic(null);
    }

    //  ● Construction
    /** Uses the projected value for display and the original work column for key conversion. */
    GridLocatorCell(GridLocator locator, DataColumn<?> colKey, DataView ds, Function<Object, String> display) {
        this.locator = locator;
        this.colKey = colKey;
        this.DS = ds;
        this.display = display;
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
        search.attach(edt, locator.definition(), locator.sourceField());
        search.display(edt, display.apply(getItem()));
        edt.addEventFilter(KeyEvent.KEY_PRESSED, event -> {
            if (!event.isConsumed() && event.getCode() == KeyCode.ESCAPE && active()) {
                event.consume();
                GridEditController.finishEdit(this, 0, this::cancelEdit);
            }
        });
        setText(null);
        setGraphic(edt);
        edt.requestFocus();
        edt.selectAll();
    }
    /** Discards unselected search text. */
    @Override
    public void cancelEdit() {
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
