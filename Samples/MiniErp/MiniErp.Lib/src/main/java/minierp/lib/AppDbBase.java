/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package minierp.lib;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.sql.SQLException;
import java.util.ArrayList;

import tripous.AppUser;
import tripous.Strings;
import tripous.data.*;
import tripous.samples.FirstAccountCreator;

/** Coordinates first-run setup and publishes the account service after successful preparation. */
public abstract class AppDbBase {
    private final boolean loadSampleData;
    private DbConnectionInfo connection;
    private AppUserAccounts accounts;
    private Path connectionFile;

    //  ● Database preparation
    /** Publishes a complete connection file using a private temporary file in the same directory. */
    private void saveConnection(DbConnectionInfo info) throws IOException {
        var folder = connectionFile.toAbsolutePath().getParent();
        Files.createDirectories(folder);
        var temporary = Files.createTempFile(folder, "MiniErp-", ".tmp");
        try {
            var saved = new DbConnections();
            saved.add(info);
            saved.save(temporary);
            Files.move(temporary, connectionFile, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(temporary);
        }
    }
    /** Applies both schemas before enabling interactive or unattended account setup. */
    private AppUserAccounts prepareDatabase(DbConnectionInfo info) throws SQLException {
        var provider = info.getSqlProvider();
        if (provider.canCreateDatabases() && !provider.databaseExists(info)) {
            provider.createDatabase(info);
        }
        provider.ensureConnection(info);
        SystemSchema.register(info.name()).execute();
        Registry.registerSchemas(info.name()).execute();
        return new AppUserAccounts(info);
    }
    /** Installs the administrator and optional samples atomically for either setup path. */
    private AppUser createFirstAccount(DbConnectionInfo info, AppUserAccounts service, String userName,
                                       String fullName, String password) throws SQLException {
        if (service.hasUsers()) {
            return null;
        }
        try (var transaction = new SqlStore(info).beginTransactionContext()) {
            var user = service.createFirstAdministrator(transaction, userName, fullName, password);
            if (loadSampleData) {
                SampleData.load(info, transaction, user.id());
            }
            transaction.commit();
            return user;
        }
    }

    //  ● Construction
    /** Chooses whether to install sample records with the first administrator. */
    protected AppDbBase(boolean loadSampleData) {
        this.loadSampleData = loadSampleData;
    }

    //  ● Startup
    /** Prefers a saved connection, then an existing legacy or suggested database. */
    protected static DbConnectionInfo loadSavedConnection(Path file, DbConnectionInfo suggested,
            DbConnectionInfo legacy) throws IOException, SQLException {
        var saved = new DbConnections();
        saved.load(file);
        var info = saved.find(DbConfig.defaultConnectionName());
        if (info != null) {
            return info;
        }
        if (legacy != null && legacy.getSqlProvider().databaseExists(legacy)) {
            return legacy;
        }
        return suggested != null && suggested.getSqlProvider().databaseExists(suggested) ? suggested : null;
    }
    /** Opens the configured connection immediately. */
    protected void initializeConnection(DbConnectionInfo info) throws IOException, SQLException {
        initializeConnection(info, null, false);
    }
    /** Optionally waits for explicit creation of a missing database. */
    protected synchronized void initializeConnection(DbConnectionInfo info, Path file, boolean waitForMissingDatabase)
            throws IOException, SQLException {
        if (accounts != null) {
            return;
        }
        connection = info;
        connectionFile = file;
        if (info != null) {
            var provider = info.getSqlProvider();
            if (!waitForMissingDatabase || !provider.canCreateDatabases() || provider.databaseExists(info)) {
                createDatabase(null, null);
            }
        }
    }
    /** Allows the host to run configured setup before publishing the ready database. */
    protected void onPrepared(FirstAccountCreator createAccount) throws SQLException {
    }
    /** Lists enabled login cultures with the default language first. */
    public static String[] loadLoginCultures() throws SQLException {
        String sql = "select CultureName from " + DbConfig.sysLangTableName()
                + " where IsActive <> 0 order by case when IsDefault <> 0 then 1 else 0 end desc, Code";
        var cultures = new ArrayList<String>();
        try (var tbl = SqlStores.createDefaultSqlStore().select(sql)) {
            for (var row : tbl.rows()) {
                String culture = (String) row.get("CultureName");
                if (!Strings.isBlank(culture) && cultures.stream().noneMatch(culture::equalsIgnoreCase)) {
                    cultures.add(culture);
                }
            }
        }
        return cultures.isEmpty() ? new String[]{"en-US"} : cultures.toArray(String[]::new);
    }
    /** Prepares the database using the default command timeout. */
    public void createDatabase(DbServerType serverType, String connectionString) throws IOException, SQLException {
        createDatabase(serverType, connectionString, null);
    }
    /** Registers and prepares the selected database once, undoing a failed registration. */
    public synchronized void createDatabase(DbServerType serverType, String connectionString, Integer timeout)
            throws IOException, SQLException {
        if (accounts != null) {
            return;
        }
        DbConnectionInfo info;
        if (connection != null) {
            info = connection;
        } else {
            if (serverType == null || Strings.isBlank(connectionString)) {
                throw new IllegalArgumentException("Supply a database provider and connection string.");
            }
            info = new DbConnectionInfo();
            info.setName(DbConfig.defaultConnectionName());
            info.setDbServerType(serverType);
            info.setConnectionString(connectionString);
            if (timeout != null) {
                info.setCommandTimeoutSeconds(timeout);
            }
        }
        boolean added = Db.connections().find(info.name()) != info;
        if (added) {
            Db.connections().add(info);
        }
        try {
            var prepared = prepareDatabase(info);
            if (connection == null && connectionFile != null) {
                saveConnection(info);
            }
            onPrepared((userName, fullName, password) -> createFirstAccount(info, prepared, userName, fullName, password));
            connection = info;
            accounts = prepared;
        } finally {
            if (added && accounts == null) {
                Db.connections().remove(info.name());
            }
        }
    }

    //  ● Services
    /** Returns the configured connection before or after preparation. */
    public synchronized DbConnectionInfo getConfiguredConnection() {
        return connection;
    }
    /** Returns the connection only after preparation. */
    public synchronized DbConnectionInfo getReadyConnection() {
        return accounts == null ? null : connection;
    }
    /** Returns the account service once available. */
    public synchronized AppUserAccounts getAccounts() {
        return accounts;
    }
    /** Creates the initial administrator only while the user table is empty. */
    public synchronized AppUser createFirstAccount(String userName, String fullName, String password) throws SQLException {
        return accounts == null ? null : createFirstAccount(connection, accounts, userName, fullName, password);
    }
}
