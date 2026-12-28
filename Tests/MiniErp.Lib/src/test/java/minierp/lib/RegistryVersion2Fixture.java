/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package minierp.lib;

import org.junit.jupiter.api.AfterEach;
import tripous.data.DataRegistry;

/** Extends the populated SQLite fixture with version-two descriptors. */
abstract class RegistryVersion2Fixture extends RegistryVersion1Fixture {
    //  ● Fixture
    /** Registers both versions before resolving references. */
    @Override
    void registerDescriptors() {
        super.registerDescriptors();
        registerVersion(new RegistryVersion2());
        AppSettings.registerCommercialSettings();
    }
    /** Releases the settings registered after the modules. */
    @AfterEach
    void releaseSettings() {
        DataRegistry.configProperties().clear();
    }
}
