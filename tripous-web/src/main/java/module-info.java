/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

/** Spring MVC support for Tripous browser applications. */
module tripous.web {
    requires transitive tripous.remoteops;
    requires static spring.context;
    requires static spring.web;
    requires static spring.webmvc;
    requires static gg.jte.runtime;

    exports tripous.web;
    exports tripous.webdesk;
}
