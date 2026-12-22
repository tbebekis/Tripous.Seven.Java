/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;

/** Oracle Thin access using sequences for Tripous integer keys. */
public final class SqlProviderOracle extends SqlProvider {
    private static final int nameAlreadyUsed = 955;
    private static final String owner = "SYS_CONTEXT('USERENV', 'CURRENT_SCHEMA')";

    //  ● Private methods
    /** Changes only the attributes specified in the Oracle MODIFY clause. */
    private String modifyColumnSql(String tableName, String columnName, String definition) {
        return "ALTER TABLE " + quoteName(tableName) + " MODIFY (" + quoteName(columnName) + " " + definition + ")";
    }
    /** Isolates Oracle's implicit DDL commits from any active application transaction. */
    private void executeSequenceDdl(JdbcConnectionSettings settings, String sql) throws SQLException {
        try (var connection = openConnection(settings);
             var command = createCommand(connection, sql, new SqlParams())) {
            command.statement().executeUpdate();
        }
    }
    /** Retains unconstrained, fractional and high precision NUMBERs as decimals. */
    private static Class<?> numberType(ResultSetMetaData metadata, int index) throws SQLException {
        int precision = metadata.getPrecision(index);
        if (metadata.getScale(index) == 0 && precision > 0 && precision <= 19) {
            return precision <= 9 ? Integer.class : Long.class;
        }
        return BigDecimal.class;
    }
    /** Checks integer bounds before the loader can fall back to value-based inference. */
    private static Object readNumber(ResultSet rows, int index, ResultSetMetaData metadata) throws SQLException {
        BigDecimal value = rows.getBigDecimal(index);
        if (value == null) {
            return null;
        }
        Class<?> type = numberType(metadata, index);
        if (type == Integer.class) {
            return value.intValueExact();
        }
        if (type == Long.class) {
            return value.longValueExact();
        }
        return value;
    }

    //  ● Construction
    /** Creates a stateless Oracle provider. */
    public SqlProviderOracle() {
    }

    //  ● Database metadata
    /** Infers the logical type of a missing field definition from a physical column. */
    @Override
    DataFieldType getMetadataFieldType(DbMetaColumn column) {
        String type = column.dataType().strip().toUpperCase(Locale.ROOT);
        if (type.startsWith("TIMESTAMP(") && type.endsWith(")")) {
            type = "TIMESTAMP";
        }
        return switch (type) {
            case "NUMBER" -> {
                int precision = column.precision();
                int scale = column.scale();
                if (scale == 0 && precision >= 1 && precision <= 9) {
                    yield DataFieldType.Integer;
                }
                if (scale == 0 && precision >= 10 && precision <= 19) {
                    yield DataFieldType.Int64;
                }
                if (precision >= 1 && precision <= 28 && scale >= 0 && scale <= 28) {
                    yield DataFieldType.Decimal;
                }
                yield super.getMetadataFieldType(column);
            }
            case "BINARY_FLOAT", "BINARY_DOUBLE" -> DataFieldType.Double;
            case "CHAR", "NCHAR", "VARCHAR2", "NVARCHAR2" -> DataFieldType.String;
            case "CLOB", "NCLOB" -> DataFieldType.TextBlob;
            case "RAW", "BLOB" -> DataFieldType.Blob;
            case "DATE", "TIMESTAMP" -> DataFieldType.DateTime;
            default -> super.getMetadataFieldType(column);
        };
    }

    //  ● SQL errors
    /** Recognizes duplicate primary and unique keys reported by Oracle. */
    @Override
    public boolean isUniqueConstraintViolation(SQLException error) {
        return matchesSqlError(error, sql -> sql.getErrorCode() == 1);
    }

    //  ● Properties
    /** Selects Oracle syntax during SQL scanning. */
    @Override
    public DbServerType serverType() {
        return DbServerType.Oracle;
    }
    /** Returns the Tripous strategy for integer keys. */
    @Override
    public OidMode oidMode() {
        return OidMode.Generator;
    }
    /** Named generators are available independently of the selected key strategy. */
    @Override
    public boolean supportsGenerators() {
        return true;
    }
    /** Tripous uses Oracle sequences even when identity DDL is available. */
    @Override
    public boolean supportsAutoIncFields() {
        return false;
    }

