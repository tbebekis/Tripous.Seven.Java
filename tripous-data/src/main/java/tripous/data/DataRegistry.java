/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

import tripous.DefList;

/** Application-wide registry of declarative data definitions. */
public final class DataRegistry {
    private static final DefList<ConfigPropertyDef> configProperties = new DefList<>(ConfigPropertyDef.class);

    //  ● Construction
    /** Prevents construction of this utility class. */
    private DataRegistry() {
    }

    //  ● Configuration
    /** Returns the live collection of configuration property definitions. */
    public static DefList<ConfigPropertyDef> configProperties() {
        return configProperties;
    }
    /** Registers and returns a new property with its default metadata. */
    public static ConfigPropertyDef addConfigProperty(String name) {
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("A configuration property name is required.");
        }
        var definition = new ConfigPropertyDef();
        definition.setName(name);
        configProperties.add(definition);
        return definition;
    }
}
