/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package minierp.lib;

/** Provides the registration hooks shared by Mini ERP descriptor versions. */
public class RegistryVersion {
    //  ● Construction
    /** Creates a registry version with no descriptors. */
    public RegistryVersion() {
    }

    //  ● Registration
    /** Registers data modules. */
    public void registerModules() {
    }
    /** Registers lookup definitions. */
    public void registerLookups() {
    }
    /** Registers custom lookup sources. */
    public void registerLookupSources() {
    }
    /** Registers code provider definitions. */
    public void registerCodeProviders() {
    }
    /** Registers locators. */
    public void registerLocators() {
    }

    //  ● Version
    /** Returns the descriptor version number, or -1 for the base class. */
    public int versionNumber() {
        return -1;
    }
}