    //  ● SQL expressions
    /** Quotes Oracle identifiers using the conventional uppercase spelling. */
    @Override
    public String quoteName(String name) {
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("An object name is required.");
        }
        return super.quoteName(name.toUpperCase(Locale.ROOT));
    }
    /** Uses an explicit Oracle date mask independent of the session date format. */
    @Override
    public String qsDate(LocalDate value) {
        return "TO_DATE(" + super.qsDate(value) + ", 'YYYY-MM-DD')";
    }
    /** Uses an explicit Oracle date and time mask with a 24-hour clock. */
    @Override
    public String qsDateTime(LocalDateTime value) {
        return "TO_DATE(" + super.qsDateTime(value) + ", 'YYYY-MM-DD HH24:MI:SS')";
    }
    /** Reads the UTC server timestamp without a session time zone conversion. */
    @Override
    public String serverDateTimeSql() {
        return "SELECT SYS_EXTRACT_UTC(SYSTIMESTAMP) FROM DUAL";
    }
    /** Checks tables in the current schema, which may differ from the login user. */
    @Override
    public String tableExistsSql() {
        return "SELECT 1 FROM ALL_TABLES WHERE OWNER = " + owner + " AND TABLE_NAME = UPPER(:TableName)";
    }
    /** Checks views in the current schema. */
    @Override
    public String viewExistsSql() {
        return "SELECT 1 FROM ALL_VIEWS WHERE OWNER = " + owner + " AND VIEW_NAME = UPPER(:ViewName)";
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
    /** Returns the Oracle query for reading a row for update. */
    @Override
    public String selectForUpdateSql(String tableName, String fieldName) {
        return lockingSelect(tableName, fieldName, "", " FOR UPDATE");
    }

    //  ● SQL type definitions
    /** Represents a signed 64-bit key. */
    @Override
    public String int64Sql() {
        return "number(19,0)";
    }
    /** Returns the Unicode string type for text keys. */
    @Override
    public String nVarcharSql() {
        return "nvarchar2";
    }
    /** Returns the database character set string type. */
    @Override
    public String varcharSql() {
        return "varchar2";
    }
    /** Returns the large text type. */
    @Override
    public String blobTextSql() {
        return "clob";
    }
    /** Returns the national character set large text type. */
    @Override
    public String nBlobTextSql() {
        return "nclob";
    }

    //  ● Table alterations
    /** Supports every direct alteration defined by Tripous. Oracle implicitly commits DDL. */
    @Override
    public EnumSet<AlterTableType> supportedAlterTableTypes() {
        return AlterTableType.all();
    }
    /** Adds a column using Oracle ADD syntax and portable type tokens. */
    @Override
    public String addColumnSql(String tableName, String columnDef) {
        checkSqlFragment(columnDef);
        return "ALTER TABLE " + quoteName(tableName) + " ADD " + replaceDataTypePlaceholders(columnDef);
    }
    /** Drops a column using the explicit COLUMN keyword. */
    @Override
    public String dropColumnSql(String tableName, String columnName) {
        return "ALTER TABLE " + quoteName(tableName) + " DROP COLUMN " + quoteName(columnName);
    }
    /** Changes the type declaration while preserving the existing nullability and default. */
    @Override
    public String setColumnLengthSql(String tableName, String columnName, String dataType,
                                     String required, String defaultExpression) {
        checkSqlFragment(dataType);
        return modifyColumnSql(tableName, columnName, replaceDataTypePlaceholders(dataType));
    }
    /** Requires a value without restating the type. */
    @Override
    public String setNotNullSql(String tableName, String columnName, String dataType) {
        return modifyColumnSql(tableName, columnName, "NOT NULL");
    }
    /** Allows nulls without restating the type. */
    @Override
    public String dropNotNullSql(String tableName, String columnName, String dataType) {
        return modifyColumnSql(tableName, columnName, "NULL");
    }
    /** Changes the default to an application-authored SQL expression. */
    @Override
    public String setColumnDefaultSql(String tableName, String columnName, String defaultExpression) {
        checkSqlFragment(defaultExpression);
        return modifyColumnSql(tableName, columnName, "DEFAULT " + defaultExpression);
    }
    /** Oracle represents a removed default as an explicit DEFAULT NULL. */
    @Override
    public String dropColumnDefaultSql(String tableName, String columnName) {
        return modifyColumnSql(tableName, columnName, "DEFAULT NULL");
    }

    //  ● Key generation
    /** Advances the sequence on the caller's connection. Rollback does not restore its value. */
    @Override
    public String nextIdByGeneratorSql(String generatorName) {
        checkIdentifier(generatorName);
        return "SELECT " + quoteName(generatorName) + ".NEXTVAL FROM DUAL";
    }
    /** Looks up a sequence in the current schema. */
    @Override
    public boolean generatorExists(JdbcConnectionSettings settings, String generatorName) throws SQLException {
        checkIdentifier(generatorName);
        String sql = "SELECT 1 FROM ALL_SEQUENCES WHERE SEQUENCE_OWNER = " + owner + " AND SEQUENCE_NAME = UPPER(:Name)";
        try (var connection = openConnection(settings);
             var command = createCommand(connection, sql, new SqlParams().add("Name", generatorName));
             var rows = command.statement().executeQuery()) {
            return rows.next();
        }
    }
    /** Accepts a concurrent creation only if the existing object is a sequence. */
    @Override
    public void createGenerator(JdbcConnectionSettings settings, String generatorName) throws SQLException {
        if (generatorExists(settings, generatorName)) {
            return;
        }
        try {
            executeSequenceDdl(settings, "CREATE SEQUENCE " + quoteName(generatorName));
        } catch (SQLException ex) {
            if (ex.getErrorCode() != nameAlreadyUsed || !generatorExists(settings, generatorName)) {
                throw ex;
            }
        }
    }
    /** Restarts the sequence at the successor of the supplied last value. */
    @Override
    public void setGeneratorTo(JdbcConnectionSettings settings, String generatorName, long value) throws SQLException {
        checkIdentifier(generatorName);
        long next = Math.incrementExact(value);
        executeSequenceDdl(settings, "ALTER SEQUENCE " + quoteName(generatorName) + " RESTART START WITH " + next);
    }
    /** Leaves tables without a conventional G_ sequence unchanged. */
    @Override
    public void setTableGeneratorTo(JdbcConnectionSettings settings, String tableName, long value) throws SQLException {
        checkIdentifier(tableName);
        String generatorName = "G_" + tableName;
        if (generatorExists(settings, generatorName)) {
            setGeneratorTo(settings, generatorName, value);
        }
    }

    //  ● JDBC settings
    /** Requests standard JDBC timestamp objects for scalar results without modifying cached settings. */
    @Override
    public JdbcConnectionSettings normalizeConnectionString(JdbcConnectionSettings settings) {
        if (!settings.url().startsWith("jdbc:oracle:thin:@")) {
            throw new IllegalArgumentException("Expected an Oracle Thin JDBC URL.");
        }
        var props = settings.properties();
        props.putIfAbsent("oracle.jdbc.J2EE13Compliant", "true");
        return new JdbcConnectionSettings(settings.url(), props);
    }

    //  ● Result columns
    /** Uses declared Oracle types even when a query returns no rows. */
    @Override
    Class<?> resultColumnType(ResultSetMetaData metadata, int index) throws SQLException {
        return switch (metadata.getColumnTypeName(index).toUpperCase(Locale.ROOT)) {
            case "NUMBER" -> numberType(metadata, index);
            case "BINARY_FLOAT", "BINARY_DOUBLE" -> Double.class;
            case "DATE", "TIMESTAMP" -> LocalDateTime.class;
            case "CLOB", "NCLOB", "LONG" -> String.class;
            case "RAW", "BLOB", "LONG RAW" -> byte[].class;
            default -> super.resultColumnType(metadata, index);
        };
    }
    /** Materializes LOBs and LONGs before advancing the cursor and preserves the time in Oracle DATE. */
    @Override
    Object readColumnValue(ResultSet rows, int index) throws SQLException {
        var metadata = rows.getMetaData();
        return switch (metadata.getColumnTypeName(index).toUpperCase(Locale.ROOT)) {
            case "NUMBER" -> readNumber(rows, index, metadata);
            case "DATE", "TIMESTAMP" -> {
                var value = rows.getTimestamp(index);
                yield value == null ? null : value.toLocalDateTime();
            }
            case "CLOB", "LONG" -> rows.getString(index);
            case "NCLOB" -> rows.getNString(index);
            case "RAW", "BLOB", "LONG RAW" -> rows.getBytes(index);
            case "BINARY_FLOAT", "BINARY_DOUBLE" -> {
                double value = rows.getDouble(index);
                yield rows.wasNull() ? null : value;
            }
            default -> super.readColumnValue(rows, index);
        };
    }
}
