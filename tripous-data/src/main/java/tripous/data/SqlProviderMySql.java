/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

import java.math.BigInteger;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import java.sql.Types;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;

/** MySQL database access through Connector/J and the standard JDBC API. */
public final class SqlProviderMySql extends SqlProvider {
    private static final String prefix = "jdbc:mysql://";
    private static final int unknownDatabase = 1049;
    private static final int databaseExistsError = 1007;

    //  ● Private methods
    /** Expands portable types in the replacement definition required by MODIFY COLUMN. */
    private String modifyColumnSql(String tableName, String columnName, String definition) {
        return "ALTER TABLE " + quoteName(tableName) + " MODIFY COLUMN " + quoteName(columnName)
                + " " + replaceDataTypePlaceholders(definition).stripTrailing();
    }
    /** Locates the encoded database name in the adapter URL. Driver options belong in properties. */
    private static int databaseStart(String url) {
        int slash = url.indexOf('/', prefix.length());
        if (!url.startsWith(prefix) || slash < 0 || url.contains("?") || url.contains("#")) {
            throw new IllegalArgumentException("Expected a MySQL network URL with separate JDBC properties.");
        }
        return slash + 1;
    }

    //  ● Construction
    /** Creates a stateless MySQL provider. */
    public SqlProviderMySql() {
    }

    //  ● Database metadata
    /** Client-side Connector/J statements execute a query to discover metadata. Require server preparation here. */
    @Override
    JdbcConnectionSettings selectSchemaSettings(JdbcConnectionSettings settings) {
        var properties = settings.properties();
        properties.setProperty("useServerPrepStmts", "true");
        properties.setProperty("emulateUnsupportedPstmts", "false");
        return new JdbcConnectionSettings(settings.url(), properties);
    }
    /** Infers the logical type of a missing field definition from a physical column. */
    @Override
    DataFieldType getMetadataFieldType(DbMetaColumn column) {
        String declaration = column.dataType().strip().toLowerCase(Locale.ROOT);
        String type = declaration.split("[( ]", 2)[0];
        boolean unsigned = declaration.contains(" unsigned");
        return switch (type) {
            case "tinyint", "smallint", "mediumint" -> DataFieldType.Integer;
            case "int", "integer" -> unsigned ? DataFieldType.Int64 : DataFieldType.Integer;
            case "bigint" -> unsigned ? super.getMetadataFieldType(column) : DataFieldType.Int64;
            case "char", "varchar" -> DataFieldType.String;
            case "float", "double", "real" -> DataFieldType.Double;
            case "decimal", "numeric" -> column.precision() <= 28
                    ? DataFieldType.Decimal : super.getMetadataFieldType(column);
            case "date" -> DataFieldType.Date;
            case "datetime", "timestamp" -> DataFieldType.DateTime;
            case "binary", "varbinary", "tinyblob", "blob", "mediumblob", "longblob" -> DataFieldType.Blob;
            case "tinytext", "text", "mediumtext", "longtext" -> DataFieldType.TextBlob;
            default -> super.getMetadataFieldType(column);
        };
    }

    //  ● SQL errors
    /** Recognizes duplicate primary and unique keys reported by MySQL. */
    @Override
    public boolean isUniqueConstraintViolation(SQLException error) {
        return matchesSqlError(error, sql -> sql.getErrorCode() == 1062);
    }

    //  ● Properties
    /** Selects MySQL syntax during SQL scanning. */
    @Override
    public DbServerType serverType() {
        return DbServerType.MySql;
    }
    /** Returns the conventional administrator name. */
    @Override
    public String superUser() {
        return "root";
    }
    /** Returns the Tripous strategy for integer keys. */
    @Override
    public OidMode oidMode() {
        return OidMode.AutoInc;
    }
    /** Database creation requires suitable privileges on the server. */
    @Override
    public boolean canCreateDatabases() {
        return true;
    }

