/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;

/**
 * Firebird 4 and later through Jaybird. The default JDBC READ_COMMITTED mapping
 * uses record versions. Keep ReadConsistency enabled on the server for the
 * statement-level snapshots requested explicitly by Tripous for C#.
 */
public final class SqlProviderFirebird extends SqlProvider {
    private static final String prefix = "jdbc:firebirdsql://";
    private static final int openFileError = 335544734;
    private static final int createFileError = 335544733;
    private static final int databaseOrFileExists = 335544646;

    //  ● Private methods
    /** Reads the first catalog value on the caller's connection. */
    private Object scalar(Connection connection, String sql, SqlParams params) throws SQLException {
        try (var command = createCommand(connection, sql, params);
             var rows = command.statement().executeQuery()) {
            return rows.next() ? rows.getObject(1) : null;
        }
    }
    /** Executes generator DDL on the caller's connection. */
    private void execute(Connection connection, String sql) throws SQLException {
        try (var command = createCommand(connection, sql, new SqlParams())) {
            command.statement().executeUpdate();
        }
    }
    /** Looks up a regular, unquoted sequence name. */
    private boolean hasGenerator(Connection connection, String name) throws SQLException {
        String sql = "SELECT 1 FROM RDB$GENERATORS WHERE RDB$GENERATOR_NAME = :GeneratorName";
        return scalar(connection, sql, new SqlParams().add("GeneratorName", name.toUpperCase(Locale.ROOT))) != null;
    }
    /** Jaybird chains the specific file error on the cause of the JDBC exception. */
    private static boolean hasError(SQLException error, int code) {
        for (Throwable cause : error) {
            if (cause instanceof SQLException sql) {
                for (SQLException item = sql; item != null; item = item.getNextException()) {
                    if (item.getErrorCode() == code) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    //  ● Construction
    /** Creates a stateless Firebird provider. */
    public SqlProviderFirebird() {
    }

    //  ● Database metadata
    /** Infers the logical type of a missing field definition from a physical column. */
    @Override
    DataFieldType getMetadataFieldType(DbMetaColumn column) {
        String type = column.dataType();
        return switch (type) {
            case "SMALLINT", "INTEGER" -> DataFieldType.Integer;
            case "INT64", "BIGINT" -> DataFieldType.Int64;
            case "CHAR", "VARCHAR" -> DataFieldType.String;
            case "FLOAT", "DOUBLE", "D_FLOAT" -> DataFieldType.Double;
            case "NUMERIC", "DECIMAL" -> column.precision() <= 28
                    ? DataFieldType.Decimal : super.getMetadataFieldType(column);
            case "DATE" -> DataFieldType.Date;
            case "TIMESTAMP" -> DataFieldType.DateTime;
            case "BLOB" -> switch (column.dataSubType()) {
                case "TEXT" -> DataFieldType.TextBlob;
                case "BINARY" -> DataFieldType.Blob;
                default -> super.getMetadataFieldType(column);
            };
            default -> super.getMetadataFieldType(column);
        };
    }

    //  ● SQL errors
    /** Recognizes duplicate primary and unique keys reported by Firebird. */
    @Override
    public boolean isUniqueConstraintViolation(SQLException error) {
        return matchesSqlError(error, sql -> sql.getErrorCode() == 335544665 || sql.getErrorCode() == 335544349);
    }

    //  ● Properties
    /** Selects Firebird syntax during SQL scanning. */
    @Override
    public DbServerType serverType() {
        return DbServerType.Firebird;
    }
    /** Returns the conventional administrator name. */
    @Override
    public String superUser() {
        return "SYSDBA";
    }
    /** Uses generated identity columns for integer keys. */
    @Override
    public OidMode oidMode() {
        return OidMode.AutoInc;
    }
    /** Named generators are available independently of the selected key strategy. */
    @Override
    public boolean supportsGenerators() {
        return true;
    }
    /** Database creation requires suitable privileges on the server. */
    @Override
    public boolean canCreateDatabases() {
        return true;
    }

    //  ● SQL expressions
    /** Quotes a regular identifier using its catalog spelling. */
    @Override
    public String quoteName(String name) {
        checkIdentifier(name);
        return super.quoteName(name.toUpperCase(Locale.ROOT));
    }
    /** Jaybird returns an OffsetDateTime for TIMESTAMP WITH TIME ZONE. */
    @Override
    public String serverDateTimeSql() {
        return "SELECT CURRENT_TIMESTAMP AT TIME ZONE '+00:00' FROM RDB$DATABASE";
    }
    /** Resolves a table by its unquoted name. */
    @Override
    public String tableExistsSql() {
        return "SELECT RDB$RELATION_NAME FROM RDB$RELATIONS "
                + "WHERE RDB$RELATION_NAME = UPPER(:TableName) AND RDB$VIEW_BLR IS NULL";
    }
    /** Resolves a view by its unquoted name. */
    @Override
    public String viewExistsSql() {
        return "SELECT RDB$RELATION_NAME FROM RDB$RELATIONS "
                + "WHERE RDB$RELATION_NAME = UPPER(:ViewName) AND RDB$VIEW_BLR IS NOT NULL";
    }
    /** Locks matching rows and returns only the requested fields. */
    @Override
    public String selectRowsForUpdateSql(String tableName, String keyFieldName, List<String> fieldNames,
            int parameterCount) {
        return buildRowsForUpdateSql(tableName, keyFieldName, fieldNames, parameterCount,
                true, "", " WITH LOCK");
    }
    /** Locks the selected row for update. */
    @Override
    public String selectForUpdateSql(String tableName, String fieldName) {
        return lockingSelect(tableName, fieldName, "", " WITH LOCK");
    }

    //  ● SQL type definitions
    /** Returns the Unicode string type for text keys. */
    @Override
    public String nVarcharSql() {
        return "varchar";
    }
    /** Places the character set after the length clause. */
    @Override
    protected String nVarcharWithLengthSql(String lengthClause) {
        return super.nVarcharWithLengthSql(lengthClause) + " CHARACTER SET UTF8";
    }
    /** Returns the double precision floating point type. */
    @Override
    public String floatSql() {
        return "double precision";
    }
    /** Keeps the integer Boolean representation used by Tripous. */
    @Override
    public String boolSql() {
        return "smallint";
    }
    /** Distinguishes text from binary BLOBs. */
    @Override
    public String blobTextSql() {
        return "blob sub_type text";
    }
    /** Uses the database character set for text BLOBs. */
    @Override
    public String nBlobTextSql() {
        return blobTextSql();
    }
    /** Nullable fields require no additional clause. */
    @Override
    public String nullSql() {
        return "";
    }

    //  ● Table alterations
    /** Supports every direct alteration defined by Tripous. */
    @Override
    public EnumSet<AlterTableType> supportedAlterTableTypes() {
        return AlterTableType.all();
    }
    /** Firebird renames a column with ALTER COLUMN ... TO. */
    @Override
    public String renameColumnSql(String tableName, String columnName, String newColumnName) {
        return "ALTER TABLE " + quoteName(tableName) + " ALTER COLUMN " + quoteName(columnName)
                + " TO " + quoteName(newColumnName);
    }
    /** Uses ADD without COLUMN and removes whitespace left by an empty @NULL token. */
    @Override
    public String addColumnSql(String tableName, String columnDef) {
        checkSqlFragment(columnDef);
        return "ALTER TABLE " + quoteName(tableName) + " ADD " + replaceDataTypePlaceholders(columnDef).stripTrailing();
    }

    //  ● Key generation
    /** Reads the key produced by the INSERT in the caller's transaction. */
    @Override
    public long insertAndGetId(SqlStore store, SqlTransactionContext context, String sqlText,
                               SqlParams params, String tableName, String keyField) throws SQLException {
        if (tableName == null || tableName.isBlank()) {
            throw new IllegalArgumentException("A table name is required.");
        }
        checkIdentifier(keyField);
        String sql = SqlTextScanner.prepareForAppend(sqlText, serverType()) + "RETURNING " + keyField;
        Object id = store.executeScalar(context, sql, params);
        if (id == null) {
            throw new IllegalStateException("Insert did not return a generated key for table '" + tableName + "'.");
        }
        return Long.parseLong(id.toString().strip());
    }
    /** Advances a generator by one and returns its new value. */
    @Override
    public String nextIdByGeneratorSql(String generatorName) {
        checkIdentifier(generatorName);
        return "SELECT GEN_ID(" + generatorName + ", 1) FROM RDB$DATABASE";
    }
    /** Checks whether a generator exists in the configured database. */
    @Override
    public boolean generatorExists(JdbcConnectionSettings settings, String generatorName) throws SQLException {
        checkIdentifier(generatorName);
        try (var connection = openConnection(settings)) {
            return hasGenerator(connection, generatorName);
        }
    }
    /** Creates the sequence only if it is missing. */
    @Override
    public void createGenerator(JdbcConnectionSettings settings, String generatorName) throws SQLException {
        checkIdentifier(generatorName);
        try (var context = beginTransactionContext(settings)) {
            var connection = context.activeConnection();
            if (!hasGenerator(connection, generatorName)) {
                execute(connection, "CREATE SEQUENCE " + generatorName);
            }
            context.commit();
        }
    }
    /** Sets the last value of a named generator. */
    @Override
    public void setGeneratorTo(JdbcConnectionSettings settings, String generatorName, long value) throws SQLException {
        checkIdentifier(generatorName);
        try (var connection = openConnection(settings)) {
            execute(connection, "SET GENERATOR " + generatorName + " TO " + value);
        }
    }
    /** Restarts a single identity primary key or sets the conventional G_ generator. */
    @Override
    public void setTableGeneratorTo(JdbcConnectionSettings settings, String tableName, long value) throws SQLException {
        checkIdentifier(tableName);
        String sql = """
                SELECT TRIM(F.RDB$FIELD_NAME)
                FROM RDB$RELATION_CONSTRAINTS C
                JOIN RDB$INDEX_SEGMENTS S ON S.RDB$INDEX_NAME = C.RDB$INDEX_NAME
                JOIN RDB$RELATION_FIELDS F ON F.RDB$RELATION_NAME = C.RDB$RELATION_NAME
                    AND F.RDB$FIELD_NAME = S.RDB$FIELD_NAME
                WHERE C.RDB$RELATION_NAME = :TableName AND C.RDB$CONSTRAINT_TYPE = 'PRIMARY KEY'
                    AND F.RDB$IDENTITY_TYPE IS NOT NULL
                    AND (SELECT COUNT(*) FROM RDB$INDEX_SEGMENTS K WHERE K.RDB$INDEX_NAME = C.RDB$INDEX_NAME) = 1
                """;
        try (var context = beginTransactionContext(settings)) {
            var connection = context.activeConnection();
            var params = new SqlParams().add("TableName", tableName.toUpperCase(Locale.ROOT));
            if (scalar(connection, sql, params) instanceof String field) {
                execute(connection, "ALTER TABLE " + tableName + " ALTER COLUMN " + quoteName(field)
                        + " RESTART WITH " + Math.incrementExact(value));
            } else {
                execute(connection, "SET GENERATOR G_" + tableName + " TO " + value);
            }
            context.commit();
        }
    }

    //  ● Database administration
    /** Preserves the server-side alias, absolute path or drive letter. */
    @Override
    public String getDatabaseName(JdbcConnectionSettings settings) {
        String url = settings.url();
        int slash = url.indexOf('/', prefix.length());
        if (!url.startsWith(prefix) || slash < 0 || url.contains("?")) {
            throw new IllegalArgumentException("Expected a Firebird network URL with separate JDBC properties.");
        }
        return url.substring(slash + 1);
    }
    /** Keeps normal opens and existence checks independent of Jaybird's automatic creation option. */
    @Override
    public JdbcConnectionSettings normalizeConnectionString(JdbcConnectionSettings settings) {
        if (getDatabaseName(settings).isBlank()) {
            throw new IllegalArgumentException("A database name is required.");
        }
        var props = settings.properties();
        props.keySet().removeIf(key -> "createDatabaseIfNotExist".equalsIgnoreCase(key.toString()));
        props.setProperty("createDatabaseIfNotExist", "false");
        return new JdbcConnectionSettings(settings.url(), props);
    }
    /** Creates a database only after a file-open failure. Never requests replacement of an existing file. */
    @Override
    public boolean createDatabase(JdbcConnectionSettings settings) throws SQLException {
        var normalized = normalizeConnectionString(settings);
        try (var existing = openConnection(normalized)) {
            return false;
        } catch (SQLException ex) {
            if (!hasError(ex, openFileError)) {
                throw ex;
            }
        }
        var props = normalized.properties();
        props.keySet().removeIf(key -> {
            String name = key.toString().toLowerCase(Locale.ROOT);
            return name.endsWith("@create") || name.equals("overwrite") || name.equals("isc_dpb_overwrite");
        });
        props.setProperty("createDatabaseIfNotExist", "true");
        props.setProperty("overwrite@create", "0");
        props.setProperty("page_size@create", "32768");
        props.setProperty("force_write@create", "1");
        props.setProperty("set_db_charset@create", props.getProperty("encoding", "UTF8"));
        try (var created = java.sql.DriverManager.getConnection(normalized.url(), props)) {
            // Only this connection may create the database.
        } catch (SQLException ex) {
            if ((hasError(ex, createFileError) || hasError(ex, databaseOrFileExists)) && canConnect(normalized)) {
                return false;
            }
            throw ex;
        }
        if (!waitUntilDatabaseReady(normalized, 10, 1000)) {
            throw new SQLException("The new Firebird database did not accept a connection.");
        }
        return true;
    }
}
