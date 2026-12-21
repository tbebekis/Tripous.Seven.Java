/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Physical database metadata for one connection. Loading and unloading are serialized.
 * Synchronize on the schema when accessing its mutable lists concurrently with refreshes.
 */
public final class DbSchema {
    private final DbConnectionInfo connectionInfo;
    private final List<DbMetaTable> tables = new ArrayList<>();
    private final List<DbMetaView> views = new ArrayList<>();
    private final List<DbMetaProcedure> procedures = new ArrayList<>();
    private final List<DbMetaSequence> sequences = new ArrayList<>();
    private boolean loaded;

    //  ● Construction
    /** Associates an initially unloaded schema with the supplied connection settings. */
    public DbSchema(DbConnectionInfo connectionInfo) {
        this.connectionInfo = Objects.requireNonNull(connectionInfo, "connectionInfo");
    }

    //  ● Properties
    /** Returns the original connection settings. */
    public DbConnectionInfo connectionInfo() {
        return connectionInfo;
    }
    /** Returns the connection name in its original spelling. */
    public String name() {
        return connectionInfo.name();
    }
    /** Returns the database server selected by the connection. */
    public DbServerType dbServerType() {
        return connectionInfo.dbServerType();
    }
    /** Reports whether metadata has been loaded successfully, even for an empty database. */
    public synchronized boolean isLoaded() {
        return loaded;
    }
    /** Returns the mutable list of tables. */
    public List<DbMetaTable> tables() {
        return tables;
    }
    /** Returns the mutable list of views. */
    public List<DbMetaView> views() {
        return views;
    }
    /** Returns the mutable list of stored routines. */
    public List<DbMetaProcedure> procedures() {
        return procedures;
    }
    /** Returns the mutable list of sequences and generators. */
    public List<DbMetaSequence> sequences() {
        return sequences;
    }

    //  ● Loading
    /** Marks a new snapshot complete after the loader commits its read transaction. */
    void markLoaded() {
        loaded = true;
    }
    /** Loads the schema once, until explicitly reloaded or unloaded. */
    public synchronized void load() throws SQLException {
        if (!loaded) {
            reload();
        }
    }
    /** Keeps the current metadata if reading the replacement fails. Preserves list identity. */
    public synchronized void reload() throws SQLException {
        DbSchema replacement = DbSchemaLoader.load(connectionInfo);
        unload();
        tables.addAll(replacement.tables);
        views.addAll(replacement.views);
        procedures.addAll(replacement.procedures);
        sequences.addAll(replacement.sequences);
        loaded = true;
    }
    /** Clears all metadata without removing the schema from the registry. */
    public synchronized void unload() {
        tables.clear();
        views.clear();
        procedures.clear();
        sequences.clear();
        loaded = false;
    }
}
