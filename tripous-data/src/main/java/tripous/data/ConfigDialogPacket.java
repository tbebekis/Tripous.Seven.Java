/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

import java.util.LinkedHashMap;

/** Carries editable settings grouped by scope in application display order. */
public final class ConfigDialogPacket {
    private LinkedHashMap<ConfigScope, ConfigDialogEntry[]> scopes = new LinkedHashMap<>();

    //  ● Construction
    /** Creates a packet with no editable scopes. */
    public ConfigDialogPacket() {
    }

    //  ● Properties
    /** Returns the mutable scopes in display order, including after JSON loading. */
    public LinkedHashMap<ConfigScope, ConfigDialogEntry[]> scopes() {
        return scopes;
    }
    /** Copies the supplied mapping in iteration order, retaining the entry arrays. */
    public void setScopes(LinkedHashMap<ConfigScope, ConfigDialogEntry[]> value) {
        scopes = value == null ? null : new LinkedHashMap<>(value);
    }
}
