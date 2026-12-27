/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

/** Shared Mini CRM services for desktop and web applications. */
module minicrm.lib {
    requires transitive tripous.data;
    requires samples.shared;
    exports minicrm.lib;
}
