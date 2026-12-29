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
import java.sql.SQLException;

import jakarta.servlet.http.HttpServletRequest;
import minierp.lib.AppDbBase;
import minierp.lib.Registry;
import org.springframework.core.env.Environment;
import tripous.StartupInfo;
import tripous.StartupStep;
import tripous.Strings;
import tripous.Sys;
import tripous.data.DbConfig;
import tripous.data.DbConnectionInfo;
import tripous.data.DbServerType;
import tripous.samples.FirstAccountCreator;
import tripous.samples.web.FirstAccount;
import tripous.samples.web.LocalSetup;

/** Prepares the Web API database and controls local setup. */
final class AppDb extends AppDbBase {
    private final Environment configuration;
    private final FirstAccount firstAccount;
    private final Path connectionFile = Sys.getAppFilePath("mini-erp-sample.db3.connections.json");
    private final Path suggestedPath = Sys.getAppFilePath("mini-erp-sample.db3");

    //  ● Construction
    /** Reads host settings without retaining a separate copy of the bootstrap credentials. */
    AppDb(Environment configuration) {
        super(configuration.getProperty("minierp.load-sample-data", Boolean.class, false));
        this.configuration = configuration;
        firstAccount = new FirstAccount(configuration, "minierp");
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
    /** Prefers explicit configuration and falls back to the current profile’s saved settings. */
    void initialize() throws IOException, SQLException {
        String value = configuration.getProperty("minierp.connection-string");
        DbConnectionInfo info;
        if (!Strings.isBlank(value)) {
            info = new DbConnectionInfo();
            info.setName(DbConfig.defaultConnectionName());
            info.setDbServerType(configuration.getProperty("minierp.db-server-type", DbServerType.class, DbServerType.Sqlite));
            info.setConnectionString(value);
        } else {
            info = loadSavedConnection(connectionFile, createSqliteConnection(), null);
        }
        initializeConnection(info, connectionFile, !firstAccount.hasCredentials());
    }
    /** Applies optional unattended setup before registering the application descriptors. */
    @Override
    protected void onPrepared(FirstAccountCreator createAccount) throws SQLException {
        firstAccount.bootstrap(createAccount);
        Registry.registerDescriptors();
    }

    //  ● Local setup
    /** Allows the local operator to install the application in either profile. */
    boolean canRunSetup(HttpServletRequest request) {
        return LocalSetup.isAllowed(request);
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
