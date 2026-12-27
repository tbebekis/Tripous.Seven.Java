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
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.util.Arrays;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManagerFactory;

import minicrm.remclient.WebApiClient;
import tripous.Strings;
import tripous.desktop.fx.LoginBoxData;

/** Restricts the development trust store and optional credentials to the local sample service. */
final class DevelopmentLogin {
    static final boolean DEBUG_MODE = true;
    static final String APP_NAME = "Tripous.MiniCrm.Java.RemApp.Development";

    //  ● Construction
    /** Prevents instantiation. */
    private DevelopmentLogin() {
    }

    //  ● Development host
    /** Requires the exact service root before selecting any development settings. */
    private static boolean local(URI address) {
        return URI.create("https://localhost:8443/").equals(address)
                || URI.create("https://127.0.0.1:8443/").equals(address);
    }
    /** Trusts only the certificate generated for the development API on its own client. */
    static void configure(HttpClient.Builder builder, URI address) throws IOException, GeneralSecurityException {
        if (!local(address))
            return;
        var folder = Path.of(System.getProperty("user.home"), ".config", "tripous", "minicrm-java-tls");
        char[] password = Files.readString(folder.resolve("client.pass")).strip().toCharArray();
        try {
            var trust = KeyStore.getInstance(folder.resolve("client.p12").toFile(), password);
            var factory = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
            factory.init(trust);
            var context = SSLContext.getInstance("TLS");
            context.init(null, factory.getTrustManagers(), null);
            builder.sslContext(context);
        } finally {
            Arrays.fill(password, (char) 0);
        }
    }
    /** Attempts one explicit development login before falling back to the normal dialog. */
    static CompletionStage<Boolean> signIn(WebApiClient api, URI address, LoginBoxData login) {
        if (local(address) && "true".equalsIgnoreCase(System.getenv("MINICRM_AUTO_SIGN_IN"))) {
            String name = System.getenv("MINICRM_BOOTSTRAP_USER_NAME");
            String password = System.getenv("MINICRM_BOOTSTRAP_PASSWORD");
            if (!Strings.isBlank(name) && !Strings.isBlank(password)) {
                login.setUserName(Strings.trim(name));
                return api.signInAsync(login.userName(), password);
            }
        }
        return CompletableFuture.completedStage(false);
    }
}
