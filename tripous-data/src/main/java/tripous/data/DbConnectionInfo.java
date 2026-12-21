/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

import tripous.JsonIgnore;

import java.util.Objects;

/**
 * Describes a named connection and caches the adapter output before runtime normalization.
 * Individual operations are synchronized. Changing the server and text in separate calls
 * can expose an intermediate configuration to other threads.
 * Null text values reset to empty strings. Null server and isolation values reset
 * to Sqlite and Unspecified respectively, including during JSON population.
 */
public final class DbConnectionInfo {
    private String name = "";
    private DbServerType dbServerType = DbServerType.Sqlite;
    private String connectionString = "";
    private JdbcConnectionSettings cachedSettings;
    private int commandTimeoutSeconds = Db.settings().defaultCommandTimeoutSeconds();
    private IsolationLevel transactionIsolationLevel = IsolationLevel.Unspecified;

    //  ● Construction
    /** Creates an unnamed SQLite connection description with empty connection text. */
    public DbConnectionInfo() {
    }

    //  ● Properties
    /** Returns the connection name in its original spelling. */
    public synchronized String name() {
        return name;
    }
    /** Sets the connection name independently of the JDBC settings. */
    public synchronized void setName(String name) {
        this.name = Objects.requireNonNullElse(name, "");
    }
    /** Returns the server type used to interpret the connection text. */
    public synchronized DbServerType dbServerType() {
        return dbServerType;
    }
    /** Invalidates the cached conversion only when the server type changes. */
    public synchronized void setDbServerType(DbServerType dbServerType) {
        dbServerType = Objects.requireNonNullElse(dbServerType, DbServerType.Sqlite);
        if (this.dbServerType != dbServerType) {
            this.dbServerType = dbServerType;
            cachedSettings = null;
        }
    }
    /** Returns the original text, including whitespace, keyword spelling and quoting. */
    public synchronized String connectionString() {
        return connectionString;
    }
    /** Stores the text without parsing and invalidates the cache on any character change. */
    public synchronized void setConnectionString(String connectionString) {
        connectionString = Objects.requireNonNullElse(connectionString, "");
        if (!this.connectionString.equals(connectionString)) {
            this.connectionString = connectionString;
            cachedSettings = null;
        }
    }

    //  ● Command and transaction settings
    /** Returns the command timeout, initially copied from Db.settings() at construction. */
    public synchronized int commandTimeoutSeconds() {
        return commandTimeoutSeconds;
    }
    /** Changes the timeout for this connection independently of the JDBC URL and properties. */
    public synchronized void setCommandTimeoutSeconds(int value) {
        commandTimeoutSeconds = value;
    }
    /** Returns the requested isolation level before resolving transaction defaults. */
    public synchronized IsolationLevel transactionIsolationLevel() {
        return transactionIsolationLevel;
    }
    /** Requests an explicit isolation level or Unspecified for provider-time resolution. */
    public synchronized void setTransactionIsolationLevel(IsolationLevel value) {
        transactionIsolationLevel = Objects.requireNonNullElse(value, IsolationLevel.Unspecified);
    }

    //  ● Database metadata
    /** Returns the shared schema for this connection name without loading its metadata. */
    @JsonIgnore
    public synchronized DbSchema schema() {
        return DbSchemas.getOrAdd(this);
    }

    //  ● JDBC settings
    /** Returns the shared adapter for the current server type. */
    @JsonIgnore
    public synchronized DbConAdapter getConnectionStringAdapter() {
        return DbConAdapters.get(dbServerType);
    }
    /** Returns the shared SQL provider for the selected server. */
    @JsonIgnore
    public synchronized SqlProvider getSqlProvider() {
        return SqlProviders.getSqlProvider(dbServerType);
    }
    /** Converts on first access and caches only successful conversions for the current inputs. */
    @JsonIgnore
    public synchronized JdbcConnectionSettings jdbcConnectionSettings() {
        if (cachedSettings == null) {
            cachedSettings = getConnectionStringAdapter().toJdbcConnectionSettings(connectionString);
        }
        return cachedSettings;
    }
}
