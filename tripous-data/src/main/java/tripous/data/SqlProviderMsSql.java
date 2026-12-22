/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

import java.sql.SQLException;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;

/** Microsoft SQL Server database access through the standard JDBC API. */
public final class SqlProviderMsSql extends SqlProvider {
    private static final int cannotOpenDatabase = 4060;
    private static final int databaseAlreadyExists = 1801;

    //  ● Private methods
    /** Quotes a value embedded in a Unicode SQL Server literal. */
    private static String quoteUnicodeLiteral(String value) {
        return "N'" + value.replace("'", "''") + "'";
    }
    /** Restates the type and nullability together as required by ALTER COLUMN. */
    private String alterColumnSql(String tableName, String columnName, String dataType, String required) {
        checkSqlFragment(dataType);
        checkSqlFragment(required);
        return "ALTER TABLE " + quoteName(tableName) + " ALTER COLUMN " + quoteName(columnName) + " "
                + replaceDataTypePlaceholders(dataType) + " " + replaceDataTypePlaceholders(required);
    }

    //  ● Construction
    /** Creates a stateless SQL Server provider. */
    public SqlProviderMsSql() {
    }

    //  ● Database metadata
    /** Infers the logical type of a missing field definition from a physical column. */
    @Override
    DataFieldType getMetadataFieldType(DbMetaColumn column) {
        String type = column.dataType().strip().toLowerCase(Locale.ROOT);
        return switch (type) {
            case "tinyint", "smallint", "int", "integer" -> DataFieldType.Integer;
            case "bigint" -> DataFieldType.Int64;
            case "bit" -> DataFieldType.Boolean;
            case "char", "nchar" -> DataFieldType.String;
            case "varchar", "nvarchar" -> column.sizeInChars() < 0 ? DataFieldType.TextBlob : DataFieldType.String;
            case "text", "ntext" -> DataFieldType.TextBlob;
            case "float", "real" -> DataFieldType.Double;
            case "decimal", "numeric" -> column.precision() <= 28
                    ? DataFieldType.Decimal : super.getMetadataFieldType(column);
            case "money", "smallmoney" -> DataFieldType.Decimal;
            case "date" -> DataFieldType.Date;
            case "datetime", "datetime2", "smalldatetime" -> DataFieldType.DateTime;
            case "binary", "varbinary", "image", "timestamp", "rowversion" -> DataFieldType.Blob;
            default -> super.getMetadataFieldType(column);
        };
    }

    //  ● SQL errors
    /** Recognizes duplicate primary and unique keys reported by SQL Server. */
    @Override
    public boolean isUniqueConstraintViolation(SQLException error) {
        return matchesSqlError(error, sql -> sql.getErrorCode() == 2601 || sql.getErrorCode() == 2627);
    }

    //  ● Properties
    /** Selects SQL Server syntax during SQL scanning. */
    @Override
    public DbServerType serverType() {
        return DbServerType.MsSql;
    }
    /** Returns the conventional administrator name. */
    @Override
    public String superUser() {
        return "sa";
    }
    /** Returns the product name for display. */
    @Override
    public String description() {
        return "Microsoft SQL Server";
    }
    /** Database creation requires suitable privileges on the server. */
    @Override
    public boolean canCreateDatabases() {
        return true;
    }
    /** Returns the Tripous strategy for integer keys. */
    @Override
    public OidMode oidMode() {
        return OidMode.AutoInc;
    }

    //  ● SQL expressions
    /** Joins SQL expressions with the SQL Server concatenation operator. */
    @Override
    public String concat(String... parts) {
        return String.join(" + ", parts);
    }
    /** Returns the SQL Server clock in UTC. */
    @Override
    public String serverDateTimeSql() {
        return "SELECT SYSUTCDATETIME()";
    }
    /** Resolves a user table as a single identifier in the current database. */
    @Override
    public String tableExistsSql() {
        return "SELECT 1 WHERE OBJECT_ID(QUOTENAME(:TableName), N'U') IS NOT NULL";
    }
    /** Resolves a view as a single identifier in the current database. */
    @Override
    public String viewExistsSql() {
        return "SELECT 1 WHERE OBJECT_ID(QUOTENAME(:ViewName), N'V') IS NOT NULL";
    }
    /** Returns the opening delimiter for object names. */
    @Override
    public String objectStartDelimiter() {
        return "[";
    }
    /** Returns the closing delimiter for object names. */
    @Override
    public String objectEndDelimiter() {
        return "]";
    }

