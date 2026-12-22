/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

import java.util.LinkedHashMap;
import java.util.Map;

/** Carries edited setting values for one configuration scope. */
public final class ConfigDialogChanges {
    private ConfigScope scope;
    private Map<String, String> values;

    //  ● Construction
    /** Creates an empty change packet for JSON input. */
    public ConfigDialogChanges() {
    }
    /** Associates the edited values with their target scope. */
    public ConfigDialogChanges(ConfigScope scope, Map<String, String> values) {
        this.scope = scope;
        setValues(values);
    }

    //  ● Properties
    /** Returns the target scope. */
    public ConfigScope scope() {
        return scope;
    }
    /** Sets the target scope. */
    public void setScope(ConfigScope scope) {
        this.scope = scope;
    }
    /** Returns the edited values keyed by setting name. */
    public Map<String, String> values() {
        return values;
    }
    /** Copies the changes in submission order, preserving a missing values map. */
    public void setValues(Map<String, String> values) {
        this.values = values == null ? null : new LinkedHashMap<>(values);
    }
}
