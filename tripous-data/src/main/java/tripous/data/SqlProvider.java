/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import java.sql.Types;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.StringJoiner;
import java.util.TreeMap;
import java.util.function.Predicate;
import java.util.regex.Pattern;

/** Database-specific entry point for JDBC access. JDBC connections stay inside the data package. */
public abstract class SqlProvider {
    /** Prefix used by named parameters in Tripous SQL. */
    public static final char GlobalPrefix = ':';
    private static final DateTimeFormatter dateFormat = DateTimeFormatter.ofPattern("uuuu-MM-dd", Locale.ROOT);
    private static final DateTimeFormatter dateTimeFormat = DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm:ss", Locale.ROOT);
    private static final Pattern identifier = Pattern.compile("[\\p{L}_][\\p{L}\\p{Nd}_$]*");

    /** Driver SQL and the ordered occurrences to bind before execution. */
    record CommandPlan(String text, List<SqlParam> parameters) {
    }

    //  ● Private methods
    /** Rejects unsupported direct changes before generating SQL for the wrong dialect. */
    private void checkAlterTableType(AlterTableType type) {
        if (!supportsAlterTableType(type)) {
            throw new UnsupportedOperationException(name() + " does not support direct alteration " + type + ".");
        }
    }
    /** Requires an application-authored fragment, leaving its SQL syntax to the database. */
    static void checkSqlFragment(String text) {
        if (text == null || text.isBlank()) {
            throw new IllegalArgumentException("A SQL fragment is required.");
        }
    }
    /** Identifies characters that prevent a partial DDL token match. */
    private static boolean isTokenPart(char ch) {
        return Character.isLetterOrDigit(ch) || ch == '_' || ch == '$';
    }
    /** Validates and snapshots the configuration before any JDBC call. */
    private JdbcConnectionSettings settingsFor(DbConnectionInfo info) {
        synchronized (info) {
            if (info.dbServerType() != serverType()) {
                throw new IllegalArgumentException("Connection server type does not match " + name() + ".");
            }
            return info.jdbcConnectionSettings();
        }
    }

    /** Starts one transaction and releases the connection if initialization fails. */
    private SqlTransactionContext beginTransactionContext(JdbcConnectionSettings settings, IsolationLevel level)
            throws SQLException {
        var context = new SqlTransactionContext(openConnection(settings));
        try {
            context.beginTransaction(connection -> beginDbTransaction(connection, level));
            return context;
        } catch (SQLException | RuntimeException | Error ex) {
            context.close();
            throw ex;
        }
    }

    /** Validates all references before allocating a JDBC statement and releases it on failure. */
    private SqlCommand createCommandCore(Connection connection, String sqlText, SqlParams params,
                                         Integer commandTimeout) throws SQLException {
        var plan = prepareCommand(sqlText, params);
        var statement = connection.prepareStatement(plan.text());
        try {
            if (commandTimeout != null) {
                statement.setQueryTimeout(commandTimeout);
            }
            bindParameters(statement, plan.parameters());
            return new SqlCommand(plan.text(), plan.parameters(), statement);
        } catch (SQLException | RuntimeException | Error ex) {
            try {
                statement.close();
            } catch (SQLException | RuntimeException cleanup) {
                ex.addSuppressed(cleanup);
            }
            throw ex;
        }
    }
    /** JDBC numbers positional markers from one. */
    private void bindParameters(PreparedStatement statement, List<SqlParam> parameters) throws SQLException {
        for (int i = 0; i < parameters.size(); i++) {
            bindParameter(statement, i + 1, parameters.get(i));
        }
    }

    //  ● Construction
    /** Creates a stateless provider for a database server type. */
    protected SqlProvider() {
    }

    //  ● Database metadata
    /** Infers the logical type of a missing field definition from a physical column. */
    DataFieldType getMetadataFieldType(DbMetaColumn column) {
        throw new UnsupportedOperationException("Column '" + column.name() + "' uses unsupported " + description()
                + " type '" + column.dataType() + "' (precision " + column.precision() + ", scale " + column.scale() + ").");
    }

    //  ● SQL errors
    /** Tests JDBC errors, including chained exceptions and wrapped driver causes. */
    static boolean matchesSqlError(SQLException error, Predicate<SQLException> matches) {
        if (error != null) {
            for (Throwable cause : error) {
                if (cause instanceof SQLException sql && matches.test(sql)) {
                    return true;
                }
            }
        }
        return false;
    }
    /** Returns true only for a recognized duplicate primary or unique key. */
    public boolean isUniqueConstraintViolation(SQLException error) {
        return false;
    }

    //  ● Properties
    /** Returns the database server type handled by this provider. */
    public abstract DbServerType serverType();
    /** Returns the Tripous name of the server type. */
    public String name() {
        return serverType().name();
    }
    /** Returns the provider's display description. */
    public String description() {
        return name();
    }
    /** Returns the shared connection string adapter for this provider. */
    public DbConAdapter connectionStringAdapter() {
        return DbConAdapters.get(serverType());
    }
    /** Returns the conventional administrator name, or an empty string when unspecified. */
    public String superUser() {
        return "";
    }

