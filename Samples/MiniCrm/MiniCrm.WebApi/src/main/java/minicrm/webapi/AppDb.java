/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package minicrm.webapi;

import java.io.IOException;
import java.net.InetAddress;
import java.nio.file.Path;
import java.sql.SQLException;

import jakarta.servlet.http.HttpServletRequest;
import minicrm.lib.AppDbBase;
import minicrm.lib.Registry;
import org.springframework.core.env.Environment;
import tripous.StartupInfo;
import tripous.StartupStep;
import tripous.Sys;
import tripous.data.AppUserAccounts;
import tripous.data.DbConfig;
import tripous.data.DbConnectionInfo;
import tripous.data.DbServerType;

/** Prepares the Web API database and controls local development setup. */
final class AppDb extends AppDbBase {
    private final Environment configuration;
    private final boolean development;
    private final Path connectionFile = Sys.getAppFilePath("mini-crm.db3.connections.json");
    private final Path suggestedPath = Sys.getAppFilePath("mini-crm.db3");

    //  ● Construction
    /** Reads host settings without retaining a separate copy of the bootstrap credentials. */
    AppDb(Environment configuration) {
        super(configuration.getProperty("minicrm.load-sample-data", Boolean.class, false));
        this.configuration = configuration;
        development = configuration.matchesProfiles("development");
    }

    //  ● Connections
    /** Describes the local SQLite suggestion without creating a database. */
    private DbConnectionInfo createSqliteConnection() {
        var info = new DbConnectionInfo();
        info.setName(DbConfig.defaultConnectionName());
        info.setDbServerType(DbServerType.Sqlite);
        info.setConnectionString(info.getConnectionStringAdapter()
                .createConnectionString(null, suggestedPath.toString(), null, null));
        return info;
    }
    /** Prefers explicit configuration and only considers saved settings in development. */
    void initialize() throws IOException, SQLException {
        String value = configuration.getProperty("minicrm.connection-string");
        DbConnectionInfo info;
        if (value != null && !value.isBlank()) {
            info = new DbConnectionInfo();
            info.setName(DbConfig.defaultConnectionName());
            info.setDbServerType(configuration.getProperty("minicrm.db-server-type", DbServerType.class, DbServerType.Sqlite));
            info.setConnectionString(value);
        } else if (development) {
            info = loadSavedConnection(connectionFile, createSqliteConnection(), null);
        } else {
            throw new IllegalStateException("Configure minicrm.connection-string before starting Mini CRM in production.");
        }
        initializeConnection(info, development ? connectionFile : null, development);
    }
    /** Production has no interactive setup, so an empty account table requires an initial God account. */
    @Override
    protected void onPrepared(AppUserAccounts accounts) throws SQLException {
        if (!development && !accounts.hasUsers()) {
            String name = configuration.getProperty("minicrm.bootstrap.user-name", "");
            String fullName = configuration.getProperty("minicrm.bootstrap.full-name", "");
            String password = configuration.getProperty("minicrm.bootstrap.password", "");
            if (name.isBlank() || fullName.isBlank() || password.isBlank()) {
                throw new IllegalStateException("No Mini CRM accounts exist. Configure minicrm.bootstrap.user-name, "
                        + "minicrm.bootstrap.full-name and minicrm.bootstrap.password for the first administrator.");
            }
            accounts.createFirstAdministrator(name, fullName, password);
        }
        Registry.registerDescriptors();
    }

    //  ● Local setup
    /** Checks the transport and numeric peer address without resolving names or trusting forwarded headers. */
    boolean canRunSetup(HttpServletRequest request) {
        if (!development || !request.isSecure()) {
            return false;
        }
        String peer = request.getRemoteAddr();
        try {
            return peer != null && InetAddress.ofLiteral(peer).isLoopbackAddress();
        } catch (IllegalArgumentException invalidAddress) {
            return false;
        }
    }
    /** Advertises only the actions available to this client at the current startup step. */
    StartupInfo getSetupInfo(StartupInfo info, HttpServletRequest request) {
        boolean allowed = canRunSetup(request);
        boolean setup = allowed && info.step() == StartupStep.RequiresConnectionSetup;
        return info.withCanSetUpDatabase(setup)
                .withCanCreateFirstAccount(allowed && info.step() == StartupStep.RequiresFirstRun)
                .withDefaultDatabasePath(setup && getConfiguredConnection() == null ? suggestedPath.toString() : null);
    }
}
