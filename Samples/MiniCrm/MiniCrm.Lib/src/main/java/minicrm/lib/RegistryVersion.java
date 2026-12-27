/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package minicrm.lib;

/** Provides the registration hooks shared by descriptor versions. */
public class RegistryVersion {
    //  ● Registration
    /** Registers lookup sources used by this version. */
    public void registerLookupSources() {
    }
    /** Registers locators used by this version. */
    public void registerLocators() {
    }
    /** Registers data modules. */
    public void registerModules() {
    }
    /** Registers lookup definitions. */
    public void registerLookups() {
    }
    /** Registers number series providers. */
    public void registerCodeProviders() {
    }
    /** Registers application settings. */
    public void registerConfigProperties() {
    }
    /** Returns the descriptor version. */
    public int versionNumber() {
        return -1;
    }
}