    //  ● Connection strings
    /** Builds Tripous text suitable for DbConnectionInfo without opening a connection. */
    public String createConnectionString(String server, String database, String userName, String password) {
        return connectionStringAdapter().createConnectionString(server, database, userName, password);
    }

    //  ● Key generation capabilities
    /** Reports whether named generators are supported by this provider. */
    public boolean supportsGenerators() {
        return false;
    }
    /** Reports whether this provider supports generated integer fields. */
    public boolean supportsAutoIncFields() {
        return true;
    }
    /** Returns the integer key strategy selected by Tripous. */
    public OidMode oidMode() {
        return OidMode.None;
    }

    //  ● Table alteration capabilities
    /** Returns an independent set of supported direct alterations. */
    public EnumSet<AlterTableType> supportedAlterTableTypes() {
        return AlterTableType.none();
    }
    /** Returns whether every requested alteration is supported. An empty request always succeeds. */
    public boolean supportsAlterTableType(AlterTableType... types) {
        return supportedAlterTableTypes().containsAll(List.of(types));
    }

    //  ● Connections
    /** Opens the configured connection using a consistent snapshot of its server type and settings. */
    Connection openConnection(DbConnectionInfo info) throws SQLException {
        return openConnection(settingsFor(info));
    }
    /** Opens a fresh JDBC connection from native settings. The caller must close it. */
    Connection openConnection(JdbcConnectionSettings settings) throws SQLException {
        var normalized = normalizeConnectionString(settings);
        return DriverManager.getConnection(normalized.url(), normalized.properties());
    }
    /** Resolves runtime values without modifying the cached adapter output. */
    public JdbcConnectionSettings normalizeConnectionString(JdbcConnectionSettings settings) {
        return settings;
    }
    /** Allows providers to disable database creation for connectivity and version checks. */
    protected JdbcConnectionSettings settingsForCheck(JdbcConnectionSettings settings) {
        return settings;
    }
    /** Returns the database name before runtime path expansion. */
    public String getDatabaseName(DbConnectionInfo info) {
        return getDatabaseName(settingsFor(info));
    }
    /** Returns the declared database name, or an empty string when unavailable. */
    public String getDatabaseName(JdbcConnectionSettings settings) {
        return "";
    }

