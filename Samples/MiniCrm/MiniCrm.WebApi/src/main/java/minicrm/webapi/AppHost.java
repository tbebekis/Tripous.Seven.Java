/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package minicrm.webapi;

import java.io.IOException;
import java.sql.SQLException;

import jakarta.servlet.Filter;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import minicrm.lib.AppSettings;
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

/** Configures the Mini CRM HTTPS host and owns its Tripous log listener. */
@SpringBootApplication(proxyBeanMethods = false)
public final class AppHost implements AutoCloseable {
    private static final String NAME = "MiniCrm.WebApi";
    private final FileLogListener listener;

    //  ● Construction
    /** Keeps development settings separate and refuses an unencrypted server. */
    AppHost(Environment environment) throws IOException {
        boolean development = environment.matchesProfiles("development");
        if (development && environment.matchesProfiles("production")) {
            throw new IllegalStateException("Select either development or production.");
        }
        if (!environment.getProperty("server.ssl.enabled", Boolean.class, false)) {
            throw new IllegalStateException("Mini CRM requires HTTPS.");
        }
        SysConfig.setAppName("Tripous.MiniCrm.Java.WebApi" + (development ? ".Development" : ""));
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
                throw new ServletException("Could not check the Mini CRM installation.", failure);
            }
            chain.doFilter(request, response);
        };
    }

    //  ● Lifetime
    /** Records readiness only after the web server starts. */
    @EventListener(ApplicationReadyEvent.class)
    void ready() {
        Logger.info(NAME, "Startup", "The HTTPS service is ready.");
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
