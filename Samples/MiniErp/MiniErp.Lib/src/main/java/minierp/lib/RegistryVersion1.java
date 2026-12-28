/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package minierp.lib;

/** Defines version 1 of the Mini ERP descriptor registry. */
public class RegistryVersion1 extends RegistryVersion {
    //  ● Construction
    /** Creates the version 1 descriptor registrar. */
    public RegistryVersion1() {
    }

    //  ● Version
    /** Returns the descriptor version number. */
    @Override
    public int versionNumber() {
        return 1;
    }
}
