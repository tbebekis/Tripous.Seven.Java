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
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.util.Arrays;
import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManagerFactory;

/** Restricts the development trust store to the local sample service. */
final class DevelopmentConnection {
    static final boolean DEBUG_MODE = true;
    static final String APP_NAME = "Tripous.MiniErp.Java.RemApp.Development";

    //  ● Development host
    /** Requires the exact service root before selecting any development settings. */
    private static boolean local(URI address) {
        return URI.create("https://localhost:8543/").equals(address)
                || URI.create("https://127.0.0.1:8543/").equals(address);
    }

    //  ● Construction
    /** Prevents instantiation. */
    private DevelopmentConnection() {
    }

    //  ● Transport
    /** Trusts only the certificate generated for the development API on its own client. */
    static void configure(HttpClient.Builder builder, URI address) throws IOException, GeneralSecurityException {
        if (!local(address))
            return;
        var folder = Path.of(System.getProperty("user.home"), ".config", "tripous", "minierp-java-tls");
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
}
