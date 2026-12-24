/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.desktop.fx;

import tripous.data.DataRegistry;
import tripous.data.LocatorDef;
import tripous.data.LookupDef;
import tripous.data.ModuleDef;

/** Reads the live application registries used by local desktop forms. */
final class StaticRegistryItemFinder implements IRegistryItemFinder {
    static final StaticRegistryItemFinder INSTANCE = new StaticRegistryItemFinder();

    //  ● Construction
    /** Shares one stateless finder across local contexts. */
    private StaticRegistryItemFinder() {
    }

    //  ● Definitions
    /** Searches the registered desktop forms. */
    @Override
    public FormDef findForm(String name) {
        return DesktopRegistry.forms().find(name);
    }
    /** Searches the registered modules. */
    @Override
    public ModuleDef findModule(String name) {
        return DataRegistry.modules().find(name);
    }
    /** Searches the registered lookups. */
    @Override
    public LookupDef findLookup(String name) {
        return DataRegistry.lookups().find(name);
    }
    /** Searches the registered locators. */
    @Override
    public LocatorDef findLocator(String name) {
        return DataRegistry.locators().find(name);
    }
}
