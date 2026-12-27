/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyStore;
import java.time.Duration;
import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManagerFactory;

/** Standalone check for a running local API using only the development client's truststore. */
public final class HttpsTest {
    //  ● Requests
    /** Verifies the HTTP status and cache policy on each public route. */
    private static String get(HttpClient client, URI uri, int expected) throws Exception {
        var request = HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(10)).build();
        var result = client.send(request, HttpResponse.BodyHandlers.ofString());
        if (result.statusCode() != expected || !"no-store".equals(result.headers().firstValue("Cache-Control").orElse(""))) {
            throw new AssertionError("Unexpected status or caching policy at " + uri);
        }
        return result.body();
    }

    //  ● Test
    /** Reads the public certificate from the truststore and keeps hostname verification enabled. */
    public static void main(String[] args) throws Exception {
        Path folder = Path.of(System.getProperty("user.home"), ".config", "tripous", "minicrm-java-tls");
        var store = KeyStore.getInstance(folder.resolve("client.p12").toFile(),
                Files.readString(folder.resolve("client.pass")).strip().toCharArray());
        if (!store.isCertificateEntry("localhost") || store.size() != 1) {
            throw new AssertionError("Expected one trusted localhost certificate.");
        }
        var factory = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
        factory.init(store);
        var tls = SSLContext.getInstance("TLS");
        tls.init(null, factory.getTrustManagers(), null);
        int port = args.length == 0 ? 8443 : Integer.parseInt(args[0]);
        URI home = URI.create("https://localhost:" + port + "/");
        try (var client = HttpClient.newBuilder().sslContext(tls).connectTimeout(Duration.ofSeconds(5)).build()) {
            String html = get(client, home, 200);
            if (!html.contains("Mini CRM Web API") || !html.contains(home.toString())) {
                throw new AssertionError("Missing API title or address.");
            }
            String startup = get(client, home.resolve("/api/startup"), 200);
            if (!startup.contains("\"Step\"")) {
                throw new AssertionError("Missing startup step.");
            }
            if (!get(client, home.resolve("/health/ready"), 204).isEmpty()) {
                throw new AssertionError("The readiness response must be empty.");
            }
        }
        System.out.println("Mini CRM HTTPS checks passed.");
    }
}