    //  ● Locking
    /** Quotes object names while retaining the original parameter spelling. */
    @Override
    String lockingName(String name) {
        return quoteName(name);
    }
    /** Locks matching rows and returns only the requested fields. */
    @Override
    public String selectRowsForUpdateSql(String tableName, String keyFieldName, List<String> fieldNames,
            int parameterCount) {
        return buildRowsForUpdateSql(tableName, keyFieldName, fieldNames, parameterCount,
                true, " WITH (UPDLOCK, ROWLOCK)", "");
    }
    /** Returns the MsSql query for reading a row for update. */
    @Override
    public String selectForUpdateSql(String tableName, String fieldName) {
        return lockingSelect(tableName, fieldName, " WITH (UPDLOCK, ROWLOCK)", "");
    }

    //  ● SQL type definitions
    /** Returns the identity modifier for an explicitly typed integer. */
    @Override
    public String autoIncSql() {
        return "identity(1,1)";
    }
    /** Preserves the datetime declaration used by Tripous for C#. */
    @Override
    public String dateTimeSql() {
        return "datetime";
    }
    /** Stores portable Boolean fields as integers. */
    @Override
    public String boolSql() {
        return "int";
    }
    /** Returns the large binary type. */
    @Override
    public String blobSql() {
        return "varbinary(max)";
    }
    /** Returns the large text type. */
    @Override
    public String blobTextSql() {
        return "varchar(max)";
    }
    /** Returns the large Unicode text type. */
    @Override
    public String nBlobTextSql() {
        return "nvarchar(max)";
    }

    //  ● Table alterations
    /** Supports every direct alteration defined by Tripous. */
    @Override
    public EnumSet<AlterTableType> supportedAlterTableTypes() {
        return AlterTableType.all();
    }
    /** Passes the qualified old name and the unqualified new name to sp_rename. */
    @Override
    public String renameColumnSql(String tableName, String columnName, String newColumnName) {
        if (newColumnName == null || newColumnName.isBlank()) {
            throw new IllegalArgumentException("A new column name is required.");
        }
        String column = quoteName(tableName) + "." + quoteName(columnName);
        return "EXEC sys.sp_rename " + quoteUnicodeLiteral(column) + ", " + quoteUnicodeLiteral(newColumnName)
                + ", N'COLUMN'";
    }
    /** SQL Server uses ADD without the COLUMN keyword. */
    @Override
    public String addColumnSql(String tableName, String columnDef) {
        checkSqlFragment(columnDef);
        return "ALTER TABLE " + quoteName(tableName) + " ADD " + replaceDataTypePlaceholders(columnDef);
    }
    /** Drops a column after its dependent constraints have been removed. */
    @Override
    public String dropColumnSql(String tableName, String columnName) {
        return "ALTER TABLE " + quoteName(tableName) + " DROP COLUMN " + quoteName(columnName);
    }
    /** Changes the type and nullability. SQL Server manages defaults as separate constraints. */
    @Override
    public String setColumnLengthSql(String tableName, String columnName, String dataType,
                                     String required, String defaultExpression) {
        return alterColumnSql(tableName, columnName, dataType, required);
    }
    /** Requires a value using the supplied type declaration. */
    @Override
    public String setNotNullSql(String tableName, String columnName, String dataType) {
        return alterColumnSql(tableName, columnName, dataType, "NOT NULL");
    }
    /** Allows nulls using the supplied type declaration. */
    @Override
    public String dropNotNullSql(String tableName, String columnName, String dataType) {
        return alterColumnSql(tableName, columnName, dataType, "NULL");
    }
    /** Adds a default constraint with a server-generated name. */
    @Override
    public String setColumnDefaultSql(String tableName, String columnName, String defaultExpression) {
        checkSqlFragment(defaultExpression);
        return "ALTER TABLE " + quoteName(tableName) + " ADD DEFAULT " + defaultExpression
                + " FOR " + quoteName(columnName);
    }
    /** Looks up the actual default constraint name and drops it only if present. */
    @Override
    public String dropColumnDefaultSql(String tableName, String columnName) {
        String table = quoteName(tableName);
        if (columnName == null || columnName.isBlank()) {
            throw new IllegalArgumentException("A column name is required.");
        }
        return """
                DECLARE @ConstraintName sysname;
                SELECT @ConstraintName = D.name
                FROM sys.default_constraints AS D
                JOIN sys.columns AS C ON C.object_id = D.parent_object_id AND C.column_id = D.parent_column_id
                WHERE C.object_id = OBJECT_ID(%s, N'U') AND C.name = %s;
                IF @ConstraintName IS NOT NULL
                BEGIN
                    DECLARE @Sql nvarchar(max) = %s + QUOTENAME(@ConstraintName);
                    EXEC sys.sp_executesql @Sql;
                END""".formatted(quoteUnicodeLiteral(table), quoteUnicodeLiteral(columnName),
                quoteUnicodeLiteral("ALTER TABLE " + table + " DROP CONSTRAINT "));
    }
    /** Drops a standalone index from the named table. */
    @Override
    public String dropIndexSql(String tableName, String indexName) {
        return "DROP INDEX " + quoteName(indexName) + " ON " + quoteName(tableName);
    }

