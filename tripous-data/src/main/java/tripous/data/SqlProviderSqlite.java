/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

import tripous.SysConfig;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Properties;
import java.util.regex.Pattern;

/** SQLite database access through the standard JDBC API. */
public final class SqlProviderSqlite extends SqlProvider {
    private static final String prefix = "jdbc:sqlite:";
    private static final String columnIdentifier = "(?:\"(?:[^\"]|\"\")*+\"|[\\p{L}_][\\p{L}\\p{Nd}_$]*)";
    private static final Pattern setNotNull = Pattern.compile(
            "\\s*ALTER\\s+TABLE\\s+" + columnIdentifier + "\\s+ALTER\\s+COLUMN\\s+" + columnIdentifier
                    + "\\s+SET\\s+NOT\\s+NULL\\s*;?\\s*", Pattern.CASE_INSENSITIVE);
    // SQLite open_mode flags used by the JDBC driver.
    private static final int readOnly = 1;
    private static final int readWrite = 2;
    private static final int create = 4;
    private static final int memory = 128;
    private EnumSet<AlterTableType> alterations;

    //  ● Private methods
    /** Reads Xerial's extended result without a compile-time dependency on the runtime driver. */
    private static boolean isDuplicateKey(SQLException error) {
        int code = error.getErrorCode();
        if (code == 1555 || code == 2067) {
            return true;
        }
        if (code != 19 || !error.getClass().getName().equals("org.sqlite.SQLiteException")) {
            return false;
        }
        try {
            Object result = error.getClass().getMethod("getResultCode").invoke(error);
            return result instanceof Enum<?> value && (value.name().equals("SQLITE_CONSTRAINT_PRIMARYKEY")
                    || value.name().equals("SQLITE_CONSTRAINT_UNIQUE"));
        } catch (ReflectiveOperationException | SecurityException ignored) {
            // The generic constraint code alone cannot identify a duplicate.
            return false;
        }
    }
    /** Extracts the SQLite data source, including any JDBC query options. */
    private static String source(JdbcConnectionSettings settings) {
        if (!settings.url().regionMatches(true, 0, prefix, 0, prefix.length())) {
            throw new IllegalArgumentException("Expected a SQLite JDBC URL.");
        }
        return settings.url().substring(prefix.length());
    }
    /** Returns the last matching URL option, following the SQLite JDBC driver's order. */
    private static String queryOption(String text, String key) {
        int query = text.indexOf('?');
        String value = null;
        if (query >= 0) {
            for (String option : text.substring(query + 1).split("&")) {
                int separator = option.indexOf('=');
                if (separator >= 0 && key.equalsIgnoreCase(option.substring(0, separator).trim())) {
                    value = option.substring(separator + 1).trim();
                }
            }
        }
        return value;
    }
    /** Returns the driver flags, giving explicit JDBC properties precedence over URL options. */
    private static int flags(JdbcConnectionSettings settings) {
        String value = settings.properties().getProperty("open_mode");
        if (value == null) {
            value = queryOption(source(settings), "open_mode");
        }
        if (value == null) {
            return readWrite | create;
        }
        try {
            return Integer.parseInt(value);
        } catch (NumberFormatException ex) {
            throw new IllegalArgumentException("Invalid SQLite open_mode.");
        }
    }
    /** Rejects unrecognized values instead of letting SQLite interpret them as false. */
    private static boolean foreignKeysEnabled(String value) {
        return switch (value.strip().toLowerCase(Locale.ROOT)) {
            case "1", "true", "yes", "on" -> true;
            case "0", "false", "no", "off" -> false;
            default -> throw new IllegalArgumentException("Invalid SQLite foreign_keys option.");
        };
    }
    /** Maps explicit connection options to the native pragma before the driver starts a transaction. */
    private static void configureForeignKeys(Properties properties, String source) {
        Boolean enabled = null;
        for (String key : properties.stringPropertyNames()) {
            if (key.equalsIgnoreCase("foreign_keys") || key.equalsIgnoreCase("Foreign Keys")
                    || key.equalsIgnoreCase("ForeignKeys")) {
                boolean value = foreignKeysEnabled(properties.getProperty(key));
                if (enabled != null && enabled != value) {
                    throw new IllegalArgumentException("Conflicting SQLite foreign key options.");
                }
                enabled = value;
                properties.remove(key);
            }
        }
        if (enabled == null) {
            String value = queryOption(source, "foreign_keys");
            enabled = value == null || foreignKeysEnabled(value);
        }
        properties.setProperty("foreign_keys", enabled.toString());
    }
    /** Resolves ordinary file names only. SQLite URIs and special databases belong to the driver. */
    private Path filePath(JdbcConnectionSettings settings) {
        String name = getDatabaseName(settings);
        if (name.isBlank() || name.equals(":memory:") || name.startsWith("file:")
                || name.startsWith(":resource:") || (flags(settings) & memory) != 0) {
            return null;
        }
        Path folder = SysConfig.appFolderPath();
        return Path.of(name.replace("[BackUp]", folder.resolve("BackUp").toString())
                .replace("[AppPath]", folder.toString()).replace("[Data]", folder.toString()))
                .toAbsolutePath().normalize();
    }

