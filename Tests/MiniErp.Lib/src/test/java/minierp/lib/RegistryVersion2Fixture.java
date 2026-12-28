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
    /** Uses the same complete registry as the application hosts. */
    @Override
    void registerDescriptors() {
        Registry.registerDescriptors();
    }
    /** Releases the invoice views and commercial settings. */
    @AfterEach
    void releaseSettings() {
        DataRegistry.selectViews().clear();
        DataRegistry.configProperties().clear();
    }
}
