/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

import java.sql.SQLException;
import java.util.Objects;
import java.util.regex.Pattern;

/** Stores named infrastructure settings, including schema versions, in the database. */
public class DbIni {
    private static final Pattern identifier = Pattern.compile("[\\p{L}_][\\p{L}\\p{Nd}_]*");
    private static final Pattern integer = Pattern.compile("[+-]?[0-9]+");
    private final SqlStore store;
    private final String tableName;
    private final String entryField;
    private final String valueField;
    private final String blobField;

    //  ● Private methods
    /** Accepts the simple, unquoted identifiers supported by C# DbIni. */
    private static String validateName(String name) {
        if (!identifier.matcher(name).matches()) {
            throw new IllegalArgumentException("A simple SQL identifier is required.");
        }
        return name;
    }
    /** Requires a nonblank key without changing the supplied text. */
    private static void checkEntry(String entry) {
        if (entry == null || entry.isBlank()) {
            throw new IllegalArgumentException("An entry key is required.");
        }
    }
    /** Creates the infrastructure table independently of versioned schema upgrades. */
    private void ensureTableExists() throws SQLException {
        if (!store.tableExists(tableName)) {
            store.createTable("CREATE TABLE " + tableName + " (" + entryField + " @VARCHAR(512) @NOT_NULL PRIMARY KEY, "
                    + valueField + " @VARCHAR(2048), " + blobField + " @BLOB)");
        }
    }

    //  ● Construction
    /** Captures the configured names without opening a second database connection. */
    private DbIni(SqlStore store) {
        tableName = validateName(DbConfig.sysDbIniTableName());
        entryField = validateName(DbConfig.sysDbIniEntryField());
        valueField = validateName(DbConfig.sysDbIniValueField());
        blobField = validateName(DbConfig.sysDbIniBlobField());
        this.store = store;
    }
    /** Captures the configured names and creates the settings table if missing. */
    public DbIni(DbConnectionInfo connectionInfo) throws SQLException {
        this(new SqlStore(connectionInfo));
        ensureTableExists();
    }
    /** Uses an installed settings table without running schema checks inside a caller's transaction. */
    public static DbIni forExistingTable(SqlStore store) {
        return new DbIni(Objects.requireNonNull(store, "store"));
    }

    //  ● Reading
    /** Returns the stored text or the supplied default for a missing entry or SQL NULL. */
    public String readString(String entry, String defaultValue) throws SQLException {
        return readValue(null, entry, defaultValue);
    }
    /** Reads the caller's uncommitted settings without completing the transaction. */
    public String readString(SqlTransactionContext context, String entry, String defaultValue) throws SQLException {
        return readValue(Objects.requireNonNull(context, "context"), entry, defaultValue);
    }
    /** Validates the key before opening a standalone connection or using the supplied transaction. */
    private String readValue(SqlTransactionContext context, String entry, String defaultValue) throws SQLException {
        checkEntry(entry);
        String sql = "SELECT " + valueField + " FROM " + tableName + " WHERE " + entryField + " = :Entry";
        var params = new SqlParams().add("Entry", entry);
        Object value = context == null ? store.selectResult(sql, null, params) : store.selectResult(context, sql, null, params);
        return Objects.toString(value, defaultValue);
    }
    /** Returns the default for missing, malformed or out-of-range signed integers. */
    public int readInteger(String entry, int defaultValue) throws SQLException {
        return parseInteger(readString(entry, ""), defaultValue);
    }
    /** Reads an integer in the caller's transaction with the same fallback as a standalone read. */
    public int readInteger(SqlTransactionContext context, String entry, int defaultValue) throws SQLException {
        return parseInteger(readString(context, entry, ""), defaultValue);
    }
    /** Parses a signed decimal integer without accepting partial values. */
    private static int parseInteger(String text, int defaultValue) {
        String value = text.strip();
        if (!integer.matcher(value).matches()) {
            return defaultValue;
        }
        try {
            return Integer.parseInt(value);
        } catch (NumberFormatException ignored) {
            return defaultValue;
        }
    }

    //  ● Writing
    /** Updates or inserts an entry without completing the caller's transaction. */
    public void writeString(SqlTransactionContext context, String entry, String value) throws SQLException {
        Objects.requireNonNull(context, "context");
        checkEntry(entry);
        var params = new SqlParams().add("Entry", entry).add("Value", value);
        String update = "UPDATE " + tableName + " SET " + valueField + " = :Value WHERE " + entryField + " = :Entry";
        if (store.execSql(context, update, params) == 0) {
            String insert = "INSERT INTO " + tableName + " (" + entryField + ", " + valueField + ") VALUES (:Entry, :Value)";
            store.execSql(context, insert, params);
        }
    }
    /** Writes a text value in a store-owned transaction. */
    public void writeString(String entry, String value) throws SQLException {
        store.execSql(context -> writeString(context, entry, value));
    }
    /** Writes a decimal integer in the caller's transaction. */
    public void writeInteger(SqlTransactionContext context, String entry, int value) throws SQLException {
        writeString(context, entry, Integer.toString(value));
    }
    /** Writes a decimal integer in a store-owned transaction. */
    public void writeInteger(String entry, int value) throws SQLException {
        writeString(entry, Integer.toString(value));
    }
}