    /** Derives direct alterations from the SQLite engine version, independently of the JDBC driver version. */
    static EnumSet<AlterTableType> alterationsForVersion(String version) {
        var result = EnumSet.of(AlterTableType.ColumnAddOrDrop, AlterTableType.ColumnRename);
        String[] parts = version.split("\\.");
        if (parts.length >= 2 && parts[0].matches("[0-9]+") && parts[1].matches("[0-9]+")) {
            int major = Integer.parseInt(parts[0]);
            int minor = Integer.parseInt(parts[1]);
            if (major > 3 || (major == 3 && minor >= 53)) {
                result.add(AlterTableType.ColumnSetOrDropNotNull);
            }
        }
        return result;
    }

    //  ● Construction
    /** Creates a SQLite provider without opening a connection. */
    public SqlProviderSqlite() {
    }

    //  ● Database metadata
    /** Infers the logical type of a missing field definition from a physical column. */
    @Override
    DataFieldType getMetadataFieldType(DbMetaColumn column) {
        String type = column.dataType().split("\\(", 2)[0].strip().toUpperCase(Locale.ROOT);
        if (type.contains("INT")) {
            return DataFieldType.Int64;
        }
        if (type.contains("CHAR") || type.contains("CLOB") || type.contains("TEXT")) {
            return DataFieldType.String;
        }
        if (type.isEmpty()) {
            throw new UnsupportedOperationException("Column '" + column.name()
                    + "' has no declared SQLite type. Specify its FieldDef explicitly.");
        }
        if (type.contains("BLOB")) {
            return DataFieldType.Blob;
        }
        if (type.contains("REAL") || type.contains("FLOA") || type.contains("DOUB")) {
            return DataFieldType.Double;
        }
        return switch (type) {
            case "DATE" -> DataFieldType.Date;
            case "DATETIME", "TIMESTAMP" -> DataFieldType.DateTime;
            case "BOOL", "BOOLEAN" -> DataFieldType.Boolean;
            default -> DataFieldType.Decimal;
        };
    }

    //  ● SQL errors
    /** Recognizes duplicate primary and unique keys reported by SQLite. */
    @Override
    public boolean isUniqueConstraintViolation(SQLException error) {
        return matchesSqlError(error, SqlProviderSqlite::isDuplicateKey);
    }

    //  ● Properties
    /** Returns the SQLite server type. */
    @Override
    public DbServerType serverType() {
        return DbServerType.Sqlite;
    }
    /** Returns the Tripous strategy for integer keys. */
    @Override
    public OidMode oidMode() {
        return OidMode.AutoInc;
    }
    /** Returns the SQLite display description used by Tripous. */
    @Override
    public String description() {
        return "SQLite3";
    }
    /** SQLite supports explicit creation of local database files. */
    @Override
    public boolean canCreateDatabases() {
        return true;
    }

    //  ● Table alterations
    /** Probes the engine once per provider without opening an application database. Failed probes can be retried. */
    @Override
    public synchronized EnumSet<AlterTableType> supportedAlterTableTypes() {
        if (alterations == null) {
            var settings = connectionStringAdapter().toJdbcConnectionSettings("Database=:memory:");
            try {
                alterations = alterationsForVersion(getServerVersion(settings));
            } catch (SQLException ex) {
                throw new IllegalStateException("Cannot determine the SQLite engine version.", ex);
            }
        }
        return alterations.clone();
    }
    /** SQLite also disallows adding a primary key with ADD COLUMN. */
    @Override
    public String addColumnSql(String tableName, DataFieldDef field) {
        if (field != null && field.isPrimaryKey()) {
            throw new UnsupportedOperationException("SQLite cannot add a primary key with ADD COLUMN.");
        }
        return super.addColumnSql(tableName, field);
    }
    /** Uses the explicit SQLite DROP COLUMN syntax. */
    @Override
    public String dropColumnSql(String tableName, String columnName) {
        return "ALTER TABLE " + quoteName(tableName) + " DROP COLUMN " + quoteName(columnName);
    }

