/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

/** Optional database delivery for the Tripous logger. */
module tripous.data.logging {
    requires tripous.data;
    requires transitive tripous.logging;
    requires transitive java.sql;
    exports tripous.data.logging;
}
