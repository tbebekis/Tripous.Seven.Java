/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

/** General-purpose classes for Tripous. */
// The qualified export targets a downstream module compiled after core.
@SuppressWarnings("module")
module tripous {
    requires tools.jackson.databind;
    exports tripous;
    exports tripous.internal to tripous.data;
}