    //  ● Connections
    /** Enables foreign keys by default for all data sources and resolves ordinary file paths. */
    @Override
    public JdbcConnectionSettings normalizeConnectionString(JdbcConnectionSettings settings) {
        String text = source(settings);
        var properties = settings.properties();
        configureForeignKeys(properties, text);
        Path path = filePath(settings);
        if (path == null) {
            return new JdbcConnectionSettings(settings.url(), properties);
        }
        int query = text.indexOf('?');
        // A URI bypasses the driver's temporary create/delete probe for ordinary file names.
        String name = (flags(settings) & create) == 0 ? path.toUri().toASCIIString() : path.toString();
        return new JdbcConnectionSettings(prefix + name + (query < 0 ? "" : text.substring(query)),
                properties);
    }
    /** Disables SQLITE_OPEN_CREATE while retaining read-only access and other driver flags. */
    @Override
    protected JdbcConnectionSettings settingsForCheck(JdbcConnectionSettings settings) {
        var properties = settings.properties();
        properties.setProperty("open_mode", Integer.toString(flags(settings) & ~create));
        return new JdbcConnectionSettings(settings.url(), properties);
    }
    /** Returns the declared SQLite data source without JDBC options or path expansion. */
    @Override
    public String getDatabaseName(JdbcConnectionSettings settings) {
        String text = source(settings);
        int query = text.indexOf('?');
        String name = query < 0 ? text : text.substring(0, query);
        return name.isBlank() ? "" : name;
    }

    //  ● Locking
    /** Reads the requested fields without changing the SQLite transaction mode or locking rows. */
    @Override
    public String selectRowsForUpdateSql(String tableName, String keyFieldName, List<String> fieldNames,
            int parameterCount) {
        return buildRowsForUpdateSql(tableName, keyFieldName, fieldNames, parameterCount,
                true, "", "");
    }
    /**
     * SQLite serializes writers at the database level. This SELECT takes no row lock.
     * With deferred transactions two readers can see the same value before either writes.
     * A failed write upgrade requires rollback before retrying the complete operation.
     */
    @Override
    public String selectForUpdateSql(String tableName, String fieldName) {
        return lockingSelect(tableName, fieldName, "", "");
    }

    //  ● SQL type definitions
    /** INTEGER PRIMARY KEY uses ROWID. Use native AUTOINCREMENT explicitly to prevent key reuse. */
    @Override
    public String autoIncSql() {
        return "";
    }
    /** Returns the SQLite SQL for @INT64. */
    @Override
    public String int64Sql() {
        return "integer";
    }
    /** Returns the SQLite SQL for @FLOAT. */
    @Override
    public String floatSql() {
        return "real";
    }
    /** Returns the SQLite SQL for @DECIMAL. */
    @Override
    public String decimalSql() {
        return "real";
    }
    /** Returns the SQLite SQL for @DATE. */
    @Override
    public String dateSql() {
        return "datetime";
    }
    /** Returns the SQLite SQL for @DATE_TIME. */
    @Override
    public String dateTimeSql() {
        return "datetime";
    }
    /** Returns the SQLite SQL for @NULL. */
    @Override
    public String nullSql() {
        return " ";
    }

    //  ● Server queries
    /** Returns SQLite's current UTC timestamp at whole-second precision. */
    @Override
    public String serverDateTimeSql() {
        return "SELECT CURRENT_TIMESTAMP";
    }
    /** Looks up a table in the main database without matching views. */
    @Override
    public String tableExistsSql() {
        return "SELECT name FROM sqlite_master WHERE type = 'table' AND name = :TableName COLLATE NOCASE";
    }
    /** Looks up a view in the main database without matching tables. */
    @Override
    public String viewExistsSql() {
        return "SELECT name FROM sqlite_master WHERE type = 'view' AND name = :ViewName COLLATE NOCASE";
    }

    //  ● SQL commands
    /** SQLite JDBC reports an empty result set for SET NOT NULL and rejects executeUpdate before execution. */
    @Override
    int executeUpdate(SqlCommand command) throws SQLException {
        if (setNotNull.matcher(command.commandText()).matches()) {
            command.statement().execute();
            return 0;
        }
        return super.executeUpdate(command);
    }

