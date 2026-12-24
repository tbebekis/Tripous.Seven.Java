/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.desktop.fx;

import java.util.Objects;

import javafx.scene.control.TableView;
import tripous.data.DataRow;
import tripous.data.MemTable;

/** Associates a grid command with its originating view and work table. */
public class GridCommandContext {
    private final GridCommand command;
    private final TableView<DataRow> grid;
    private final MemTable tbl;

    //  ● Construction
    /** Captures the command target without caching a row index. */
    public GridCommandContext(GridCommand command, TableView<DataRow> grid, MemTable tbl) {
        this.command = Objects.requireNonNull(command, "command");
        this.grid = Objects.requireNonNull(grid, "grid");
        this.tbl = Objects.requireNonNull(tbl, "table");
    }

    //  ● Properties
    /** Returns the requested action. */
    public GridCommand command() {
        return command;
    }
    /** Returns the originating grid. */
    public TableView<DataRow> grid() {
        return grid;
    }
    /** Returns the bound work table. */
    public MemTable table() {
        return tbl;
    }
}
