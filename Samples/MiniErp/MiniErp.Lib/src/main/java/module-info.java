/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

/** Mini ERP data and business services. */
module minierp.lib {
    requires transitive tripous.data;
    requires transitive minierp.common;
    requires transitive samples.shared;
    exports minierp.lib;
}
