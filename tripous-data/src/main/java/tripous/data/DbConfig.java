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
    private static volatile boolean allowUpdatingTableSchema;
    private static volatile int generatedIdentifierMaxLength = 63;
    private static volatile int postgreSqlIdentifierMaxBytes = 63;
    private static volatile int mySqlIdentifierMaxCharacters = 64;
    private static volatile int oracleIdentifierMaxBytes = 128;
    private static volatile int firebirdIdentifierMaxCharacters = 63;
    private static volatile int msSqlIdentifierMaxCharacters = 128;
    private static volatile String sysAppUserTableName = "SYS_APP_USER";
    private static volatile String sysCompanyTableName = "SYS_COMPANY";
    private static volatile String sysConfigTableName = "SYS_CONFIG";
    private static volatile String sysLogTableName = "SYS_LOG";
    private static volatile String sysNumberSeriesTableName = "SYS_NUMBER_SERIES";
    private static volatile String sysLangTableName = "SYS_LANG";
    private static volatile String sysStrResTableName = "SYS_STR_RES";
    private static volatile String sysDbIniTableName = "SYS_INI";
    private static volatile String sysDbIniEntryField = "EntryKey";
    private static volatile String sysDbIniValueField = "EntryValue";
    private static volatile String sysDbIniBlobField = "EntryData";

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
    /** Returns whether module initialization may complete item definitions from table metadata. Defaults to false. */
    public static boolean allowUpdatingTableSchema() {
        return allowUpdatingTableSchema;
    }
    /**
     * Enables or disables metadata completion for data modules. Added fields may enter generated writes.
     * This setting does not alter physical tables or affect SELECT result metadata.
     */
    public static void setAllowUpdatingTableSchema(boolean value) {
        allowUpdatingTableSchema = value;
    }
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

    //  ● Provider identifier limits
    /** Returns the target PostgreSQL identifier limit in bytes. */
    public static int postgreSqlIdentifierMaxBytes() {
        return postgreSqlIdentifierMaxBytes;
    }
    /** Sets the target PostgreSQL identifier limit in bytes. */
    public static void setPostgreSqlIdentifierMaxBytes(int value) {
        postgreSqlIdentifierMaxBytes = value;
    }
    /** Returns the target MySQL identifier limit in characters. */
    public static int mySqlIdentifierMaxCharacters() {
        return mySqlIdentifierMaxCharacters;
    }
    /** Sets the target MySQL identifier limit in characters. */
    public static void setMySqlIdentifierMaxCharacters(int value) {
        mySqlIdentifierMaxCharacters = value;
    }
    /** Returns the target Oracle identifier limit in bytes. */
    public static int oracleIdentifierMaxBytes() {
        return oracleIdentifierMaxBytes;
    }
    /** Sets the target Oracle identifier limit in bytes. */
    public static void setOracleIdentifierMaxBytes(int value) {
        oracleIdentifierMaxBytes = value;
    }
    /** Returns the target Firebird identifier limit in characters. */
    public static int firebirdIdentifierMaxCharacters() {
        return firebirdIdentifierMaxCharacters;
    }
    /** Sets the target Firebird identifier limit in characters. */
    public static void setFirebirdIdentifierMaxCharacters(int value) {
        firebirdIdentifierMaxCharacters = value;
    }
    /** Returns the target SQL Server identifier limit in characters. */
    public static int msSqlIdentifierMaxCharacters() {
        return msSqlIdentifierMaxCharacters;
    }
    /** Sets the target SQL Server identifier limit in characters. */
    public static void setMsSqlIdentifierMaxCharacters(int value) {
        msSqlIdentifierMaxCharacters = value;
    }

    //  ● System tables
    /** Returns the application user table name. */
    public static String sysAppUserTableName() {
        return sysAppUserTableName;
    }
    /** Sets the application user table name before system schema registration. */
    public static void setSysAppUserTableName(String value) {
        sysAppUserTableName = Objects.requireNonNull(value, "value");
    }
    /** Returns the company table name. */
    public static String sysCompanyTableName() {
        return sysCompanyTableName;
    }
    /** Sets the company table name before system schema registration. */
    public static void setSysCompanyTableName(String value) {
        sysCompanyTableName = Objects.requireNonNull(value, "value");
    }
    /** Returns the scoped configuration table name. */
    public static String sysConfigTableName() {
        return sysConfigTableName;
    }
    /** Sets the scoped configuration table name before system schema registration. */
    public static void setSysConfigTableName(String value) {
        sysConfigTableName = Objects.requireNonNull(value, "value");
    }
    /** Returns the log table name. */
    public static String sysLogTableName() {
        return sysLogTableName;
    }
    /** Sets the log table name before system schema registration. */
    public static void setSysLogTableName(String value) {
        sysLogTableName = Objects.requireNonNull(value, "value");
    }
    /** Returns the number series table name. */
    public static String sysNumberSeriesTableName() {
        return sysNumberSeriesTableName;
    }
    /** Sets the number series table name before system schema registration. */
    public static void setSysNumberSeriesTableName(String value) {
        sysNumberSeriesTableName = Objects.requireNonNull(value, "value");
    }
    /** Returns the language table name. */
    public static String sysLangTableName() {
        return sysLangTableName;
    }
    /** Sets the language table name before system schema registration. */
    public static void setSysLangTableName(String value) {
        sysLangTableName = Objects.requireNonNull(value, "value");
    }
    /** Returns the string resource table name. */
    public static String sysStrResTableName() {
        return sysStrResTableName;
    }
    /** Sets the string resource table name before system schema registration. */
    public static void setSysStrResTableName(String value) {
        sysStrResTableName = Objects.requireNonNull(value, "value");
    }

    //  ● Database settings table
    /** Returns the system settings table name for DbIni. */
    public static String sysDbIniTableName() {
        return sysDbIniTableName;
    }
    /** Sets the system settings table name for new DbIni instances. */
    public static void setSysDbIniTableName(String value) {
        sysDbIniTableName = Objects.requireNonNull(value, "value");
    }
    /** Returns the entry key column name for DbIni. */
    public static String sysDbIniEntryField() {
        return sysDbIniEntryField;
    }
    /** Sets the entry key column name for new DbIni instances. */
    public static void setSysDbIniEntryField(String value) {
        sysDbIniEntryField = Objects.requireNonNull(value, "value");
    }
    /** Returns the text value column name for DbIni. */
    public static String sysDbIniValueField() {
        return sysDbIniValueField;
    }
    /** Sets the text value column name for new DbIni instances. */
    public static void setSysDbIniValueField(String value) {
        sysDbIniValueField = Objects.requireNonNull(value, "value");
    }
    /** Returns the binary value column name for DbIni. */
    public static String sysDbIniBlobField() {
        return sysDbIniBlobField;
    }
    /** Sets the binary value column name for new DbIni instances. */
    public static void setSysDbIniBlobField(String value) {
        sysDbIniBlobField = Objects.requireNonNull(value, "value");
    }
}
