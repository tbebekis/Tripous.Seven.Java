/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package minierp.webapi;

import java.math.BigDecimal;
import java.nio.file.Path;
import java.security.KeyStore;
import java.time.LocalDate;
import java.util.Map;
import java.util.UUID;
import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManagerFactory;

import minierp.lib.TradeDataModule;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.SpringApplication;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.StandardEnvironment;

import tripous.UserContext;
import tripous.data.AppUserAccounts;
import tripous.data.DataRegistry;
import tripous.data.Db;
import tripous.data.DbConfig;
import tripous.data.SqlStore;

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
                "spring.config.location", folder.toUri().toString(),
                "server.address", "127.0.0.1", "server.port", "0", "server.ssl.enabled", "true",
                "server.ssl.key-store", path.toUri().toString(), "server.ssl.key-store-type", "PKCS12",
                "server.ssl.key-store-password", storePassword, "server.forward-headers-strategy", "none")));
        var app = new SpringApplication(AppHost.class);
        app.setEnvironment(environment);
        return app;
    }
    /** Posts one EUR invoice using the normal document lifecycle. */
    protected void postInvoice(SqlStore store) throws Exception {
        var connection = Db.getDefaultConnectionInfo();
        String id = store.stringResult("select Id from " + DbConfig.sysAppUserTableName() + " where UserName='tester'");
        var user = new AppUserAccounts(connection).findActiveProfile(id);
        var context = new UserContext(user, store.stringResult("select CompanyId from Warehouse where Code='WH-000001'"));
        try (var module = (TradeDataModule) DataRegistry.modules().get("SalesInvoice").create(context)) {
            module.insert();
            var row = module.currentRow();
            row.set("PersonId", store.stringResult("select Id from Person where Code='CUST-ACME'"));
            row.set("TradeDate", LocalDate.of(2026, 4, 1));
            row.set("CurrencyId", store.stringResult("select Id from Currency where Code='EUR'"));
            var line = module.getTable("TradeLine").addNewRow();
            line.set("ProductId", store.stringResult("select Id from Product where Code='000003'"));
            line.set("Quantity", BigDecimal.TWO);
            line.set("UnitPrice", new BigDecimal("777"));
            module.commit(true);
            module.post();
        }
    }
}
