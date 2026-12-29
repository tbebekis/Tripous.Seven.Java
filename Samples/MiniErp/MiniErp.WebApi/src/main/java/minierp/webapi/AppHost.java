/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package minierp.webapi;

import java.io.IOException;
import java.sql.SQLException;
import java.util.List;

import jakarta.servlet.Filter;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import minierp.lib.AppSettings;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.annotation.Bean;
import org.springframework.context.event.EventListener;
import org.springframework.core.env.Environment;
import tripous.StartupInfo;
import tripous.StartupStep;
import tripous.SysConfig;
import tripous.UserContext;
import tripous.data.AppUserAccounts;
import tripous.logging.FileLogListener;
import tripous.logging.Logger;
import tripous.remoteops.RemOp;
import tripous.samples.web.WebApiSetup;

/** Configures the Mini ERP HTTPS host and owns its Tripous log listener. */
@SpringBootApplication(proxyBeanMethods = false)
public final class AppHost implements AutoCloseable {
    static final String NAME = "MiniErp.WebApi";
    private final FileLogListener listener;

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
