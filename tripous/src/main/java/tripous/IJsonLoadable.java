/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous;

/** Receives one notification after successful loading as the JSON root. */
public interface IJsonLoadable {
    /** Restores references or validates the loaded object. */
    void jsonLoaded();
}
