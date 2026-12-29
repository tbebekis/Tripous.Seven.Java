/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package minierp.webapi;

import java.io.IOException;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.sql.SQLException;
import java.util.Arrays;
import java.util.List;

import jakarta.servlet.Filter;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import minierp.lib.AppSettings;
import minierp.webapi.remoteoperations.*;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.event.EventListener;
import org.springframework.core.env.Environment;
import org.springframework.scheduling.annotation.EnableScheduling;
import tripous.StartupInfo;
import tripous.StartupStep;
import tripous.Strings;
import tripous.SysConfig;
import tripous.UserContext;
import tripous.data.AppUserAccounts;
import tripous.logging.FileLogListener;
import tripous.logging.Logger;
import tripous.remoteops.RemOp;
import tripous.remoteops.RemoteOperations;
import tripous.samples.web.ApiSessions;
import tripous.samples.web.DatabaseKeyRepository;
import tripous.samples.web.DataProtectionProvider;
import tripous.samples.web.WebApiSetup;

/** Configures the Mini ERP HTTPS host and owns its Tripous log listener. */
@EnableScheduling
@SpringBootApplication(proxyBeanMethods = false)
public final class AppHost implements AutoCloseable {
    static final String NAME = "MiniErp.WebApi";
    private static boolean registered;
    private final FileLogListener listener;

    //  ● Remote operations
    /** Registers the application handlers once per process alongside the built-in operations. */
    private static synchronized void registerOperations() {
        if (registered)
            return;
        ReadModelOperation.register();
        RemoteOperations.register(DocumentCalculateOperation.class);
        RemoteOperations.register(DocumentPostOperation.class);
        RemoteOperations.register(DocumentTransformOperation.class);
        RemoteOperations.register(GetConnectionInfoOperation.class);
        RemoteOperations.register(ToggleLogSqlOperation.class);
        RemoteOperations.register(ChangePasswordOperation.class);
        RemoteOperations.register(ResetPasswordOperation.class);
        RemoteOperations.register(CreateUserOperation.class);
        RemoteOperations.register(LoadSettingsOperation.class);
        RemoteOperations.register(SaveSettingsOperation.class);
        RemoteOperations.register(GetDesktopRegistryOperation.class);
        RemoteOperations.register(GetStringResourcesOperation.class);
        RemoteOperations.register(LoadResourceTranslationsOperation.class);
        RemoteOperations.register(SaveResourceTranslationOperation.class);
        RemoteOperations.register(DeleteResourceTranslationOperation.class);
        registered = true;
    }

    //  ● Browser
    /** Uses native launchers because Spring Boot normally runs with headless AWT. */
    static List<String> browserCommand(String system, String address) {
        if (system.startsWith("Windows"))
            return List.of("rundll32.exe", "url.dll,FileProtocolHandler", address);
        if (system.equals("Mac OS X"))
            return List.of("open", address);
        return List.of("xdg-open", address);
    }
    /** Opens the local home page without waiting for the browser to exit. */
    private static void openBrowser(Environment environment) {
        String warning = "Could not open the Mini ERP home page in the default browser.";
        try {
            int port = environment.getRequiredProperty("local.server.port", Integer.class);
            String address = "https://localhost:" + port + "/";
            var command = browserCommand(System.getProperty("os.name"), address);
            var launcher = new ProcessBuilder(command)
                    .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                    .redirectError(ProcessBuilder.Redirect.DISCARD).start();
            launcher.onExit().thenAccept(process -> {
                if (process.exitValue() != 0)
                    Logger.warn(NAME, "Browser", warning + " Open " + address);
            });
        } catch (IOException | RuntimeException failure) {
            Logger.warn(NAME, "Browser", warning);
        }
    }

    //  ● Construction
    /** Keeps development settings separate and refuses an unencrypted server. */
    AppHost(Environment environment) throws IOException {
        boolean development = environment.matchesProfiles("development");
        if (development && environment.matchesProfiles("production")) {
            throw new IllegalStateException("Select either development or production.");
        }
        if (!environment.getProperty("server.ssl.enabled", Boolean.class, false)) {
            throw new IllegalStateException("Mini ERP requires HTTPS.");
        }
        SysConfig.setAppName("Tripous.MiniErp.Java.WebApi" + (development ? ".Development" : ""));
        SysConfig.setDebugMode(development);
        Logger.initialize();
        RemOp.initialize();
        registerOperations();
        AppSettings.registerDesktopPreferences();
        listener = new FileLogListener(null, NAME + ".log");
    }

