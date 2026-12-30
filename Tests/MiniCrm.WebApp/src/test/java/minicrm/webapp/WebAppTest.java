/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package minicrm.webapp;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyStore;
import java.time.Duration;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;
import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManagerFactory;

import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.boot.SpringApplication;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.StandardEnvironment;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises both Mini CRM profiles over HTTPS with isolated certificates. */
class WebAppTest {
    private static final Pattern assets = Pattern.compile("(?:src|href)=\"(/[^\"]+)\"");
    private final String password = UUID.randomUUID().toString();
    @TempDir Path folder;

    //  ● TLS
    /** Generates a temporary server identity and trusts only its public certificate. */
    private SSLContext tls(Path path) throws Exception {
        var keytool = Path.of(System.getProperty("java.home"), "bin", "keytool");
        var builder = new ProcessBuilder(keytool.toString(), "-genkeypair", "-alias", "server", "-keyalg", "RSA",
                "-keysize", "2048", "-dname", "CN=localhost", "-ext", "SAN=ip:127.0.0.1",
                "-keystore", path.toString(), "-storetype", "PKCS12", "-storepass:env", "TEST_PASSWORD");
        builder.environment().put("TEST_PASSWORD", password);
        assertEquals(0, builder.start().waitFor());
        var server = KeyStore.getInstance(path.toFile(), password.toCharArray());
        var trusted = KeyStore.getInstance("PKCS12");
        trusted.load(null, null);
        trusted.setCertificateEntry("server", server.getCertificate("server"));
        var factory = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
        factory.init(trusted);
        var context = SSLContext.getInstance("TLS");
        context.init(null, factory.getTrustManagers(), null);
        return context;
    }
    /** Loads the real profile resources without inheriting machine-specific deployment settings. */
    private SpringApplication host(Path path, boolean development) throws Exception {
        var environment = new StandardEnvironment();
        var sources = environment.getPropertySources();
        sources.remove(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME);
        sources.remove(StandardEnvironment.SYSTEM_PROPERTIES_PROPERTY_SOURCE_NAME);
        sources.addFirst(new MapPropertySource("test", Map.of(
                "spring.config.location", "classpath:/", "user.home", folder.toString(), "server.port", "0")));
        if (development) {
            environment.setActiveProfiles("development");
            Files.writeString(path.resolveSibling("server.properties"), "server.ssl.key-store-password=" + password);
        } else {
            sources.addFirst(new MapPropertySource("deployment", Map.of("server.address", "127.0.0.1",
                    "MINICRM_WEBAPP_TLS_KEYSTORE", path.toUri().toString(), "MINICRM_WEBAPP_TLS_PASSWORD", password)));
        }
        var application = new SpringApplication(Program.class);
        application.setEnvironment(environment);
        return application;
    }

    //  ● Browser requests
    /** Fetches the exact address without following redirects. */
    private static HttpResponse<String> get(HttpClient client, URI uri) throws Exception {
        return client.send(HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(10)).build(),
                HttpResponse.BodyHandlers.ofString());
    }
    /** Checks the precompiled page, application assets, TripousJS bundles and restricted paths. */
    @ParameterizedTest
    @CsvSource({"development,''", "production,/minicrm"})
    void servesPreview(String profile, String contextPath) throws Exception {
        boolean development = profile.equals("development");
        Path directory = development ? Files.createDirectories(folder.resolve(".config/tripous/minicrm-java-tls")) : folder;
        var path = directory.resolve("server.p12");
        var ssl = tls(path);
        try (var app = host(path, development).run("--server.servlet.context-path=" + contextPath);
             var client = HttpClient.newBuilder().sslContext(ssl).build()) {
            var env = app.getEnvironment();
            assertTrue(env.matchesProfiles(profile));
            assertEquals("127.0.0.1", env.getRequiredProperty("server.address"));
            assertTrue(env.getRequiredProperty("gg.jte.use-precompiled-templates", Boolean.class));
            var root = URI.create("https://127.0.0.1:" + env.getRequiredProperty("local.server.port") + contextPath + "/");
            var page = get(client, root);
            assertEquals(200, page.statusCode());
            assertTrue(page.body().contains("<h1>Mini CRM</h1>"));
            assertTrue(page.body().contains("About Mini CRM"));
            var links = assets.matcher(page.body());
            int count = 0;
            while (links.find()) {
                String url = links.group(1);
                assertTrue(url.startsWith(root.getPath()), url);
                var asset = get(client, root.resolve(url));
                assertEquals(200, asset.statusCode(), url);
                assertFalse(asset.body().isBlank(), url);
                count++;
            }
            assertEquals(10, count);
            assertEquals(403, get(client, root.resolve("home.jte")).statusCode());
            assertEquals(403, get(client, root.resolve("login")).statusCode());
            var post = HttpRequest.newBuilder(root.resolve("Ajax/Execute")).timeout(Duration.ofSeconds(10))
                    .POST(HttpRequest.BodyPublishers.noBody()).build();
            assertEquals(403, client.send(post, HttpResponse.BodyHandlers.discarding()).statusCode());
        }
    }
}
