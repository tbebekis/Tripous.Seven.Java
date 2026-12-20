/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

import java.util.Objects;

/** Central access to shared database settings and connection descriptions. */
public final class Db {
    private static final DbGlobalSettings settings = new DbGlobalSettings();
    private static final DbConnections connections = new DbConnections();
    private static volatile String dbGlobalSettingsFileName = "DbGlobalSettings.json";

    //  ● Construction
    /** Prevents instantiation. */
    private Db() {
    }

    //  ● Properties
    /** Returns the file name for shared data settings. */
    public static String dbGlobalSettingsFileName() {
        return dbGlobalSettingsFileName;
    }
    /** Sets the file name for shared data settings. */
    public static void setDbGlobalSettingsFileName(String value) {
        dbGlobalSettingsFileName = Objects.requireNonNull(value, "value");
    }
    /** Returns the shared settings instance. */
    public static DbGlobalSettings settings() {
        return settings;
    }
    /** Returns the shared registry of connection descriptions. */
    public static DbConnections connections() {
        return connections;
    }

    //  ● Lookup
    /** Returns the named connection or throws if it is missing. */
    public static DbConnectionInfo getConnectionInfo(String name) {
        return connections.get(name);
    }
    /** Resolves the current default name or throws if it is missing. */
    public static DbConnectionInfo getDefaultConnectionInfo() {
        return getConnectionInfo(DbConfig.defaultConnectionName());
    }
}
