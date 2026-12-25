/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.desktop.fx;

import tripous.data.ConfigPropertyDef;

/** A JavaFX node that edits a complex configuration property. */
public interface IConfigEditor {
    /** Loads the definition and its effective stored representation. */
    void loadValue(ConfigPropertyDef definition, String value);
    /** Returns the current representation without persisting it. Also used to detect pending edits. */
    String saveValue();
}
