/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

/** Data tables, views, connection settings and JDBC access. */
module tripous.data {
    requires transitive tripous;
    requires transitive java.sql;
    exports tripous.data;
}
