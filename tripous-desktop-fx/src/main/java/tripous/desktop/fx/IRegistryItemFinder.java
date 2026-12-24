/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.desktop.fx;

import tripous.data.LocatorDef;
import tripous.data.LookupDef;
import tripous.data.ModuleDef;

/** Resolves desktop definitions by case-insensitive name for one form opening. */
public interface IRegistryItemFinder {
    /** Returns the named form or null if absent. */
    FormDef findForm(String name);
    /** Returns the named module or null if absent. */
    ModuleDef findModule(String name);
    /** Returns the named lookup or null if absent. */
    LookupDef findLookup(String name);
    /** Returns the named locator or null if absent. */
    LocatorDef findLocator(String name);
}
