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

/** Describes a setting, its displayed value and any lookup choices. */
public final class ConfigDialogEntry {
    private ConfigPropertyDef definition;
    private String value;
    private Map<String, String> choices;

    //  ● Construction
    /** Creates an empty entry for JSON input. */
    public ConfigDialogEntry() {
    }
    /** Creates an entry with optional choices keyed by their stored string values. */
    public ConfigDialogEntry(ConfigPropertyDef definition, String value, Map<String, String> choices) {
        this.definition = definition;
        this.value = value;
        setChoices(choices);
    }

    //  ● Properties
    /** Returns the setting descriptor. */
    public ConfigPropertyDef definition() {
        return definition;
    }
    /** Sets the setting descriptor. */
    public void setDefinition(ConfigPropertyDef definition) {
        this.definition = definition;
    }
    /** Returns the value displayed in the editor. */
    public String value() {
        return value;
    }
    /** Sets the displayed value without converting it. */
    public void setValue(String value) {
        this.value = value;
    }
    /** Returns the lookup labels, or null when no choices were supplied. */
    public Map<String, String> choices() {
        return choices;
    }
    /** Copies the lookup labels in display order, preserving null. */
    public void setChoices(Map<String, String> choices) {
        this.choices = choices == null ? null : new LinkedHashMap<>(choices);
    }
}
