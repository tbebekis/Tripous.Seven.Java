/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

import java.util.Objects;

/** Application-wide conventions for database access. */
public final class DbConfig {
    private static volatile String defaultConnectionName = "DEFAULT";
    private static volatile String connectionsFileName = "DbConnections.json";
    private static volatile IsolationLevel defaultTransactionIsolationLevel = IsolationLevel.Unspecified;
    private static volatile DataFieldType defaultPrimaryKeyType = DataFieldType.String;
    private static volatile int generatedIdentifierMaxLength = 63;

    //  ● Construction
    /** Prevents instantiation. */
    private DbConfig() {
    }

    //  ● Properties
    /** Returns the name used for default connection lookup. */
    public static String defaultConnectionName() {
        return defaultConnectionName;
    }
    /** Sets the name used for default connection lookup. */
    public static void setDefaultConnectionName(String value) {
        defaultConnectionName = Objects.requireNonNull(value, "value");
    }
    /** Returns the file name for connection settings. */
    public static String connectionsFileName() {
        return connectionsFileName;
    }
    /** Sets the file name for connection settings. */
    public static void setConnectionsFileName(String value) {
        connectionsFileName = Objects.requireNonNull(value, "value");
    }
    /** Returns the fallback isolation level for new transactions. */
    public static IsolationLevel defaultTransactionIsolationLevel() {
        return defaultTransactionIsolationLevel;
    }
    /** Sets the fallback isolation level for new transactions. */
    public static void setDefaultTransactionIsolationLevel(IsolationLevel value) {
        defaultTransactionIsolationLevel = Objects.requireNonNull(value, "value");
    }

    //  ● Schema conventions
    /** Returns the primary key type used when a descriptor omits it. */
    public static DataFieldType defaultPrimaryKeyType() {
        return defaultPrimaryKeyType;
    }
    /** Sets the default primary key type. */
    public static void setDefaultPrimaryKeyType(DataFieldType value) {
        defaultPrimaryKeyType = Objects.requireNonNull(value, "value");
    }
    /** Returns whether the default primary keys are GUID-like strings. */
    public static boolean guidOids() {
        return defaultPrimaryKeyType == DataFieldType.String;
    }
    /** Returns the maximum length of automatically generated ASCII identifiers. */
    public static int generatedIdentifierMaxLength() {
        return generatedIdentifierMaxLength;
    }
    /** Sets the limit checked when generating an identifier. */
    public static void setGeneratedIdentifierMaxLength(int value) {
        generatedIdentifierMaxLength = value;
    }
}
