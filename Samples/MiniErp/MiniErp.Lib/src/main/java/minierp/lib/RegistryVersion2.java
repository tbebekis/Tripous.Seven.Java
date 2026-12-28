/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package minierp.lib;

/** Defines version 2 of the Mini ERP descriptor registry. */
public class RegistryVersion2 extends RegistryVersion {
    //  ● Construction
    /** Creates the version 2 descriptor registrar. */
    public RegistryVersion2() {
    }

    //  ● Version
    /** Returns the descriptor version number. */
    @Override
    public int versionNumber() {
        return 2;
    }
}
