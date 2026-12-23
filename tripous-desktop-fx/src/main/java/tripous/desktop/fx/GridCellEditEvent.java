/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.desktop.fx;

import java.io.Serial;

import javafx.event.Event;
import javafx.event.EventType;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import tripous.data.DataRow;

/** A converted grid draft that the form may reject before the column writes it. */
public final class GridCellEditEvent extends Event {
    @Serial
    private static final long serialVersionUID = 1L;
    /** Checks the converted value before any commit handler runs. */
    public static final EventType<GridCellEditEvent> VALIDATING = new EventType<>("TRIPOUS_GRID_VALIDATING");
    /** Allows a final veto after validation and before the JavaFX edit commit. */
    public static final EventType<GridCellEditEvent> COMMITTING = new EventType<>("TRIPOUS_GRID_COMMITTING");

    private final DataRow row;
    private final TableColumn<DataRow, ?> column;
    private final Object value;
    private final Decision decision = new Decision();

    //  ● Construction
    /** Targets the grid so applications can handle both manual and generated columns. */
    private GridCellEditEvent(EventType<GridCellEditEvent> type, TableCell<DataRow, ?> cell, Object value) {
        super(cell.getTableView(), cell.getTableView(), type);
        row = cell.getTableRow().getItem();
        column = cell.getTableColumn();
        this.value = value;
    }

    //  ● Validation
    /** Returns null on acceptance or the first rejection message, possibly empty. */
    static String check(TableCell<DataRow, ?> cell, Object value) {
        var event = new GridCellEditEvent(VALIDATING, cell, value);
        cell.getTableView().fireEvent(event);
        if (event.decision.message == null) {
            event = new GridCellEditEvent(COMMITTING, cell, value);
            cell.getTableView().fireEvent(event);
        }
        return event.decision.message;
    }
    /** Rejects the draft and optionally supplies a user-facing error message. */
    public void reject(String message) {
        if (decision.message == null) {
            decision.message = message == null ? "" : message;
        }
        consume();
    }

    //  ● Properties
    /** Returns the row being edited before filtering or sorting can move it. */
    public DataRow row() {
        return row;
    }
    /** Returns the column, including the specific part of a split timestamp. */
    public TableColumn<DataRow, ?> column() {
        return column;
    }
    /** Returns the converted editor value, including null for a permitted clear. */
    public Object value() {
        return value;
    }

    /** Shares the veto across JavaFX event copies during dispatch. */
    private static final class Decision {
        private String message;
    }
}
