/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.desktop.fx;

import javafx.scene.input.KeyCombination;

/** Describes a grid action shared by its toolbar button and keyboard shortcut. */
public record GridCommand(GridActionType actionType, String name, String title, String toolTip,
                          String imageFileName, KeyCombination keyGesture, boolean isEnabled, boolean isVisible) {
    //  ● Construction
    /** Defines an action with explicit availability and visibility. */
    public GridCommand {
        java.util.Objects.requireNonNull(actionType, "actionType");
        java.util.Objects.requireNonNull(name, "name");
    }
    /** Defines a visible, enabled action. */
    public GridCommand(GridActionType actionType, String name, String title, String toolTip,
                       String imageFileName, KeyCombination keyGesture) {
        this(actionType, name, title, toolTip, imageFileName, keyGesture, true, true);
    }
}