    //  ● Key generation
    /** Reads the identity in the INSERT scope, independently of any trigger identities. */
    @Override
    public long insertAndGetId(SqlStore store, SqlTransactionContext context, String sqlText,
                               SqlParams params, String tableName, String keyField) throws SQLException {
        if (tableName == null || tableName.isBlank() || sqlText == null || sqlText.isBlank()) {
            throw new IllegalArgumentException("A table name and INSERT statement are required.");
        }
        String batch = SqlTextScanner.prepareForAppend(sqlText, serverType())
                + ";SELECT CONVERT(bigint, SCOPE_IDENTITY())";
        Object id = store.executeBatchScalar(context, batch, params);
        if (!(id instanceof Long result)) {
            throw new IllegalStateException("Insert did not return a generated key for table '" + tableName + "'.");
        }
        return result;
    }
    /**
     * Passes the reseed value unchanged. New and truncated tables use it for the first row.
     * For populated tables and tables emptied by DELETE, SQL Server adds the identity increment.
     */
    @Override
    public void setTableGeneratorTo(JdbcConnectionSettings settings, String tableName, long value) throws SQLException {
        String sql = "DBCC CHECKIDENT (" + quoteUnicodeLiteral(quoteName(tableName)) + ", RESEED, " + value + ") WITH NO_INFOMSGS";
        try (var context = beginTransactionContext(settings)) {
            try (var command = createCommand(context.activeConnection(), sql, new SqlParams())) {
                command.statement().execute();
            }
            context.commit();
        }
    }

    //  ● Database administration
    /** Validates the network URL produced by the adapter. Options belong in JDBC properties. */
    @Override
    public JdbcConnectionSettings normalizeConnectionString(JdbcConnectionSettings settings) {
        if (!settings.url().startsWith("jdbc:sqlserver://") || settings.url().contains(";")) {
            throw new IllegalArgumentException("Expected a SQL Server URL with separate JDBC properties.");
        }
        return settings;
    }
    /** Reads the catalog from the JDBC properties without parsing the server address. */
    @Override
    public String getDatabaseName(JdbcConnectionSettings settings) {
        return normalizeConnectionString(settings).properties().getProperty("databaseName", "");
    }
    /** Creates a catalog through master on a separate auto-commit connection. */
    @Override
    public boolean createDatabase(JdbcConnectionSettings settings) throws SQLException {
        String name = getDatabaseName(settings);
        if (name.isBlank()) {
            throw new IllegalArgumentException("A database name is required.");
        }
        var props = settings.properties();
        for (String key : props.stringPropertyNames()) {
            if ("AttachDBFilename".equalsIgnoreCase(key) && !props.getProperty(key).isBlank()) {
                throw new IllegalArgumentException("Database creation does not support AttachDBFilename.");
            }
        }
        try (var existing = openConnection(settings)) {
            return false;
        } catch (SQLException ex) {
            if (ex.getErrorCode() != cannotOpenDatabase) {
                throw ex;
            }
        }
        props.setProperty("databaseName", "master");
        String sql = "CREATE DATABASE " + quoteName(name);
        try (var connection = openConnection(new JdbcConnectionSettings(settings.url(), props));
             var command = createCommand(connection, sql, new SqlParams())) {
            try {
                command.statement().executeUpdate();
            } catch (SQLException ex) {
                if (ex.getErrorCode() == databaseAlreadyExists) {
                    return false;
                }
                throw ex;
            }
        }
        if (!waitUntilDatabaseReady(settings, 10, 1000)) {
            throw new SQLException("The new SQL Server database did not accept a connection.");
        }
        return true;
    }
}
