/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

import tripous.Json;
import tripous.JsonProperty;
import tripous.Sys;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.TreeSet;

/** Ordered connection descriptions with case-insensitive name lookup. */
public final class DbConnections {
    private final List<DbConnectionInfo> items = new ArrayList<>();

    //  ● Private methods
    /** Rejects missing or blank names for registration and required lookup. */
    private static void checkName(String name) {
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("A database connection name is required.");
        }
    }

    /** Checks an entire loaded list before replacing any existing registrations. */
    private void checkNames() {
        var names = new TreeSet<String>(String.CASE_INSENSITIVE_ORDER);
        for (DbConnectionInfo item : items) {
            if (item == null || item.name().isBlank()) {
                throw new IllegalStateException("Every database connection must have a name.");
            }
            if (!names.add(item.name())) {
                throw new IllegalStateException("Duplicate database connection name: " + item.name());
            }
        }
    }

    //  ● Construction
    /** Creates an empty registry. */
    public DbConnections() {
    }

    //  ● Lookup
    /** Returns the first matching description or null if absent. */
    public synchronized DbConnectionInfo find(String name) {
        for (DbConnectionInfo item : items) {
            if (item.name().equalsIgnoreCase(name)) {
                return item;
            }
        }
        return null;
    }
    /** Returns the registered description or throws if the name is blank or absent. */
    public synchronized DbConnectionInfo get(String name) {
        checkName(name);
        DbConnectionInfo item = find(name);
        if (item == null) {
            throw new NoSuchElementException("Database connection not found: " + name);
        }
        return item;
    }
    /** Returns whether the name is registered. */
    public synchronized boolean contains(String name) {
        return find(name) != null;
    }

    //  ● Registration
    /** Registers a named connection. Remove it before changing its name. */
    public synchronized void add(DbConnectionInfo item) {
        String name = Objects.requireNonNull(item, "item").name();
        checkName(name);
        if (contains(name)) {
            throw new IllegalArgumentException("Duplicate database connection name: " + name);
        }
        items.add(item);
    }
    /** Removes the matching registration and returns whether it existed. */
    public synchronized boolean remove(String name) {
        DbConnectionInfo item = find(name);
        return item != null && items.remove(item);
    }
    /**
     * Returns the live list in registration order. Direct edits bypass name checks.
     * Callers must coordinate direct access with concurrent registry operations.
     */
    @JsonProperty
    public synchronized List<DbConnectionInfo> list() {
        return items;
    }

    //  ● Files
    /** Saves the registry in the configured application folder. */
    public void save() throws IOException {
        save(Sys.getAppFilePath(DbConfig.connectionsFileName()));
    }
    /** Loads and validates the configured connections file if present. */
    public void load() throws IOException {
        load(Sys.getAppFilePath(DbConfig.connectionsFileName()));
    }
    /** Writes this registry to the supplied UTF-8 JSON file. */
    public synchronized void save(Path filePath) throws IOException {
        Json.saveToFile(this, filePath);
    }
    /** Validates a temporary registry before replacing the contents of the live list. */
    public synchronized void load(Path filePath) throws IOException {
        String text;
        try {
            text = Files.readString(filePath);
        } catch (NoSuchFileException missing) {
            return;
        }
        var loaded = new DbConnections();
        Json.populateObject(loaded, text);
        loaded.checkNames();
        items.clear();
        items.addAll(loaded.items);
    }
}
