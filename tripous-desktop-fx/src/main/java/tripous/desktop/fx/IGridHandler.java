/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.desktop.fx;

import java.util.List;
import java.util.concurrent.CompletionStage;

/** Supplies grid commands and their execution policy. */
public interface IGridHandler {
    //  ● Commands
    /** Returns commands in toolbar order. */
    List<GridCommand> getGridCommands();
    /** Checks availability against the current row and host state. */
    boolean canExecute(GridCommandContext context);
    /** Executes an action and signals completion, including asynchronous work. */
    CompletionStage<?> execute(GridCommandContext context);
}
