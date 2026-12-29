/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package minierp.remapp.apphost;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.security.GeneralSecurityException;

/** Uses the standard JDK trust settings. */
final class DevelopmentConnection {
    static final boolean DEBUG_MODE = false;
    static final String APP_NAME = "Tripous.MiniErp.Java.RemApp";

    //  ● Construction
    /** Prevents instantiation. */
    private DevelopmentConnection() {
    }

    //  ● Production host
    /** Keeps the default certificate and hostname checks. */
    static void configure(HttpClient.Builder builder, URI address) throws IOException, GeneralSecurityException {
    }
}
