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
    private static final DefList<CodeProviderDef> codeProviders = new DefList<>(CodeProviderDef.class);
    private static final DefList<LookupDef> lookups = new DefList<>(LookupDef.class);
    private static final DefList<LocatorDef> locators = new DefList<>(LocatorDef.class);

    //  ● Private methods
    /** Requires an explicit registration name before applying descriptor defaults. */
    private static void checkName(String name, String kind) {
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("A " + kind + " name is required.");
        }
    }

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
        checkName(name, "configuration property");
        var definition = new ConfigPropertyDef();
        definition.setName(name);
        configProperties.add(definition);
        return definition;
    }

    //  ● Code providers
    /** Returns the live collection of named business code providers. */
    public static DefList<CodeProviderDef> codeProviders() {
        return codeProviders;
    }
    /** Registers a new provider and rejects duplicate names regardless of case. */
    public static CodeProviderDef addCodeProvider(String name) {
        checkName(name, "code provider");
        var definition = new CodeProviderDef();
        definition.setName(name);
        codeProviders.add(definition);
        return definition;
    }
    /** Returns the existing provider unchanged or registers a new one. */
    public static CodeProviderDef addOrUpdateCodeProvider(String name) {
        checkName(name, "code provider");
        return codeProviders.findOrAdd(name);
    }

    //  ● Lookups
    /** Returns the live collection of lookup definitions. */
    public static DefList<LookupDef> lookups() {
        return lookups;
    }
    /** Registers a new lookup for configuration by the caller. Duplicate names are rejected. */
    public static LookupDef addLookup(String name) {
        checkName(name, "lookup");
        var definition = new LookupDef();
        definition.setName(name);
        lookups.add(definition);
        return definition;
    }
    /** Returns the existing lookup unchanged or registers a new one. */
    public static LookupDef addOrUpdateLookup(String name) {
        checkName(name, "lookup");
        return lookups.findOrAdd(name);
    }

    //  ● Locators
    /** Returns the live collection of locator definitions. */
    public static DefList<LocatorDef> locators() {
        return locators;
    }
    /** Registers a new locator for configuration by the caller. Duplicate names are rejected. */
    public static LocatorDef addLocator(String name) {
        checkName(name, "locator");
        var definition = new LocatorDef();
        definition.setName(name);
        locators.add(definition);
        return definition;
    }
    /** Returns the existing locator unchanged or registers a new one. */
    public static LocatorDef addOrUpdateLocator(String name) {
        checkName(name, "locator");
        return locators.findOrAdd(name);
    }
}