    //  ● Result columns
    /** SQLite expressions can report NUMERIC even when an empty query will later return text. */
    @Override
    Class<?> resultColumnType(ResultSetMetaData metadata, int index) throws SQLException {
        String table = metadata.getTableName(index);
        if (table == null || table.isBlank()) {
            return Object.class;
        }
        return switch (metadata.getColumnTypeName(index).toUpperCase(Locale.ROOT)) {
            case "INTEGER", "INT", "SMALLINT", "TINYINT", "BIGINT", "INT64" -> Long.class;
            case "REAL", "FLOAT", "DOUBLE" -> Double.class;
            case "DECIMAL" -> BigDecimal.class;
            case "NUMERIC" -> Object.class.getName().equals(metadata.getColumnClassName(index))
                    ? Object.class : BigDecimal.class;
            case "TEXT", "VARCHAR", "CHAR", "NVARCHAR", "NCHAR", "CLOB" -> String.class;
            case "BLOB" -> byte[].class;
            case "BOOLEAN", "BOOL" -> Boolean.class;
            case "DATE" -> LocalDate.class;
            case "DATETIME", "TIMESTAMP" -> LocalDateTime.class;
            default -> Object.class;
        };
    }
    /** Normalizes SQLite integers independently of the size of the first row's value. */
    @Override
    Object readColumnValue(ResultSet rows, int index) throws SQLException {
        Object value = rows.getObject(index);
        if (value instanceof Integer number) {
            return number.longValue();
        }
        return value;
    }
    /** Reads ISO calendar values stored as text, including SQLite's space separator. */
    @Override
    Object convertColumnValue(Object value, Class<?> type) {
        // Detail queries infer DATETIME before importing into the declared calendar date column.
        if (type == LocalDate.class && value instanceof LocalDateTime stamp && stamp.toLocalTime().equals(LocalTime.MIDNIGHT)) {
            return stamp.toLocalDate();
        }
        if (value instanceof String text) {
            if (type == LocalDate.class) {
                return LocalDate.parse(text);
            }
            if (type == LocalDateTime.class) {
                // SQLite uses DATETIME for both @DATE and @DATE_TIME.
                if (text.length() == 10) {
                    return LocalDate.parse(text).atStartOfDay();
                }
                return LocalDateTime.parse(text.replace(' ', 'T'));
            }
        }
        return super.convertColumnValue(value, type);
    }

    //  ● Key generation
    /** SQLite tracks the last inserted ROWID per connection, independently of the table name. */
    @Override
    public String lastIdSql(String tableName) {
        return "SELECT last_insert_rowid()";
    }
    /**
     * Updates an existing native AUTOINCREMENT counter in its own transaction.
     * Ordinary INTEGER PRIMARY KEY tables have no counter. Existing rows can raise the next ID.
     */
    @Override
    public void setTableGeneratorTo(JdbcConnectionSettings settings, String tableName, long value) throws SQLException {
        if (tableName == null || tableName.isBlank() || value < 0) {
            throw new IllegalArgumentException("A table name and a non-negative counter are required.");
        }
        int timeout = Db.settings().defaultCommandTimeoutSeconds();
        try (var context = beginTransactionContext(settingsForCheck(settings))) {
            var lookup = new SqlParams().add("TableName", "sqlite_sequence");
            try (var command = createCommand(context, tableExistsSql(), lookup, timeout);
                 var rows = command.statement().executeQuery()) {
                if (!rows.next()) {
                    throw new IllegalStateException("The database has no SQLite AUTOINCREMENT counters.");
                }
            }
            String sql = "UPDATE main.sqlite_sequence SET seq = :Value WHERE name = :TableName COLLATE NOCASE";
            var params = new SqlParams().add("Value", value).add("TableName", tableName);
            try (var command = createCommand(context, sql, params, timeout)) {
                if (command.statement().executeUpdate() != 1) {
                    throw new IllegalStateException("Expected one AUTOINCREMENT counter for table '" + tableName + "'.");
                }
            }
            context.commit();
        }
    }

    //  ● Database management
    /** Checks for an ordinary database file without opening it. */
    @Override
    public boolean databaseExists(JdbcConnectionSettings settings) {
        Path path = filePath(settings);
        return path != null && Files.isRegularFile(path);
    }
    /** Atomically creates an empty database file, preserving any existing database. */
    @Override
    public boolean createDatabase(JdbcConnectionSettings settings) throws SQLException {
        Path path = filePath(settings);
        if (path == null) {
            throw new IllegalArgumentException("A SQLite database file path is required.");
        }
        if ((flags(settings) & (readOnly | readWrite | create)) != (readWrite | create)) {
            throw new IllegalArgumentException("SQLite open_mode does not allow database creation.");
        }
        try {
            if (path.getParent() != null) {
                Files.createDirectories(path.getParent());
            }
            try {
                Files.createFile(path);
                return true;
            } catch (FileAlreadyExistsException ex) {
                if (Files.isRegularFile(path)) {
                    return false;
                }
                throw ex;
            }
        } catch (IOException ex) {
            throw new SQLException("Cannot create the SQLite database file.", ex);
        }
    }
}
