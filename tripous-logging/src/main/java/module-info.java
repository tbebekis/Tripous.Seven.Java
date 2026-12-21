/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

/** Application logging independent of database and user interface libraries. */
module tripous.logging {
    requires transitive tripous;
    exports tripous.logging;
}
