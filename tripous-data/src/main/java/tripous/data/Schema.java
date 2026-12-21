/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

import tripous.JsonProperty;

import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;

/** Describes the schema versions of one domain on a named database connection. */
public class Schema {
    private String domain = "";
    private String connectionName = "";
    private final List<SchemaVersion> versions = Collections.synchronizedList(new ArrayList<>());

    //  ● Construction
    /** Creates an unnamed schema with no versions. */
    public Schema() {
    }

    //  ● Validation
    /** Checks the two names used to identify a schema in the registry. */
    static void checkNames(String domain, String connectionName) {
        if (domain == null || domain.isBlank()) {
            throw new IllegalArgumentException("A schema domain is required.");
        }
        if (connectionName == null || connectionName.isBlank()) {
            throw new IllegalArgumentException("A connection name is required.");
        }
    }
    /** Validates the schema and every version without opening a connection. */
    public void checkDescriptor() {
        checkNames(domain, connectionName);
        var numbers = new HashSet<Integer>();
        synchronized (versions) {
            for (var item : versions) {
                if (item == null) {
                    throw new IllegalStateException("A schema version cannot be null.");
                }
                item.checkDescriptor();
                if (!numbers.add(item.version())) {
                    throw new IllegalStateException("Schema version " + item.version() + " is registered more than once.");
                }
            }
        }
    }

    //  ● Version lookup
    /** Returns the first version with the given number or null if absent. */
    public SchemaVersion find(int version) {
        synchronized (versions) {
            for (var item : versions) {
                if (item != null && item.version() == version) {
                    return item;
                }
            }
            return null;
        }
    }
    /** Returns the existing version or appends an empty version for direct registration. */
    public SchemaVersion findOrAdd(int version) {
        synchronized (versions) {
            var result = find(version);
            if (result == null) {
                result = new SchemaVersion();
                result.setVersion(version);
                versions.add(result);
            }
            return result;
        }
    }
    /** Returns whether the version number is registered. */
    public boolean exists(int version) {
        return find(version) != null;
    }

    //  ● Execution
    /**
     * Applies versions newer than the stored version in ascending order.
     * Each version uses two transactions and some engines commit DDL implicitly.
     * Coordinate upgrades across application instances and inspect the database before retrying a failure.
     */
    public void execute() throws SQLException {
        List<SchemaVersion> ordered;
        synchronized (versions) {
            checkDescriptor();
            ordered = new ArrayList<>(versions);
        }
        ordered.sort(Comparator.comparingInt(SchemaVersion::version));
        var info = Db.getConnectionInfo(connectionName);
        var ini = new DbIni(info);
        String entry = "Database.Version." + info.name() + "." + domain;
        int current = ini.readInteger(entry, -1);
        for (var item : ordered) {
            int number = item.version();
            if (number > current) {
                SchemaExecutor.execute(item, info, domain, context -> ini.writeInteger(context, entry, number));
                current = number;
            }
        }
    }

    //  ● Properties
    /** Returns the application or system domain. */
    public String domain() {
        return domain;
    }
    /** Sets the domain whose versions are tracked together. */
    public void setDomain(String value) {
        domain = value;
    }
    /** Returns the registered connection name. */
    public String connectionName() {
        return connectionName;
    }
    /** Sets the database connection name. */
    public void setConnectionName(String value) {
        connectionName = value;
    }
    /** Returns the mutable versions in registration order. */
    @JsonProperty
    public List<SchemaVersion> versions() {
        return versions;
    }
}