    //  ● Database
    /** Prepares configured services before the server starts accepting requests. */
    @Bean
    AppDb database(Environment environment) throws IOException, SQLException {
        var database = new AppDb(environment);
        database.initialize();
        return database;
    }
    /** Loads the optional certificate and preloads keys only when the database is ready. */
    @Bean
    static DataProtectionProvider dataProtection(AppDb database, Environment environment)
            throws IOException, GeneralSecurityException {
        String path = environment.getProperty("minierp.key-certificate-path");
        char[] password = environment.getProperty("minierp.key-certificate-password", "").toCharArray();
        try {
            DatabaseKeyRepository repository;
            if (Strings.isBlank(path)) {
                if (password.length != 0)
                    throw new IllegalStateException("Missing data protection certificate path.");
                repository = new DatabaseKeyRepository(database::getReadyConnection);
            } else {
                repository = new DatabaseKeyRepository(database::getReadyConnection, Path.of(path), password);
            }
            var provider = new DataProtectionProvider(NAME, repository);
            if (database.getReadyConnection() != null) {
                try {
                    provider.preload();
                } catch (IllegalStateException failure) {
                    Logger.warn(NAME, "KeyRingPreload", "Could not preload data protection keys. The first use will retry.");
                }
            }
            return provider;
        } finally {
            Arrays.fill(password, (char) 0);
        }
    }
    /** Resolves the session store only after installation has supplied a ready connection. */
    @Bean
    @Lazy
    static ApiSessions apiSessions(AppDb database, DataProtectionProvider protection) {
        var connection = database.getReadyConnection();
        if (connection == null)
            throw new IllegalStateException("The Mini ERP database is not ready.");
        return new ApiSessions(connection, protection, "MiniErp");
    }
    /** Resolves the next step and only queries login cultures when sign-in is required. */
    static StartupInfo getStartupInfo(AppUserAccounts accounts, UserContext context) throws SQLException {
        var info = StartupInfo.resolve(accounts == null, accounts == null ? null : accounts.hasUsers(), context != null);
        return info.step() == StartupStep.RequiresLogin ? info.withSupportedCultures(AppDb.loadLoginCultures()) : info;
    }

    //  ● HTTP
    /** Shares the current installation state between the home page and the API filter. */
    @Bean
    WebApiSetup webApiSetup(AppDb database) {
        return new WebApiSetup(database::getAccounts);
    }
    /** Rejects insecure requests and prevents caching of API responses. */
    @Bean
    Filter httpsFilter(WebApiSetup setup) {
        return (request, response, chain) -> {
            var http = (HttpServletResponse) response;
            http.setHeader("Cache-Control", "no-store");
            if (!request.isSecure()) {
                http.setStatus(HttpServletResponse.SC_BAD_REQUEST);
                return;
            }
            String path = ((HttpServletRequest) request).getServletPath();
            try {
                if (setup.isBlocked(path)) {
                    http.setStatus(HttpServletResponse.SC_SERVICE_UNAVAILABLE);
                    return;
                }
            } catch (SQLException failure) {
                throw new ServletException("Could not check the Mini ERP installation.", failure);
            }
            chain.doFilter(request, response);
        };
    }

    //  ● Lifetime
    /** Opens the optional home page once the HTTPS server is ready. */
    @EventListener(ApplicationReadyEvent.class)
    void ready(ApplicationReadyEvent event) {
        Logger.info(NAME, "Startup", "The HTTPS service is ready.");
        var environment = event.getApplicationContext().getEnvironment();
        if (environment.getProperty("minierp.open-browser", Boolean.class, false))
            openBrowser(environment);
        Logger.flush();
    }
    /** Drains pending log entries before detaching the file destination. */
    @Override
    public void close() {
        try {
            Logger.info(NAME, "Shutdown", "The HTTPS service is stopping.");
            Logger.flush();
        } finally {
            listener.unregister();
        }
    }
    /** Builds the host and leaves its lifetime to Spring. */
    public static void run(String[] args) {
        SpringApplication.run(AppHost.class, args);
    }
}
