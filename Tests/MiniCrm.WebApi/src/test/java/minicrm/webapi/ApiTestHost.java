/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package minicrm.webapi;

import java.nio.file.Path;
import java.security.KeyStore;
import java.util.Map;
import java.util.UUID;
import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManagerFactory;

import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.SpringApplication;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.StandardEnvironment;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Provides isolated TLS and Spring settings for the API and client integration tests. */
public abstract class ApiTestHost {
    @TempDir protected Path folder;
    private final String storePassword = UUID.randomUUID().toString();
    private final Path keytool = Path.of(System.getProperty("java.home"), "bin", "keytool");

    //  ● Fixture
    /** Generates a temporary server certificate and trusts only its public certificate. */
    protected SSLContext tls(Path path) throws Exception {
        var builder = new ProcessBuilder(keytool.toString(), "-genkeypair", "-alias", "server", "-keyalg", "RSA",
                "-keysize", "2048", "-dname", "CN=localhost", "-ext", "SAN=ip:127.0.0.1",
                "-keystore", path.toString(), "-storetype", "PKCS12", "-storepass:env", "TEST_PASSWORD");
        builder.environment().put("TEST_PASSWORD", storePassword);
        assertEquals(0, builder.start().waitFor());
        var server = KeyStore.getInstance(path.toFile(), storePassword.toCharArray());
        var trusted = KeyStore.getInstance("PKCS12");
        trusted.load(null, null);
        trusted.setCertificateEntry("server", server.getCertificate("server"));
        var factory = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
        factory.init(trusted);
        var context = SSLContext.getInstance("TLS");
        context.init(null, factory.getTrustManagers(), null);
        return context;
    }
    /** Excludes deployment settings and binds to an ephemeral loopback port. */
    protected SpringApplication host(Path path) {
        var environment = new StandardEnvironment();
        var sources = environment.getPropertySources();
        sources.remove(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME);
        sources.remove(StandardEnvironment.SYSTEM_PROPERTIES_PROPERTY_SOURCE_NAME);
        sources.addFirst(new MapPropertySource("test", Map.of(
                "spring.config.location", folder.toUri().toString(), "minicrm.load-sample-data", "true",
                "server.address", "127.0.0.1", "server.port", "0", "server.ssl.enabled", "true",
                "server.ssl.key-store", path.toUri().toString(), "server.ssl.key-store-type", "PKCS12",
                "server.ssl.key-store-password", storePassword, "server.forward-headers-strategy", "none")));
        var app = new SpringApplication(AppHost.class);
        app.setEnvironment(environment);
        return app;
    }
}
