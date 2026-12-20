/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

import java.util.List;
import java.util.Objects;

/** Immutable mapping and editor metadata for one connection property. */
public final class DbConPropDef {
    private final DbConPropType propType;
    private final String nativeKey;
    private final String label;
    private final boolean required;
    private final String defaultValue;
    private final List<String> aliases;
    private final List<String> validValues;

    //  ● Construction
    /** Creates a definition with empty editor hints and no aliases. */
    public DbConPropDef(DbConPropType propType, String nativeKey) {
        this(propType, nativeKey, "", false, "", List.of(), List.of());
    }
    /** Creates a definition with independent immutable copies of both lists. */
    public DbConPropDef(DbConPropType propType, String nativeKey, String label, boolean required,
                        String defaultValue, List<String> aliases, List<String> validValues) {
        this.propType = Objects.requireNonNull(propType, "propType");
        this.nativeKey = nativeKey;
        this.label = Objects.requireNonNull(label, "label");
        this.required = required;
        this.defaultValue = Objects.requireNonNull(defaultValue, "defaultValue");
        this.aliases = List.copyOf(aliases);
        this.validValues = List.copyOf(validValues);
    }

    //  ● Properties
    /** Returns the logical type whose name is the standard Tripous key. */
    public DbConPropType propType() {
        return propType;
    }
    /** Returns the direct driver key, or null for a component of a composite value. */
    public String nativeKey() {
        return nativeKey;
    }
    /** Returns the editor label. */
    public String label() {
        return label;
    }
    /** Indicates whether the editor requires a value. */
    public boolean isRequired() {
        return required;
    }
    /** Returns the suggested value for a new connection. */
    public String defaultValue() {
        return defaultValue;
    }
    /** Returns the additional accepted spellings in declaration order. */
    public List<String> aliases() {
        return aliases;
    }
    /** Returns the choices offered by the editor. */
    public List<String> validValues() {
        return validValues;
    }
}
