/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.desktop.fx;

import java.util.concurrent.CompletionStage;

/** Supplies the policy and execution of reference commands for an item page or custom UI. */
public interface ReferenceContextMenuHost {
    /** Creates the menu for one editor using the host's form definition. */
    default ReferenceContextMenu createReferenceContextMenu() {
        return new ReferenceContextMenu();
    }
    /** Checks whether the editor can currently offer a menu. */
    boolean canOpenRefContextMenu(ReferenceContextMenu menu);
    /** Checks the action against the current page and reference. */
    boolean canExecute(ReferenceMenuCommandContext command);
    /** Executes an allowed action on the JavaFX thread. */
    CompletionStage<?> execute(ReferenceMenuCommandContext command);
}
