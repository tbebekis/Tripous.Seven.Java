/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package minierp.lib;

/** Selects development-only settings at build time. */
final class DevelopmentSettings {
    static final boolean enabled = false;

    //  ● Construction
    /** Prevents instantiation. */
    private DevelopmentSettings() {
    }
}