    //  ● SQL expressions
    /** Concatenates expressions independently of the server SQL mode. */
    @Override
    public String concat(String... parts) {
        return "CONCAT(" + String.join(", ", parts) + ")";
    }
    /** Returns the UTC clock with microsecond precision. */
    @Override
    public String serverDateTimeSql() {
        return "SELECT UTC_TIMESTAMP(6)";
    }
    /** Checks for a base table in the current database. */
    @Override
    public String tableExistsSql() {
        return "SELECT TABLE_NAME FROM INFORMATION_SCHEMA.TABLES "
                + "WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = :TableName AND TABLE_TYPE = 'BASE TABLE'";
    }
    /** Checks for a view in the current database. */
    @Override
    public String viewExistsSql() {
        return "SELECT TABLE_NAME FROM INFORMATION_SCHEMA.VIEWS "
                + "WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = :ViewName";
    }
    /** Returns the opening delimiter for object names. */
    @Override
    public String objectStartDelimiter() {
        return "`";
    }
    /** Returns the closing delimiter for object names. */
    @Override
    public String objectEndDelimiter() {
        return "`";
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
                true, "", " FOR UPDATE");
    }
    /** Returns the MySql query for reading a row for update. */
    @Override
    public String selectForUpdateSql(String tableName, String fieldName) {
        return lockingSelect(tableName, fieldName, "", " FOR UPDATE");
    }

    //  ● SQL type definitions
    /** Returns the identity modifier for an explicitly typed integer. */
    @Override
    public String autoIncSql() {
        return "auto_increment";
    }
    /** Returns the Unicode string type for text keys. */
    @Override
    public String nVarcharSql() {
        return "varchar";
    }
    /** Places the character set after the length clause. */
    @Override
    protected String nVarcharWithLengthSql(String lengthClause) {
        return super.nVarcharWithLengthSql(lengthClause) + " CHARACTER SET utf8mb4";
    }
    /** Returns the double precision floating point type. */
    @Override
    public String floatSql() {
        return "double";
    }
    /** Stores local date and time values without session time zone conversion. */
    @Override
    public String dateTimeSql() {
        return "datetime";
    }
    /** Preserves the Tripous integer Boolean representation. */
    @Override
    public String boolSql() {
        return "tinyint";
    }
    /** Returns the binary large object type. */
    @Override
    public String blobSql() {
        return "longblob";
    }
    /** Returns the text large object type. */
    @Override
    public String blobTextSql() {
        return "longtext";
    }
    /** Uses full Unicode for large text fields. */
    @Override
    public String nBlobTextSql() {
        return "longtext CHARACTER SET utf8mb4";
    }

    //  ● Table alterations
    /** Supports every direct alteration defined by Tripous. */
    @Override
    public EnumSet<AlterTableType> supportedAlterTableTypes() {
        return AlterTableType.all();
    }
    /** Restates nullability and default. Include any other attributes to retain in dataType. */
    @Override
    public String setColumnLengthSql(String tableName, String columnName, String dataType,
                                     String required, String defaultExpression) {
        checkSqlFragment(dataType);
        String definition = dataType;
        if (required != null && !required.isBlank()) {
            definition += " " + required;
        }
        if (defaultExpression != null && !defaultExpression.isBlank()) {
            definition += " DEFAULT " + defaultExpression;
        }
        return modifyColumnSql(tableName, columnName, definition);
    }
    /** Requires a value. Include the default and any other attributes to retain in dataType. */
    @Override
    public String setNotNullSql(String tableName, String columnName, String dataType) {
        checkSqlFragment(dataType);
        return modifyColumnSql(tableName, columnName, dataType + " NOT NULL");
    }
    /** Allows nulls. Include the default and any other attributes to retain in dataType. */
    @Override
    public String dropNotNullSql(String tableName, String columnName, String dataType) {
        checkSqlFragment(dataType);
        return modifyColumnSql(tableName, columnName, dataType + " NULL");
    }
    /** Removes the unique index implementing the constraint. */
    @Override
    public String dropUniqueConstraintSql(String tableName, String constraintName) {
        return dropIndexSql(tableName, constraintName);
    }
    /** Removes the foreign key by name without dropping its supporting index. */
    @Override
    public String dropForeignKeySql(String tableName, String constraintName) {
        return "ALTER TABLE " + quoteName(tableName) + " DROP FOREIGN KEY " + quoteName(constraintName);
    }
    /** Identifies an index within its table. */
    @Override
    public String dropIndexSql(String tableName, String indexName) {
        return "ALTER TABLE " + quoteName(tableName) + " DROP INDEX " + quoteName(indexName);
    }

    //  ● Key generation
    /** Reads the generated key on the connection that executed the INSERT. */
    @Override
    public String lastIdSql(String tableName) {
        return "SELECT LAST_INSERT_ID()";
    }
    /** Runs ALTER TABLE on a separate connection because MySQL implicitly commits DDL. */
    @Override
    public void setTableGeneratorTo(JdbcConnectionSettings settings, String tableName, long value) throws SQLException {
        if (value < 0) {
            throw new IllegalArgumentException("The last generated value must be nonnegative.");
        }
        long next = Math.incrementExact(value);
        String table = quoteName(tableName);
        String sql = """
                SELECT 1 FROM INFORMATION_SCHEMA.COLUMNS
                WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = :TableName AND EXTRA LIKE '%auto_increment%'
                """;
        try (var connection = openConnection(settings)) {
            try (var check = createCommand(connection, sql, new SqlParams().add("TableName", tableName));
                 var rows = check.statement().executeQuery()) {
                if (!rows.next()) {
                    throw new IllegalStateException("No AUTO_INCREMENT column was found for table '" + tableName + "'.");
                }
            }
            String alter = "ALTER TABLE " + table + " AUTO_INCREMENT = " + next;
            try (var command = createCommand(connection, alter, new SqlParams())) {
                command.statement().executeUpdate();
            }
        }
    }

    //  ● Database administration
    /** Returns the database name decoded from the adapter URL. */
    @Override
    public String getDatabaseName(JdbcConnectionSettings settings) {
        String url = settings.url();
        return URLDecoder.decode(url.substring(databaseStart(url)), StandardCharsets.UTF_8);
    }
    /** Keeps database creation explicit and treats TINYINT(1) as an integer unless requested otherwise. */
    @Override
    public JdbcConnectionSettings normalizeConnectionString(JdbcConnectionSettings settings) {
        databaseStart(settings.url());
        var props = settings.properties();
        props.setProperty("createDatabaseIfNotExist", "false");
        props.putIfAbsent("tinyInt1isBit", "false");
        // Connector/J expects a Java encoding name for the MySQL utf8mb4 character set.
        if ("utf8mb4".equalsIgnoreCase(props.getProperty("characterEncoding"))) {
            props.setProperty("characterEncoding", "UTF-8");
        }
        return new JdbcConnectionSettings(settings.url(), props);
    }
    /** Creates only an unknown database and retains all connection options on the server-only URL. */
    @Override
    public boolean createDatabase(JdbcConnectionSettings settings) throws SQLException {
        String name = getDatabaseName(settings);
        if (name.isBlank()) {
            throw new IllegalArgumentException("A database name is required.");
        }
        try (var existing = openConnection(settings)) {
            return false;
        } catch (SQLException ex) {
            if (ex.getErrorCode() != unknownDatabase) {
                throw ex;
            }
        }
        String server = settings.url().substring(0, databaseStart(settings.url()));
        String sql = "CREATE DATABASE " + quoteName(name) + " CHARACTER SET utf8mb4";
        try (var connection = openConnection(new JdbcConnectionSettings(server, settings.properties()));
             var command = createCommand(connection, sql, new SqlParams())) {
            try {
                command.statement().executeUpdate();
            } catch (SQLException ex) {
                if (ex.getErrorCode() == databaseExistsError) {
                    return false;
                }
                throw ex;
            }
        }
        if (!waitUntilDatabaseReady(settings, 10, 1000)) {
            throw new SQLException("The new MySQL database did not accept a connection.");
        }
        return true;
    }

    //  ● Result columns
    /** Preserves the full unsigned range even for empty results and small initial values. */
    @Override
    Class<?> resultColumnType(ResultSetMetaData metadata, int index) throws SQLException {
        int type = metadata.getColumnType(index);
        if (type == Types.INTEGER && Long.class.getName().equals(metadata.getColumnClassName(index))) {
            return Long.class;
        }
        if (type == Types.BIGINT && BigInteger.class.getName().equals(metadata.getColumnClassName(index))) {
            return BigInteger.class;
        }
        return super.resultColumnType(metadata, index);
    }
}