    //  ● SQL expressions
    /** Joins SQL expressions with the provider's concatenation operator. */
    public String concat(String... parts) {
        return String.join(" || ", parts);
    }
    /** Returns the opening delimiter of a quoted identifier. */
    public String objectStartDelimiter() {
        return "\"";
    }
    /** Returns the closing delimiter of a quoted identifier. */
    public String objectEndDelimiter() {
        return "\"";
    }
    /** Quotes one identifier, including any embedded closing delimiters. */
    public String quoteName(String name) {
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("An object name is required.");
        }
        String end = objectEndDelimiter();
        return objectStartDelimiter() + name.replace(end, end + end) + end;
    }
    /** Formats a date as a quoted SQL literal independently of the current locale. */
    public String qsDate(LocalDate value) {
        return "'" + dateFormat.format(value) + "'";
    }
    /** Formats only the date using the provider's date literal syntax. */
    public String qsDate(LocalDateTime value) {
        return qsDate(value.toLocalDate());
    }
    /** Preserves the supplied clock time and discards fractional seconds without rounding. */
    public String qsDateTime(LocalDateTime value) {
        return "'" + dateTimeFormat.format(value) + "'";
    }
    /** Applies a positive limit to a list query without its own outer limit. */
    public String applyRowLimit(String sqlText, int rowLimit) {
        return SqlTextScanner.applyLimit(sqlText, rowLimit, serverType());
    }

    //  ● SQL type definitions
    /** Returns only the primary key constraint, independent of type and value generation. */
    public String primaryKeySql() {
        return "primary key";
    }
    /** Returns the identity modifier following an explicit integer type. */
    public String autoIncSql() {
        return "generated by default as identity";
    }
    /** Returns the default SQL for @VARCHAR. */
    public String varcharSql() {
        return "varchar";
    }
    /** Returns the default SQL for @NVARCHAR. */
    public String nVarcharSql() {
        return "nvarchar";
    }
    /** Returns the default SQL for @INT64. */
    public String int64Sql() {
        return "bigint";
    }
    /** Returns the default SQL for @FLOAT. */
    public String floatSql() {
        return "float";
    }
    /** Returns the default SQL for @DECIMAL. */
    public String decimalSql() {
        return "decimal(18, 4)";
    }
    /** Returns the default SQL for @DATE. */
    public String dateSql() {
        return "date";
    }
    /** Returns the default SQL for @DATE_TIME. */
    public String dateTimeSql() {
        return "timestamp";
    }
    /** Returns the default SQL for @BOOL. */
    public String boolSql() {
        return "integer";
    }
    /** Returns the default SQL for @BLOB. */
    public String blobSql() {
        return "blob";
    }
    /** Returns the default SQL for @BLOB_TEXT. */
    public String blobTextSql() {
        return "text";
    }
    /** Returns the default SQL for @NBLOB_TEXT. */
    public String nBlobTextSql() {
        return "text";
    }
    /** Returns the default SQL for @NOT_NULL. */
    public String notNullSql() {
        return "not null";
    }
    /** Returns the default SQL for @NULL. */
    public String nullSql() {
        return "null";
    }
    /** Formats a decimal with explicit precision and scale. */
    protected String decimalWithArgsSql(String args) {
        return "decimal(" + args + ")";
    }
    /** Formats a Unicode string including the original length clause. */
    protected String nVarcharWithLengthSql(String lengthClause) {
        return nVarcharSql() + lengthClause;
    }
    /** Maps complete DDL tokens to the current provider's declarations. */
    protected Map<String, String> typeTokens() {
        return Map.ofEntries(
                Map.entry(SqlTypeTokens.CPRIMARY_KEY, primaryKeySql()),
                Map.entry(SqlTypeTokens.CAUTO_INC, autoIncSql()),
                Map.entry(SqlTypeTokens.CVARCHAR, varcharSql()),
                Map.entry(SqlTypeTokens.CNVARCHAR, nVarcharSql()),
                Map.entry(SqlTypeTokens.CINT64, int64Sql()),
                Map.entry(SqlTypeTokens.CFLOAT, floatSql()),
                Map.entry(SqlTypeTokens.CDECIMAL, decimalSql()),
                Map.entry(SqlTypeTokens.CDATE, dateSql()),
                Map.entry(SqlTypeTokens.CDATE_TIME, dateTimeSql()),
                Map.entry(SqlTypeTokens.CBOOL, boolSql()),
                Map.entry(SqlTypeTokens.CBLOB, blobSql()),
                Map.entry(SqlTypeTokens.CBLOB_TEXT, blobTextSql()),
                Map.entry(SqlTypeTokens.CNBLOB_TEXT, nBlobTextSql()),
                Map.entry(SqlTypeTokens.CNOT_NULL, notNullSql()),
                Map.entry(SqlTypeTokens.CNULL, nullSql()));
    }

    //  ● DDL preparation
    /** Expands portable types outside literals, identifiers and comments in a DDL fragment. */
    public String replaceDataTypePlaceholders(String sqlText) {
        var tokens = typeTokens();
        var result = new StringBuilder(sqlText.length());
        int position = 0;
        int i = 0;
        while (i < sqlText.length()) {
            int next = SqlTextScanner.skipProtectedRegion(sqlText, i, serverType());
            if (next != i) {
                i = next;
                continue;
            }
            if (sqlText.charAt(i) != '@' || (i > 0 && (isTokenPart(sqlText.charAt(i - 1))
                    || sqlText.charAt(i - 1) == '@'))) {
                i++;
                continue;
            }
            int start = i++;
            while (i < sqlText.length() && isTokenPart(sqlText.charAt(i))) {
                i++;
            }
            String token = sqlText.substring(start, i);
            String replacement = tokens.get(token);
            boolean decimal = SqlTypeTokens.CDECIMAL_.equalsIgnoreCase(token);
            if (decimal || SqlTypeTokens.CNVARCHAR.equals(token)) {
                int open = i;
                while (open < sqlText.length() && Character.isWhitespace(sqlText.charAt(open))) {
                    open++;
                }
                if (open < sqlText.length() && sqlText.charAt(open) == '(') {
                    int close = sqlText.indexOf(')', open + 1);
                    if (close >= 0) {
                        replacement = decimal ? decimalWithArgsSql(sqlText.substring(open + 1, close))
                                : nVarcharWithLengthSql(sqlText.substring(i, close + 1));
                        i = close + 1;
                    }
                }
            }
            if (replacement != null) {
                result.append(sqlText, position, start).append(replacement);
                position = i;
            }
        }
        return result.append(sqlText, position, sqlText.length()).toString();
    }

    //  ● Column alterations
    /** Renames a column. Each name denotes a single identifier. */
    public String renameColumnSql(String tableName, String columnName, String newColumnName) {
        checkAlterTableType(AlterTableType.ColumnRename);
        return "ALTER TABLE " + quoteName(tableName) + " RENAME COLUMN " + quoteName(columnName)
                + " TO " + quoteName(newColumnName);
    }
    /** Adds a validated field using the dialect's identifier quoting and column SQL. */
    public String addColumnSql(String tableName, DataFieldDef field) {
        Objects.requireNonNull(field, "field");
        if (field.unique() || (field.foreignKey() != null && !field.foreignKey().isBlank())) {
            throw new UnsupportedOperationException(
                    "Add unique and foreign key constraints separately from the column definition.");
        }
        return addColumnSql(tableName, quoteName(field.name()) + " " + field.getDefText(false));
    }
    /** Adds a column from trusted SQL including its name and any portable type tokens. */
    public String addColumnSql(String tableName, String columnDef) {
        checkAlterTableType(AlterTableType.ColumnAddOrDrop);
        checkSqlFragment(columnDef);
        return "ALTER TABLE " + quoteName(tableName) + " ADD COLUMN " + replaceDataTypePlaceholders(columnDef);
    }
    /** Drops a column. The database checks dependent objects during execution. */
    public String dropColumnSql(String tableName, String columnName) {
        checkAlterTableType(AlterTableType.ColumnAddOrDrop);
        return "ALTER TABLE " + quoteName(tableName) + " DROP " + quoteName(columnName);
    }
    /** Changes the type declaration. Some dialects also require nullability and default clauses. */
    public String setColumnLengthSql(String tableName, String columnName, String dataType,
                                     String required, String defaultExpression) {
        checkAlterTableType(AlterTableType.ColumnLength);
        checkSqlFragment(dataType);
        return "ALTER TABLE " + quoteName(tableName) + " ALTER COLUMN " + quoteName(columnName)
                + " TYPE " + replaceDataTypePlaceholders(dataType);
    }

    //  ● Nullability and defaults
    /** Fills only NULL values using trusted SQL including any literal quotes. Overrides may use isString. */
    public String setDefaultBeforeNotNullUpdateSql(String tableName, String columnName,
                                                  String defaultExpression, boolean isString) {
        checkSqlFragment(defaultExpression);
        String column = quoteName(columnName);
        return "UPDATE " + quoteName(tableName) + " SET " + column + " = " + defaultExpression
                + " WHERE " + column + " IS NULL";
    }
    /** Requires a value for the column. Fill existing NULL values before executing this statement. */
    public String setNotNullSql(String tableName, String columnName, String dataType) {
        checkAlterTableType(AlterTableType.ColumnSetOrDropNotNull);
        return "ALTER TABLE " + quoteName(tableName) + " ALTER COLUMN " + quoteName(columnName) + " SET NOT NULL";
    }
    /** Allows NULL values. Some dialects require the complete data type declaration. */
    public String dropNotNullSql(String tableName, String columnName, String dataType) {
        checkAlterTableType(AlterTableType.ColumnSetOrDropNotNull);
        return "ALTER TABLE " + quoteName(tableName) + " ALTER COLUMN " + quoteName(columnName) + " DROP NOT NULL";
    }
    /** Sets the column default to an application-authored SQL expression. */
    public String setColumnDefaultSql(String tableName, String columnName, String defaultExpression) {
        checkAlterTableType(AlterTableType.ColumnSetOrDropDefault);
        checkSqlFragment(defaultExpression);
        return "ALTER TABLE " + quoteName(tableName) + " ALTER COLUMN " + quoteName(columnName)
                + " SET DEFAULT " + defaultExpression;
    }
    /** Removes the default for subsequent inserts. */
    public String dropColumnDefaultSql(String tableName, String columnName) {
        checkAlterTableType(AlterTableType.ColumnSetOrDropDefault);
        return "ALTER TABLE " + quoteName(tableName) + " ALTER COLUMN " + quoteName(columnName) + " DROP DEFAULT";
    }

    //  ● Table constraints
    /** Adds a named single-column unique constraint. */
    public String addUniqueConstraintSql(String tableName, String columnName, String constraintName) {
        checkAlterTableType(AlterTableType.TableUniqueConstraint);
        return "ALTER TABLE " + quoteName(tableName) + " ADD CONSTRAINT " + quoteName(constraintName)
                + " UNIQUE (" + quoteName(columnName) + ")";
    }
    /** Drops a named unique constraint. */
    public String dropUniqueConstraintSql(String tableName, String constraintName) {
        checkAlterTableType(AlterTableType.TableUniqueConstraint);
        return "ALTER TABLE " + quoteName(tableName) + " DROP CONSTRAINT " + quoteName(constraintName);
    }
    /** Adds a named single-column foreign key. */
    public String addForeignKeySql(String tableName, String columnName, String foreignTableName,
                                   String foreignColumnName, String constraintName) {
        checkAlterTableType(AlterTableType.TableForeignKeyConstraint);
        return "ALTER TABLE " + quoteName(tableName) + " ADD CONSTRAINT " + quoteName(constraintName)
                + " FOREIGN KEY (" + quoteName(columnName) + ") REFERENCES " + quoteName(foreignTableName)
                + " (" + quoteName(foreignColumnName) + ")";
    }
    /** Drops a named foreign key constraint. */
    public String dropForeignKeySql(String tableName, String constraintName) {
        checkAlterTableType(AlterTableType.TableForeignKeyConstraint);
        return "ALTER TABLE " + quoteName(tableName) + " DROP CONSTRAINT " + quoteName(constraintName);
    }

    //  ● Standalone indexes
    /** Creates a non-unique index preserving the supplied column order. */
    public String createIndexSql(String tableName, String indexName, List<String> columnNames) {
        return createIndexSql(tableName, indexName, columnNames, false);
    }
    /** Creates an optionally unique index on one or more individually quoted columns. */
    public String createIndexSql(String tableName, String indexName, List<String> columnNames, boolean unique) {
        if (columnNames.isEmpty()) {
            throw new IllegalArgumentException("An index requires at least one column.");
        }
        String columns = String.join(", ", columnNames.stream().map(this::quoteName).toList());
        return "CREATE " + (unique ? "UNIQUE " : "") + "INDEX " + quoteName(indexName)
                + " ON " + quoteName(tableName) + " (" + columns + ")";
    }
    /** Drops an explicitly created index using the dialect's index naming rules. */
    public String dropIndexSql(String tableName, String indexName) {
        return "DROP INDEX " + quoteName(indexName);
    }

    //  ● Server queries
    /** Returns a query for the server's UTC timestamp. */
    public String serverDateTimeSql() {
        throw new UnsupportedOperationException("Server time is unavailable for " + name() + ".");
    }
    /** Returns a query producing a row when :TableName exists. */
    public String tableExistsSql() {
        throw new UnsupportedOperationException("Table lookup is unavailable for " + name() + ".");
    }
    /** Returns a query producing a row when :ViewName exists. */
    public String viewExistsSql() {
        throw new UnsupportedOperationException("View lookup is unavailable for " + name() + ".");
    }

    //  ● Transactions
    /** Opens an active context using connection, application and driver defaults in that order. */
    public SqlTransactionContext beginTransactionContext(DbConnectionInfo info) throws SQLException {
        return beginTransactionContext(info, false);
    }
    /** Opens a transaction with optional connection settings specific to SELECT metadata. */
    SqlTransactionContext beginTransactionContext(DbConnectionInfo info, boolean selectSchema) throws SQLException {
        JdbcConnectionSettings settings;
        IsolationLevel level;
        synchronized (info) {
            settings = settingsFor(info);
            level = info.transactionIsolationLevel();
        }
        if (selectSchema) {
            settings = selectSchemaSettings(settings);
        }
        return level == IsolationLevel.Unspecified
                ? beginTransactionContext(settings)
                : beginTransactionContext(settings, level);
    }
    /** Opens an active context using the application's default isolation level. */
    public SqlTransactionContext beginTransactionContext(JdbcConnectionSettings settings) throws SQLException {
        return beginTransactionContext(settings, DbConfig.defaultTransactionIsolationLevel());
    }
    /** Allows internal providers to customize isolation before starting the transaction. */
    void beginDbTransaction(Connection connection, IsolationLevel level) throws SQLException {
        switch (level) {
            case Unspecified -> { /* Retain the JDBC driver's default. */ }
            case ReadUncommitted -> connection.setTransactionIsolation(Connection.TRANSACTION_READ_UNCOMMITTED);
            case ReadCommitted -> connection.setTransactionIsolation(Connection.TRANSACTION_READ_COMMITTED);
            case RepeatableRead -> connection.setTransactionIsolation(Connection.TRANSACTION_REPEATABLE_READ);
            case Serializable -> connection.setTransactionIsolation(Connection.TRANSACTION_SERIALIZABLE);
        }
        connection.setAutoCommit(false);
    }

    //  ● Locking
    /** Validates a single portable identifier before including it in generated SQL. */
    static void checkIdentifier(String name) {
        if (name == null || !identifier.matcher(name).matches()) {
            throw new IllegalArgumentException("Invalid database identifier: " + name);
        }
    }
    /** Builds a projected key lookup using trusted provider hints and validated identifiers. */
    protected final String buildRowsForUpdateSql(String tableName, String keyFieldName, List<String> fieldNames,
            int parameterCount, boolean quoteIdentifiers, String tableHint, String lockClause) {
        checkIdentifier(tableName);
        checkIdentifier(keyFieldName);
        Objects.requireNonNull(fieldNames, "fieldNames");
        if (fieldNames.isEmpty()) {
            throw new IllegalArgumentException("At least one field is required.");
        }
        if (parameterCount <= 0) {
            throw new IllegalArgumentException("The parameter count must be positive.");
        }
        var fields = new StringJoiner(", ");
        for (String field : fieldNames) {
            checkIdentifier(field);
            fields.add(quoteIdentifiers ? quoteName(field) : field);
        }
        String table = quoteIdentifiers ? quoteName(tableName) : tableName;
        String key = quoteIdentifiers ? quoteName(keyFieldName) : keyFieldName;
        var parameters = new StringJoiner(", ");
        for (int i = 0; i < parameterCount; i++) {
            parameters.add(GlobalPrefix + "Key" + i);
        }
        return "SELECT " + fields + " FROM " + table + tableHint + " WHERE " + key + " IN (" + parameters + ")" + lockClause;
    }
    /**
     * Selects fields by unique keys in the caller's transaction. Bind one parameter per key, named Key0, Key1 and so on.
     * SQLite uses a plain SELECT and provides no row lock.
     */
    public String selectRowsForUpdateSql(String tableName, String keyFieldName, List<String> fieldNames,
            int parameterCount) {
        throw new UnsupportedOperationException("Selecting rows for update is unavailable for " + name() + ".");
    }
    /** Applies the dialect's identifier convention consistently to the read and update. */
    String lockingName(String name) {
        return name;
    }
    /** Builds the common single-key query with the dialect's table hints and locking suffix. */
    final String lockingSelect(String tableName, String fieldName, String hints, String suffix) {
        checkIdentifier(tableName);
        checkIdentifier(fieldName);
        if (fieldName.indexOf('$') >= 0) {
            throw new IllegalArgumentException("The key field must also be a valid SQL parameter name.");
        }
        return "SELECT * FROM " + lockingName(tableName) + hints + " WHERE " + lockingName(fieldName)
                + " = " + GlobalPrefix + fieldName + suffix;
    }
    /** Returns the provider's query for reading a row before updating it in the same transaction. */
    public String selectForUpdateSql(String tableName, String fieldName) {
        throw new UnsupportedOperationException("Selecting for update is unavailable for " + name() + ".");
    }
    /**
     * Reads exactly one row by unique key, increments its non-null integer counter and returns
     * the original row. The caller owns the transaction and must roll it back on failure.
     * SQLite uses a plain SELECT and concurrent writers may encounter SQLITE_BUSY.
     */
    public DataRow selectIncrementLocked(SqlStore store, SqlTransactionContext context, String tableName,
                                         String keyFieldName, Object keyValue, String valueFieldName) throws SQLException {
        Objects.requireNonNull(store, "store");
        Objects.requireNonNull(context, "context");
        Objects.requireNonNull(keyValue, "keyValue");
        checkIdentifier(valueFieldName);
        String query = selectForUpdateSql(tableName, keyFieldName);
        var params = new SqlParams().add(keyFieldName, keyValue);
        try (var tbl = store.select(context, query, params)) {
            if (tbl.rowCount() != 1) {
                throw new IllegalStateException("Expected one row in '" + tableName + "' for key field '" + keyFieldName + "'.");
            }
            var original = tbl.rows().getFirst();
            if (original.isNull(valueFieldName)) {
                throw new IllegalStateException("Cannot increment NULL in '" + tableName + "." + valueFieldName + "'.");
            }
            String counter = lockingName(valueFieldName);
            String update = "UPDATE " + lockingName(tableName) + " SET " + counter + " = " + counter
                    + " + 1 WHERE " + lockingName(keyFieldName) + " = " + GlobalPrefix + keyFieldName;
            if (store.execSql(context, update, params) != 1) {
                throw new IllegalStateException("Expected to increment one row in '" + tableName + "'.");
            }
            return original;
        }
    }

    //  ● Key generation
    /** Inserts one row and obtains its generated key on the same connection. */
    public long insertAndGetId(SqlStore store, SqlTransactionContext context, String sqlText,
                               SqlParams params, String tableName, String keyField) throws SQLException {
        if (tableName == null || tableName.isBlank()) {
            throw new IllegalArgumentException("A table name is required.");
        }
        if (store.execSql(context, sqlText, params) == 0) {
            throw new IllegalStateException("Insert did not affect a row in table '" + tableName + "'.");
        }
        return store.lastId(context, tableName);
    }
    /** Returns the query for the last generated key on the current connection. */
    public String lastIdSql(String tableName) {
        throw new UnsupportedOperationException("Last generated ID lookup is unavailable for " + name() + ".");
    }
    /** Returns the query that advances a named generator and returns its value. */
    public String nextIdByGeneratorSql(String generatorName) {
        throw new UnsupportedOperationException("Named generators are unavailable for " + name() + ".");
    }

    //  ● Generator administration
    /** Checks whether a named generator exists in the configured database. */
    public boolean generatorExists(DbConnectionInfo info, String generatorName) throws SQLException {
        return generatorExists(settingsFor(info), generatorName);
    }
    /** Checks for a named generator using native settings. */
    public boolean generatorExists(JdbcConnectionSettings settings, String generatorName) throws SQLException {
        throw new UnsupportedOperationException("Named generators are unavailable for " + name() + ".");
    }
    /** Creates the configured database's generator if absent. */
    public void createGenerator(DbConnectionInfo info, String generatorName) throws SQLException {
        createGenerator(settingsFor(info), generatorName);
    }
    /** Creates a named generator using native settings. */
    public void createGenerator(JdbcConnectionSettings settings, String generatorName) throws SQLException {
        throw new UnsupportedOperationException("Named generators are unavailable for " + name() + ".");
    }
    /** Changes a named generator's stored counter. */
    public void setGeneratorTo(DbConnectionInfo info, String generatorName, long value) throws SQLException {
        setGeneratorTo(settingsFor(info), generatorName, value);
    }
    /** Changes a named generator's stored counter using native settings. */
    public void setGeneratorTo(JdbcConnectionSettings settings, String generatorName, long value) throws SQLException {
        throw new UnsupportedOperationException("Named generators are unavailable for " + name() + ".");
    }
    /** Sets the counter used by a table's generated integer keys. */
    public void setTableGeneratorTo(DbConnectionInfo info, String tableName, long value) throws SQLException {
        setTableGeneratorTo(settingsFor(info), tableName, value);
    }
    /** Sets a table counter using native settings. The next ID depends on the provider. */
    public void setTableGeneratorTo(JdbcConnectionSettings settings, String tableName, long value) throws SQLException {
        throw new UnsupportedOperationException("Table counter changes are unavailable for " + name() + ".");
    }

    //  ● SQL commands
    /** Executes a prepared non-query exactly once and returns the driver's affected row count. */
    int executeUpdate(SqlCommand command) throws SQLException {
        return command.statement().executeUpdate();
    }
    /** Creates an internal command retaining the driver's default timeout. */
    SqlCommand createCommand(Connection connection, String sqlText, SqlParams params) throws SQLException {
        return createCommandCore(connection, sqlText, params, null);
    }
    /** Creates a command for an active transaction with a timeout in seconds. */
    SqlCommand createCommand(SqlTransactionContext context, String sqlText, SqlParams params,
                             int commandTimeout) throws SQLException {
        return createCommandCore(context.activeConnection(), sqlText, params, commandTimeout);
    }
    /** Rewrites only named references and orders bindings by occurrence, including repetitions. */
    CommandPlan prepareCommand(String sqlText, SqlParams params) {
        var byName = new TreeMap<String, SqlParam>(String.CASE_INSENSITIVE_ORDER);
        for (var param : params) {
            byName.put(param.name(), param);
        }
        var refs = SqlParamScanner.scan(sqlText, GlobalPrefix, serverType(), true);
        var ordered = new ArrayList<SqlParam>(refs.size());
        var text = new StringBuilder(sqlText.length());
        int position = 0;
        for (var ref : refs) {
            var param = byName.get(ref.name());
            if (param == null) {
                throw new IllegalArgumentException("SQL parameter not found: " + ref.name());
            }
            text.append(sqlText, position, ref.index()).append('?');
            position = ref.index() + 1 + ref.name().length();
            ordered.add(param);
        }
        text.append(sqlText, position, sqlText.length());
        return new CommandPlan(text.toString(), List.copyOf(ordered));
    }
    /** Allows provider-specific conversion at the JDBC boundary. */
    void bindParameter(PreparedStatement statement, int index, SqlParam param) throws SQLException {
        if (param.value() == null) {
            statement.setNull(index, Types.NULL);
        } else {
            statement.setObject(index, param.value());
        }
    }

    //  ● Result columns
    /** Allows a driver to require server preparation when describing a SELECT. */
    JdbcConnectionSettings selectSchemaSettings(JdbcConnectionSettings settings) {
        return settings;
    }
    /** Suggests a Java type for a new column. Object requests inference from actual values. */
    Class<?> resultColumnType(ResultSetMetaData metadata, int index) throws SQLException {
        return switch (metadata.getColumnType(index)) {
            case Types.INTEGER, Types.SMALLINT, Types.TINYINT -> Integer.class;
            case Types.BIGINT -> Long.class;
            case Types.NUMERIC, Types.DECIMAL -> BigDecimal.class;
            case Types.FLOAT, Types.REAL, Types.DOUBLE -> Double.class;
            case Types.VARCHAR, Types.NVARCHAR, Types.CHAR, Types.NCHAR, Types.LONGVARCHAR,
                    Types.LONGNVARCHAR -> String.class;
            case Types.BINARY, Types.VARBINARY, Types.LONGVARBINARY, Types.BLOB -> byte[].class;
            case Types.BOOLEAN, Types.BIT -> Boolean.class;
            case Types.DATE -> LocalDate.class;
            case Types.TIMESTAMP -> LocalDateTime.class;
            default -> Object.class;
        };
    }
    /** Reads one result value before deciding how it fits the target schema. */
    Object readColumnValue(ResultSet rows, int index) throws SQLException {
        return rows.getObject(index);
    }
    /** Converts compatible JDBC values and rejects fractional or overflowing integer conversions. */
    Object convertColumnValue(Object value, Class<?> type) {
        if (value == null || type.isInstance(value)) {
            return value;
        }
        if (value instanceof Number number) {
            if (type == Double.class && number instanceof Float) {
                return number.doubleValue();
            }
            var decimal = new BigDecimal(number.toString());
            if (type == BigDecimal.class) {
                return decimal;
            }
            if (type == Long.class) {
                return decimal.longValueExact();
            }
            if (type == Integer.class) {
                return decimal.intValueExact();
            }
            if (type == Boolean.class && (decimal.signum() == 0 || decimal.compareTo(BigDecimal.ONE) == 0)) {
                return decimal.signum() != 0;
            }
            if (type == Double.class && Double.isFinite(number.doubleValue())
                    && new BigDecimal(number.doubleValue()).compareTo(decimal) == 0) {
                return number.doubleValue();
            }
        }
        if (type == LocalDate.class && value instanceof java.sql.Date date) {
            return date.toLocalDate();
        }
        if (type == LocalDateTime.class && value instanceof java.sql.Timestamp timestamp) {
            return timestamp.toLocalDateTime();
        }
        throw new IllegalArgumentException("Cannot convert " + value.getClass().getName() + " to " + type.getName());
    }

    //  ● Connection checks
    /** Returns false for invalid settings or a failed connection. */
    public boolean canConnect(DbConnectionInfo info) {
        try {
            ensureConnection(info);
            return true;
        } catch (SQLException | IllegalArgumentException ex) {
            return false;
        }
    }
    /** Optionally propagates configuration and JDBC errors to the caller. */
    public boolean canConnect(DbConnectionInfo info, boolean throwIfNot) throws SQLException {
        if (!throwIfNot) {
            return canConnect(info);
        }
        ensureConnection(info);
        return true;
    }
    /** Opens and closes a check connection, propagating any failure. */
    public void ensureConnection(DbConnectionInfo info) throws SQLException {
        ensureConnection(settingsFor(info));
    }
    /** Reads the database product version through a check connection. */
    public String getServerVersion(DbConnectionInfo info) throws SQLException {
        return getServerVersion(settingsFor(info));
    }
    /** Returns false for invalid settings or a failed connection. */
    public boolean canConnect(JdbcConnectionSettings settings) {
        try {
            ensureConnection(settings);
            return true;
        } catch (SQLException | IllegalArgumentException ex) {
            return false;
        }
    }
    /** Optionally propagates configuration and JDBC errors to the caller. */
    public boolean canConnect(JdbcConnectionSettings settings, boolean throwIfNot) throws SQLException {
        if (!throwIfNot) {
            return canConnect(settings);
        }
        ensureConnection(settings);
        return true;
    }
    /** Opens and closes a check connection, propagating any failure. */
    public void ensureConnection(JdbcConnectionSettings settings) throws SQLException {
        try (var connection = openConnection(settingsForCheck(settings))) {
            // Opening the connection successfully completes the check.
        }
    }
    /** Reads the database product version through a check connection. */
    public String getServerVersion(JdbcConnectionSettings settings) throws SQLException {
        try (var connection = openConnection(settingsForCheck(settings))) {
            return connection.getMetaData().getDatabaseProductVersion();
        }
    }

    //  ● Database management
    /** Indicates whether this provider supports explicit database creation. */
    public boolean canCreateDatabases() {
        return false;
    }
    /** Checks whether the configured database exists. */
    public boolean databaseExists(DbConnectionInfo info) throws SQLException {
        return databaseExists(settingsFor(info));
    }
    /** Retries connectivity after database creation, preserving cancellation by the caller. */
    protected boolean waitUntilDatabaseReady(JdbcConnectionSettings settings, int retryCount, int delayMilliseconds)
            throws SQLException {
        if (retryCount < 0 || delayMilliseconds < 0) {
            throw new IllegalArgumentException("Retry count and delay must be nonnegative.");
        }
        for (int attempt = 0; attempt < retryCount; attempt++) {
            if (canConnect(settings)) {
                return true;
            }
            if (attempt + 1 < retryCount) {
                try {
                    Thread.sleep(delayMilliseconds);
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                    throw new SQLException("Interrupted while waiting for the database.", ex);
                }
            }
        }
        return false;
    }
    /** Uses connectivity as the default existence check. */
    public boolean databaseExists(JdbcConnectionSettings settings) throws SQLException {
        return canConnect(settings);
    }
    /** Creates the configured database and returns false if it already exists. */
    public boolean createDatabase(DbConnectionInfo info) throws SQLException {
        return createDatabase(settingsFor(info));
    }
    /** Providers supporting creation override this operation. */
    public boolean createDatabase(JdbcConnectionSettings settings) throws SQLException {
        throw new UnsupportedOperationException("Database creation is unavailable for " + name() + ".");
    }
}
