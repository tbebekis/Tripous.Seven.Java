/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

/** HTTPS session client shared by Mini CRM remote hosts. */
module minicrm.remclient {
    requires transitive java.net.http;
    requires transitive tripous.remoteops;

    exports minicrm.remclient;
    opens minicrm.remclient to tripous, tools.jackson.databind;
}
