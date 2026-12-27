/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package passwordmanager.data;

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
    /** Registers desktop forms. */
    public void registerForms() {
    }
    /** Registers application settings. */
    public void registerConfigProperties() {
    }
    /** Returns the descriptor version. */
    public int versionNumber() {
        return -1;
    }
}
