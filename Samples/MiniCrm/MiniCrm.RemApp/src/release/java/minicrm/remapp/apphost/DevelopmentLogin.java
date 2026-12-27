/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package minicrm.remapp.apphost;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.security.GeneralSecurityException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;

import minicrm.remclient.WebApiClient;
import tripous.desktop.fx.LoginBoxData;

/** Uses the standard JDK trust settings and interactive authentication. */
final class DevelopmentLogin {
    static final boolean DEBUG_MODE = false;
    static final String APP_NAME = "Tripous.MiniCrm.Java.RemApp";

    //  ● Construction
    /** Prevents instantiation. */
    private DevelopmentLogin() {
    }

    //  ● Production host
    /** Keeps the default certificate and hostname checks. */
    static void configure(HttpClient.Builder builder, URI address) throws IOException, GeneralSecurityException {
    }
    /** Always proceeds to interactive sign-in. */
    static CompletionStage<Boolean> signIn(WebApiClient api, URI address, LoginBoxData login) {
        return CompletableFuture.completedStage(false);
    }
}
