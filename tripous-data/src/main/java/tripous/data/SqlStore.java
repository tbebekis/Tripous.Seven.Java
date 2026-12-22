/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

import tripous.IExceptionData;
import tripous.Sys;
import tripous.TripousRuntimeException;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;

/**
 * Executes SQL using the selected provider and current connection settings.
 * Operations without a supplied context own and complete their transaction.
 */
public final class SqlStore {
    private static final ScopedValue<Consumer<String>> statementSink = ScopedValue.newInstance();
    private final DbConnectionInfo connectionInfo;
    private final SqlProvider provider;

    /** Reads one value while the first row is still available. */
    @FunctionalInterface
    private interface IScalarReader<T> {
        /** Reads the first column of the current row. */
        T read(ResultSet rows) throws SQLException;
    }

    //  ● Private methods
    /** Shares command lifetime, timeout and logging across scalar readers. */
    private <T> T executeScalar(SqlTransactionContext context, String sqlText, SqlParams params,
                                IScalarReader<T> reader) throws SQLException {
        try (var command = provider.createCommand(context, sqlText, params, connectionInfo.commandTimeoutSeconds())) {
            logSql(command);
            try (var rows = command.statement().executeQuery()) {
                return rows.next() ? reader.read(rows) : null;
            }
        } catch (SQLException ex) {
            throw logFailure(TripousSqlException.wrap(ex), sqlText, params);
        } catch (RuntimeException ex) {
            throw logFailure(TripousRuntimeException.wrap(ex), sqlText, params);
        }
    }
    /** Materializes text, including national character LOBs, before closing JDBC resources. */
    private static String readString(ResultSet rows) throws SQLException {
        return rows.getMetaData().getColumnType(1) == Types.NCLOB ? rows.getNString(1) : rows.getString(1);
    }
    /** Validates an object name before using it as a lookup value. */
    private static SqlParams lookupParams(String key, String name) {
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("A database object name is required.");
        }
        return new SqlParams().add(key, name);
    }
    /** Converts map entries to named inputs, preserving null values. */
    private static SqlParams createParams(Map<String, ?> values) {
        var params = new SqlParams();
        values.forEach(params::add);
        return params;
    }
    /** Uses current row values with their column names. */
    private static SqlParams createParams(DataRow row) {
        var params = new SqlParams();
        for (var col : row.table().columns()) {
            params.add(col.name(), row.get(col));
        }
        return params;
    }
    /** Formats a diagnostic value separately from the executable SQL. */
    private static String formatValue(Object value) {
        return switch (value) {
            case null -> "NULL";
            case byte[] bytes -> "0x" + HexFormat.of().formatHex(bytes);
            case CharSequence text -> "'" + text.toString().replace("'", "''")
                    .replace("\r", "\\r").replace("\n", "\\n") + "'";
            default -> value.toString();
        };
    }
    /** Attaches SQL context independently of when the caller reports the failure. */
    private static void addDiagnostics(IExceptionData error, String sqlText, SqlParams params) {
        try {
            var data = error.data();
            data.put("SQL Statement", Objects.requireNonNullElse(sqlText, ""));
            if (Db.settings().logSqlParameterValues() && params != null) {
                for (var param : params) {
                    var value = param.value();
                    data.put("Parameter: " + param.name(), value instanceof byte[] bytes
                            ? "byte[" + bytes.length + "]" : value);
                }
            }
        } catch (RuntimeException ignored) {
            // Diagnostics must not replace the operation failure.
        }
    }
    /** Reports the same exception that the caller receives. */
    private static <E extends Exception & IExceptionData> E logFailure(E error, String sqlText, SqlParams params) {
        addDiagnostics(error, sqlText, params);
        Sys.logError(error);
        return error;
    }
    /** Matches the configured DbIni table substring independently of the default locale. */
    private static boolean containsIgnoreCase(String text, String value) {
        for (int i = 0; i <= text.length() - value.length(); i++) {
            if (text.regionMatches(true, i, value, 0, value.length())) {
                return true;
            }
        }
        return false;
    }
    /** Logs the complete prepared SQL and optionally every binding in JDBC order. */
    private static void logSql(SqlCommand command) {
        if (!Db.settings().logSqlStatements()) {
            return;
        }
        String sql = command.commandText();
        String iniTable = DbConfig.sysDbIniTableName();
        if (sql.isBlank() || (!iniTable.isBlank() && containsIgnoreCase(sql, iniTable))) {
            return;
        }
        if (statementSink.isBound()) {
            try {
                statementSink.get().accept(sql);
            } catch (RuntimeException ignored) {
                // Capture failures must not suppress normal logging or SQL execution.
            }
        }
        try {
            var text = new StringBuilder(sql);
            if (Db.settings().logSqlParameterValues()) {
                int index = 0;
                for (var param : command.parameters()) {
                    text.append(System.lineSeparator()).append(++index).append(". ")
                            .append(param.name()).append(" = ").append(formatValue(param.value()));
                }
            }
            Sys.logInfo(text.toString());
        } catch (RuntimeException ignored) {
            // Diagnostics must not interrupt execution.
        }
    }

    /** Requires an actual signed 64-bit key instead of falling back to a sentinel. */
    private long readId(SqlTransactionContext context, String sqlText) throws SQLException {
        Object value = executeScalar(context, sqlText, new SqlParams());
        if (value == null) {
            throw new IllegalStateException("The provider did not return a generated ID.");
        }
        return Long.parseLong(value.toString().strip());
    }

    //  ● Construction
    /** Selects the provider once. Create a new store when changing the server type. */
    public SqlStore(DbConnectionInfo connectionInfo) {
        this.connectionInfo = Objects.requireNonNull(connectionInfo, "connectionInfo");
        provider = connectionInfo.getSqlProvider();
    }

    //  ● SQL diagnostics
    /**
     * Runs an operation and sends eligible prepared statements to the consumer before execution.
     * Requires SQL logging. Bindings are never appended. Nested calls temporarily replace the
     * consumer. Work submitted to an ordinary executor does not inherit this binding.
     */
    public static <T, X extends Throwable> T captureSqlStatements(ScopedValue.CallableOp<T, X> execute,
                                                                 Consumer<String> addStatement) throws X {
        Objects.requireNonNull(execute, "execute");
        Objects.requireNonNull(addStatement, "addStatement");
        return ScopedValue.where(statementSink, addStatement).call(execute);
    }

    //  ● Database metadata
    /** Resolves the shared schema on each access so registry removal also affects existing stores. */
    DbSchema schema() {
        return connectionInfo.schema();
    }
    /** Applies the same provider conversions when importing a query result into a declared column. */
    Object convertColumnValue(Object value, Class<?> type) {
        return provider.convertColumnValue(value, type);
    }
    /** Delegates field type inference to the provider for this store. */
    DataFieldType getMetadataFieldType(DbMetaColumn column) {
        return provider.getMetadataFieldType(column);
    }

    //  ● Transactions
    /** Opens an active transaction owned by the caller. */
    public SqlTransactionContext beginTransactionContext() throws SQLException {
        return provider.beginTransactionContext(connectionInfo);
    }

    //  ● Key generation
    /** Returns the integer key strategy for coordinated persistence. */
    OidMode oidMode() {
        return provider.oidMode();
    }
    /** Inserts one row and obtains its generated key without completing the caller's transaction. */
    public long insertAndGetId(SqlTransactionContext context, String sqlText, SqlParams params,
                               String tableName, String keyField) throws SQLException {
        return provider.insertAndGetId(this, context, sqlText, params, tableName, keyField);
    }
    /** Obtains the next key from the conventional G_ generator for this table. */
    public long nextId(SqlTransactionContext context, String tableName) throws SQLException {
        if (tableName == null || tableName.isBlank()) {
            throw new IllegalArgumentException("A table name is required.");
        }
        return nextIdByGenerator(context, "G_" + tableName);
    }
    /** Advances the supplied generator within the caller's transaction. */
    public long nextIdByGenerator(SqlTransactionContext context, String generatorName) throws SQLException {
        if (generatorName == null || generatorName.isBlank()) {
            throw new IllegalArgumentException("A generator name is required.");
        }
        return readId(context, provider.nextIdByGeneratorSql(generatorName));
    }
    /** Reads the last generated key on this connection, immediately after a successful insert. */
    public long lastId(SqlTransactionContext context, String tableName) throws SQLException {
        if (tableName == null || tableName.isBlank()) {
            throw new IllegalArgumentException("A table name is required.");
        }
        return readId(context, provider.lastIdSql(tableName));
    }

    //  ● Database queries
    /** Checks whether a table exists using a store-owned transaction. */
    public boolean tableExists(String tableName) throws SQLException {
        var params = lookupParams("TableName", tableName);
        try (var tbl = select(provider.tableExistsSql(), params)) {
            return tbl.rowCount() > 0;
        }
    }
    /** Checks for a table within the caller's transaction. */
    public boolean tableExists(SqlTransactionContext context, String tableName) throws SQLException {
        var params = lookupParams("TableName", tableName);
        try (var tbl = select(context, provider.tableExistsSql(), params)) {
            return tbl.rowCount() > 0;
        }
    }
    /** Checks for a view within the caller's transaction. */
    public boolean viewExists(SqlTransactionContext context, String viewName) throws SQLException {
        var params = lookupParams("ViewName", viewName);
        try (var tbl = select(context, provider.viewExistsSql(), params)) {
            return tbl.rowCount() > 0;
        }
    }
    /** Reads the database clock. Providers must return UTC when no offset is supplied. */
    public Instant getServerDateTime() throws SQLException {
        Object value = selectResult(provider.serverDateTimeSql());
        if (value instanceof String text) {
            value = DateTimeFormatter.ISO_DATE_TIME.parseBest(text.strip().replace(' ', 'T'),
                    OffsetDateTime::from, LocalDateTime::from);
        }
        return switch (value) {
            case Instant instant -> instant;
            case OffsetDateTime timestamp -> timestamp.toInstant();
            case LocalDateTime timestamp -> timestamp.toInstant(ZoneOffset.UTC);
            case java.sql.Timestamp timestamp -> timestamp.toLocalDateTime().toInstant(ZoneOffset.UTC);
            case null -> throw new IllegalStateException("The database did not return a server timestamp.");
            default -> throw new IllegalStateException("Unsupported server timestamp type: " + value.getClass());
        };
    }
    /** Delegates the projected key lookup to the current provider. */
    String selectRowsForUpdateSql(String tableName, String keyFieldName, List<String> fieldNames, int parameterCount) {
        return provider.selectRowsForUpdateSql(tableName, keyFieldName, fieldNames, parameterCount);
    }
    /** Builds the provider-specific locking read for a row updated in the same transaction. */
    String selectForUpdateSql(String tableName, String fieldName) {
        return provider.selectForUpdateSql(tableName, fieldName);
    }
    /** Returns the dialect used by this store for SQL scanning and formatting. */
    DbServerType serverType() {
        return provider.serverType();
    }
    /** Applies the provider's limit only to list queries requesting one. */
    String applyRowLimit(String sqlText, int rowLimit) {
        String sql = provider.applyRowLimit(sqlText, rowLimit);
        // PgJDBC can treat a comment after a terminator as a second result in executeQuery.
        if (serverType() == DbServerType.PostgreSql && sql.indexOf(';') >= 0) {
            return SqlTextScanner.prepareForAppend(sql, serverType());
        }
        return sql;
    }

    //  ● Table creation
    /** Expands portable types and executes the DDL in a store-owned transaction. */
    public void createTable(String sqlText) throws SQLException {
        execSql(provider.replaceDataTypePlaceholders(sqlText));
    }
    /** Expands portable types and executes the DDL without completing the caller's transaction. */
    public void createTable(SqlTransactionContext context, String sqlText) throws SQLException {
        execSql(context, provider.replaceDataTypePlaceholders(sqlText));
    }

    //  ● Execution in a caller-owned transaction
    /**
     * Returns null on success or the duplicate key error without logging it.
     * The caller must roll back before recovery and report any unresolved duplicate.
     */
    TripousSqlException insertOrGetDuplicate(SqlTransactionContext context, String sqlText, SqlParams params)
            throws SQLException {
        try (var command = provider.createCommand(context, sqlText, params, connectionInfo.commandTimeoutSeconds())) {
            logSql(command);
            try {
                provider.executeUpdate(command);
                return null;
            } catch (SQLException ex) {
                if (!provider.isUniqueConstraintViolation(ex)) {
                    throw ex;
                }
                var duplicate = TripousSqlException.wrap(ex);
                addDiagnostics(duplicate, sqlText, params);
                return duplicate;
            }
        } catch (SQLException ex) {
            throw logFailure(TripousSqlException.wrap(ex), sqlText, params);
        } catch (RuntimeException ex) {
            throw logFailure(TripousRuntimeException.wrap(ex), sqlText, params);
        }
    }
    /** Executes SQL without parameters using the configured timeout. */
    public int execSql(SqlTransactionContext context, String sqlText) throws SQLException {
        return execSql(context, sqlText, connectionInfo.commandTimeoutSeconds(), new SqlParams());
    }
    /** Executes SQL with named inputs using the configured timeout. */
    public int execSql(SqlTransactionContext context, String sqlText, SqlParams params) throws SQLException {
        return execSql(context, sqlText, connectionInfo.commandTimeoutSeconds(), params);
    }
    /** Executes SQL with map entries using the configured timeout. */
    public int execSql(SqlTransactionContext context, String sqlText, Map<String, ?> params) throws SQLException {
        return execSql(context, sqlText, connectionInfo.commandTimeoutSeconds(), createParams(params));
    }
    /** Executes SQL with row values using the configured timeout. */
    public int execSql(SqlTransactionContext context, String sqlText, DataRow params) throws SQLException {
        return execSql(context, sqlText, connectionInfo.commandTimeoutSeconds(), createParams(params));
    }
    /** Executes SQL without parameters using the specified timeout in seconds. */
    public int execSql(SqlTransactionContext context, String sqlText, int commandTimeout) throws SQLException {
        return execSql(context, sqlText, commandTimeout, new SqlParams());
    }
    /** Executes SQL with named inputs using the specified timeout in seconds. */
    public int execSql(SqlTransactionContext context, String sqlText,
                       int commandTimeout, SqlParams params) throws SQLException {
        try (var command = provider.createCommand(context, sqlText, params, commandTimeout)) {
            logSql(command);
            return provider.executeUpdate(command);
        } catch (SQLException ex) {
            throw logFailure(TripousSqlException.wrap(ex), sqlText, params);
        } catch (RuntimeException ex) {
            throw logFailure(TripousRuntimeException.wrap(ex), sqlText, params);
        }
    }
    /** Executes SQL with map entries using the specified timeout in seconds. */
    public int execSql(SqlTransactionContext context, String sqlText,
                       int commandTimeout, Map<String, ?> params) throws SQLException {
        return execSql(context, sqlText, commandTimeout, createParams(params));
    }
    /** Executes SQL with row values using the specified timeout in seconds. */
    public int execSql(SqlTransactionContext context, String sqlText,
                       int commandTimeout, DataRow params) throws SQLException {
        return execSql(context, sqlText, commandTimeout, createParams(params));
    }

    //  ● Execution in a store-owned transaction
    /** Executes SQL without parameters using the configured timeout. */
    public int execSql(String sqlText) throws SQLException {
        return execSql(sqlText, connectionInfo.commandTimeoutSeconds(), new SqlParams());
    }
    /** Executes SQL with named inputs using the configured timeout. */
    public int execSql(String sqlText, SqlParams params) throws SQLException {
        return execSql(sqlText, connectionInfo.commandTimeoutSeconds(), params);
    }
    /** Executes SQL with map entries using the configured timeout. */
    public int execSql(String sqlText, Map<String, ?> params) throws SQLException {
        return execSql(sqlText, connectionInfo.commandTimeoutSeconds(), createParams(params));
    }
    /** Executes SQL with row values using the configured timeout. */
    public int execSql(String sqlText, DataRow params) throws SQLException {
        return execSql(sqlText, connectionInfo.commandTimeoutSeconds(), createParams(params));
    }
    /** Executes SQL without parameters using the specified timeout in seconds. */
    public int execSql(String sqlText, int commandTimeout) throws SQLException {
        return execSql(sqlText, commandTimeout, new SqlParams());
    }
    /** Executes SQL with named inputs using the specified timeout in seconds. */
    public int execSql(String sqlText, int commandTimeout, SqlParams params) throws SQLException {
        try (var context = beginTransactionContext()) {
            int result = execSql(context, sqlText, commandTimeout, params);
            context.commit();
            return result;
        }
    }
    /** Executes SQL with map entries using the specified timeout in seconds. */
    public int execSql(String sqlText, int commandTimeout, Map<String, ?> params) throws SQLException {
        return execSql(sqlText, commandTimeout, createParams(params));
    }
    /** Executes SQL with row values using the specified timeout in seconds. */
    public int execSql(String sqlText, int commandTimeout, DataRow params) throws SQLException {
        return execSql(sqlText, commandTimeout, createParams(params));
    }

    //  ● Grouped execution
    /** Executes the supplied statements in order within one transaction. */
    public void execSql(Iterable<String> sqlTextList) throws SQLException {
        Objects.requireNonNull(sqlTextList, "sqlTextList");
        execSql(context -> {
            for (String sqlText : sqlTextList) {
                execSql(context, sqlText);
            }
        });
    }
    /** Commits after normal return. Closing the context attempts rollback on failure. */
    public void execSql(ITransactionAction action) throws SQLException {
        Objects.requireNonNull(action, "action");
        try (var context = beginTransactionContext()) {
            action.execute(context);
            context.commit();
        }
    }

    //  ● SELECT metadata
    /** Describes the output of a parameterless SELECT without loading rows. */
    public List<SqlResultColumn> getSelectSqlSchema(String sqlText) throws SQLException {
        return getSelectSqlSchema(sqlText, new SqlParams());
    }
    /**
     * Returns an immutable snapshot in projection order, preserving aliases and duplicate labels.
     * Requires prepared statement metadata. No result rows are requested as a fallback.
     */
    public List<SqlResultColumn> getSelectSqlSchema(String sqlText, SqlParams params) throws SQLException {
        Objects.requireNonNull(params, "params");
        try (var context = provider.beginTransactionContext(connectionInfo, true)) {
            var columns = new ArrayList<SqlResultColumn>();
            try (var command = provider.createCommand(context, sqlText, params, connectionInfo.commandTimeoutSeconds())) {
                logSql(command);
                var metadata = command.statement().getMetaData();
                if (metadata == null) {
                    throw new SQLException("SELECT metadata is unavailable for " + provider.name() + ".");
                }
                int count = metadata.getColumnCount();
                for (int i = 1; i <= count; i++) {
                    columns.add(new SqlResultColumn(metadata.getColumnLabel(i), provider.resultColumnType(metadata, i),
                            Math.max(0, metadata.getPrecision(i))));
                }
            }
            context.commit();
            return List.copyOf(columns);
        } catch (SQLException ex) {
            throw logFailure(TripousSqlException.wrap(ex), sqlText, params);
        } catch (RuntimeException ex) {
            throw logFailure(TripousRuntimeException.wrap(ex), sqlText, params);
        }
    }

    //  ● Table loading in a caller-owned transaction
    /** Replaces rows without parameters using the configured timeout. */
    public int selectTo(SqlTransactionContext context, DataTable tbl, String sqlText) throws SQLException {
        return selectTo(context, tbl, sqlText, connectionInfo.commandTimeoutSeconds(), new SqlParams());
    }
    /** Replaces rows with named inputs using the configured timeout. */
    public int selectTo(SqlTransactionContext context, DataTable tbl, String sqlText,
                        SqlParams params) throws SQLException {
        return selectTo(context, tbl, sqlText, connectionInfo.commandTimeoutSeconds(), params);
    }
    /** Replaces rows with map entries using the configured timeout. */
    public int selectTo(SqlTransactionContext context, DataTable tbl, String sqlText,
                        Map<String, ?> params) throws SQLException {
        return selectTo(context, tbl, sqlText, connectionInfo.commandTimeoutSeconds(), createParams(params));
    }
    /** Replaces rows with row values using the configured timeout. */
    public int selectTo(SqlTransactionContext context, DataTable tbl, String sqlText,
                        DataRow params) throws SQLException {
        return selectTo(context, tbl, sqlText, connectionInfo.commandTimeoutSeconds(), createParams(params));
    }
    /** Replaces rows without parameters using a timeout in seconds. */
    public int selectTo(SqlTransactionContext context, DataTable tbl, String sqlText,
                        int commandTimeout) throws SQLException {
        return selectTo(context, tbl, sqlText, commandTimeout, new SqlParams());
    }
    /** Replaces rows with named inputs using a timeout in seconds. */
    public int selectTo(SqlTransactionContext context, DataTable tbl, String sqlText,
                        int commandTimeout, SqlParams params) throws SQLException {
        Objects.requireNonNull(tbl, "tbl");
        try (var command = provider.createCommand(context, sqlText, params, commandTimeout)) {
            logSql(command);
            try (var rows = command.statement().executeQuery()) {
                return SqlTableLoader.load(provider, tbl, rows);
            }
        } catch (SQLException ex) {
            throw logFailure(TripousSqlException.wrap(ex), sqlText, params);
        } catch (RuntimeException ex) {
            throw logFailure(TripousRuntimeException.wrap(ex), sqlText, params);
        }
    }
    /** Replaces rows with map entries using a timeout in seconds. */
    public int selectTo(SqlTransactionContext context, DataTable tbl, String sqlText,
                        int commandTimeout, Map<String, ?> params) throws SQLException {
        return selectTo(context, tbl, sqlText, commandTimeout, createParams(params));
    }
    /** Replaces rows with row values using a timeout in seconds. */
    public int selectTo(SqlTransactionContext context, DataTable tbl, String sqlText,
                        int commandTimeout, DataRow params) throws SQLException {
        return selectTo(context, tbl, sqlText, commandTimeout, createParams(params));
    }

    //  ● Table loading in a store-owned transaction
    /** Replaces rows without parameters using the configured timeout. */
    public int selectTo(DataTable tbl, String sqlText) throws SQLException {
        return selectTo(tbl, sqlText, connectionInfo.commandTimeoutSeconds(), new SqlParams());
    }
    /** Replaces rows with named inputs using the configured timeout. */
    public int selectTo(DataTable tbl, String sqlText, SqlParams params) throws SQLException {
        return selectTo(tbl, sqlText, connectionInfo.commandTimeoutSeconds(), params);
    }
    /** Replaces rows with map entries using the configured timeout. */
    public int selectTo(DataTable tbl, String sqlText, Map<String, ?> params) throws SQLException {
        return selectTo(tbl, sqlText, connectionInfo.commandTimeoutSeconds(), createParams(params));
    }
    /** Replaces rows with row values using the configured timeout. */
    public int selectTo(DataTable tbl, String sqlText, DataRow params) throws SQLException {
        return selectTo(tbl, sqlText, connectionInfo.commandTimeoutSeconds(), createParams(params));
    }
    /** Replaces rows without parameters using a timeout in seconds. */
    public int selectTo(DataTable tbl, String sqlText, int commandTimeout) throws SQLException {
        return selectTo(tbl, sqlText, commandTimeout, new SqlParams());
    }
    /** Replaces rows with named inputs using a timeout in seconds. */
    public int selectTo(DataTable tbl, String sqlText, int commandTimeout, SqlParams params) throws SQLException {
        try (var context = beginTransactionContext()) {
            int count = selectTo(context, tbl, sqlText, commandTimeout, params);
            context.commit();
            return count;
        }
    }
    /** Replaces rows with map entries using a timeout in seconds. */
    public int selectTo(DataTable tbl, String sqlText,
                        int commandTimeout, Map<String, ?> params) throws SQLException {
        return selectTo(tbl, sqlText, commandTimeout, createParams(params));
    }
    /** Replaces rows with row values using a timeout in seconds. */
    public int selectTo(DataTable tbl, String sqlText, int commandTimeout, DataRow params) throws SQLException {
        return selectTo(tbl, sqlText, commandTimeout, createParams(params));
    }

    //  ● Queries in a caller-owned transaction
    /** Returns a new table without parameters using the configured timeout. */
    public DataTable select(SqlTransactionContext context, String sqlText) throws SQLException {
        return select(context, sqlText, connectionInfo.commandTimeoutSeconds(), new SqlParams());
    }
    /** Returns a new table with named inputs using the configured timeout. */
    public DataTable select(SqlTransactionContext context, String sqlText, SqlParams params) throws SQLException {
        return select(context, sqlText, connectionInfo.commandTimeoutSeconds(), params);
    }
    /** Returns a new table with map entries using the configured timeout. */
    public DataTable select(SqlTransactionContext context, String sqlText,
                            Map<String, ?> params) throws SQLException {
        return select(context, sqlText, connectionInfo.commandTimeoutSeconds(), createParams(params));
    }
    /** Returns a new table with row values using the configured timeout. */
    public DataTable select(SqlTransactionContext context, String sqlText, DataRow params) throws SQLException {
        return select(context, sqlText, connectionInfo.commandTimeoutSeconds(), createParams(params));
    }
    /** Returns a new table without parameters using a timeout in seconds. */
    public DataTable select(SqlTransactionContext context, String sqlText, int commandTimeout) throws SQLException {
        return select(context, sqlText, commandTimeout, new SqlParams());
    }
    /** Returns a new table with named inputs using a timeout in seconds. */
    public DataTable select(SqlTransactionContext context, String sqlText,
                            int commandTimeout, SqlParams params) throws SQLException {
        var tbl = new DataTable();
        selectTo(context, tbl, sqlText, commandTimeout, params);
        return tbl;
    }
    /** Returns a new table with map entries using a timeout in seconds. */
    public DataTable select(SqlTransactionContext context, String sqlText,
                            int commandTimeout, Map<String, ?> params) throws SQLException {
        return select(context, sqlText, commandTimeout, createParams(params));
    }
    /** Returns a new table with row values using a timeout in seconds. */
    public DataTable select(SqlTransactionContext context, String sqlText,
                            int commandTimeout, DataRow params) throws SQLException {
        return select(context, sqlText, commandTimeout, createParams(params));
    }

    //  ● Queries in a store-owned transaction
    /** Returns a new table without parameters using the configured timeout. */
    public DataTable select(String sqlText) throws SQLException {
        return select(sqlText, connectionInfo.commandTimeoutSeconds(), new SqlParams());
    }
    /** Returns a new table with named inputs using the configured timeout. */
    public DataTable select(String sqlText, SqlParams params) throws SQLException {
        return select(sqlText, connectionInfo.commandTimeoutSeconds(), params);
    }
    /** Returns a new table with map entries using the configured timeout. */
    public DataTable select(String sqlText, Map<String, ?> params) throws SQLException {
        return select(sqlText, connectionInfo.commandTimeoutSeconds(), createParams(params));
    }
    /** Returns a new table with row values using the configured timeout. */
    public DataTable select(String sqlText, DataRow params) throws SQLException {
        return select(sqlText, connectionInfo.commandTimeoutSeconds(), createParams(params));
    }
    /** Returns a new table without parameters using a timeout in seconds. */
    public DataTable select(String sqlText, int commandTimeout) throws SQLException {
        return select(sqlText, commandTimeout, new SqlParams());
    }
    /** Returns a new table with named inputs using a timeout in seconds. */
    public DataTable select(String sqlText, int commandTimeout, SqlParams params) throws SQLException {
        var tbl = new DataTable();
        selectTo(tbl, sqlText, commandTimeout, params);
        return tbl;
    }
    /** Returns a new table with map entries using a timeout in seconds. */
    public DataTable select(String sqlText, int commandTimeout, Map<String, ?> params) throws SQLException {
        return select(sqlText, commandTimeout, createParams(params));
    }
    /** Returns a new table with row values using a timeout in seconds. */
    public DataTable select(String sqlText, int commandTimeout, DataRow params) throws SQLException {
        return select(sqlText, commandTimeout, createParams(params));
    }

    //  ● First row
    /** Returns the first row or null if the query returns no rows. */
    public DataRow selectResults(String sqlText) throws SQLException {
        return selectResults(sqlText, null);
    }
    /** Returns the first row in a store-owned transaction, or null for an empty result. */
    public DataRow selectResults(String sqlText, SqlParams params) throws SQLException {
        try (var context = beginTransactionContext()) {
            var row = selectResults(context, sqlText, params);
            context.commit();
            return row;
        }
    }
    /** Returns the first row in the caller's transaction, or null for an empty result. */
    public DataRow selectResults(SqlTransactionContext context, String sqlText) throws SQLException {
        return selectResults(context, sqlText, null);
    }
    /** Keeps the returned row attached to its in-memory table after JDBC resources close. */
    public DataRow selectResults(SqlTransactionContext context, String sqlText, SqlParams params) throws SQLException {
        var tbl = select(context, sqlText, params == null ? new SqlParams() : params);
        return tbl.rowCount() == 0 ? null : tbl.rows().getFirst();
    }

    //  ● Scalar results
    /** Reads the first column of the first row without constructing a table. */
    Object executeScalar(SqlTransactionContext context, String sqlText, SqlParams params) throws SQLException {
        return executeScalar(context, sqlText, params, rows -> rows.getObject(1));
    }
    /**
     * Reads the first value of the last result set, skipping update counts.
     * Drain the batch so earlier trigger results cannot mask the final scalar or a later SQL error.
     */
    Object executeBatchScalar(SqlTransactionContext context, String sqlText, SqlParams params) throws SQLException {
        try (var command = provider.createCommand(context, sqlText, params, connectionInfo.commandTimeoutSeconds())) {
            logSql(command);
            var statement = command.statement();
            Object value = null;
            boolean hasRows = statement.execute();
            while (hasRows || statement.getUpdateCount() != -1) {
                if (hasRows) {
                    try (var rows = statement.getResultSet()) {
                        value = rows.next() ? rows.getObject(1) : null;
                    }
                }
                hasRows = statement.getMoreResults();
            }
            return value;
        } catch (SQLException ex) {
            throw logFailure(TripousSqlException.wrap(ex), sqlText, params);
        } catch (RuntimeException ex) {
            throw logFailure(TripousRuntimeException.wrap(ex), sqlText, params);
        }
    }
    /** Returns the first value, or null for an empty result or SQL NULL. */
    public Object selectResult(String sqlText) throws SQLException {
        return selectResult(sqlText, null);
    }
    /** Returns the first value or the supplied fallback. */
    public Object selectResult(String sqlText, Object defaultValue) throws SQLException {
        return selectResult(sqlText, defaultValue, null);
    }
    /** Returns the first value or the supplied fallback in a store-owned transaction. */
    public Object selectResult(String sqlText, Object defaultValue, SqlParams params) throws SQLException {
        try (var context = beginTransactionContext()) {
            Object result = selectResult(context, sqlText, defaultValue, params);
            context.commit();
            return result;
        }
    }
    /** Reads a scalar in the caller's transaction without completing it. */
    public Object selectResult(SqlTransactionContext context, String sqlText, Object defaultValue) throws SQLException {
        return selectResult(context, sqlText, defaultValue, null);
    }
    /** Returns the fallback for both an empty result and SQL NULL. */
    public Object selectResult(SqlTransactionContext context, String sqlText, Object defaultValue, SqlParams params)
            throws SQLException {
        Object value = executeScalar(context, sqlText, params == null ? new SqlParams() : params);
        return value == null ? defaultValue : value;
    }

    //  ● String results
    /** Returns the first column as text, or null for an empty result or SQL NULL. */
    public String stringResult(String sqlText) throws SQLException {
        return stringResult(sqlText, null);
    }
    /** Returns the first text value or the supplied fallback. */
    public String stringResult(String sqlText, String defaultValue) throws SQLException {
        return stringResult(sqlText, defaultValue, null);
    }
    /** Reads text in a store-owned transaction. */
    public String stringResult(String sqlText, String defaultValue, SqlParams params) throws SQLException {
        try (var context = beginTransactionContext()) {
            String result = stringResult(context, sqlText, defaultValue, params);
            context.commit();
            return result;
        }
    }
    /** Reads text in the caller's transaction without completing it. */
    public String stringResult(SqlTransactionContext context, String sqlText, String defaultValue) throws SQLException {
        return stringResult(context, sqlText, defaultValue, null);
    }
    /** Preserves empty strings and whitespace. Only SQL NULL and missing rows use the fallback. */
    public String stringResult(SqlTransactionContext context, String sqlText, String defaultValue, SqlParams params)
            throws SQLException {
        String value = executeScalar(context, sqlText, params == null ? new SqlParams() : params, SqlStore::readString);
        return value == null ? defaultValue : value;
    }

    //  ● Integer results
    /** Returns the first value as a signed integer or the supplied fallback. */
    public int integerResult(String sqlText, int defaultValue) throws SQLException {
        return integerResult(sqlText, defaultValue, null);
    }
    /** Reads an integer without silently truncating out-of-range values. */
    public int integerResult(String sqlText, int defaultValue, SqlParams params) throws SQLException {
        try (var context = beginTransactionContext()) {
            int result = integerResult(context, sqlText, defaultValue, params);
            context.commit();
            return result;
        }
    }
    /** Reads an integer in the caller's transaction. */
    public int integerResult(SqlTransactionContext context, String sqlText, int defaultValue) throws SQLException {
        return integerResult(context, sqlText, defaultValue, null);
    }
    /** Returns the fallback when the result does not fit in a signed 32-bit integer. */
    public int integerResult(SqlTransactionContext context, String sqlText, int defaultValue, SqlParams params)
            throws SQLException {
        long value = int64Result(context, sqlText, defaultValue, params);
        return value >= Integer.MIN_VALUE && value <= Integer.MAX_VALUE ? (int) value : defaultValue;
    }
    /** Returns the first value as a signed 64-bit integer or the supplied fallback. */
    public long int64Result(String sqlText, long defaultValue) throws SQLException {
        return int64Result(sqlText, defaultValue, null);
    }
    /** Reads a long integer in a store-owned transaction. */
    public long int64Result(String sqlText, long defaultValue, SqlParams params) throws SQLException {
        try (var context = beginTransactionContext()) {
            long result = int64Result(context, sqlText, defaultValue, params);
            context.commit();
            return result;
        }
    }
    /** Reads a long integer in the caller's transaction. */
    public long int64Result(SqlTransactionContext context, String sqlText, long defaultValue) throws SQLException {
        return int64Result(context, sqlText, defaultValue, null);
    }
    /** Rejects fractional, non-numeric and out-of-range values instead of rounding or truncating. */
    public long int64Result(SqlTransactionContext context, String sqlText, long defaultValue, SqlParams params)
            throws SQLException {
        Object value = selectResult(context, sqlText, null, params);
        if (value == null) {
            return defaultValue;
        }
        try {
            return Long.parseLong(value.toString().strip());
        } catch (NumberFormatException ex) {
            return defaultValue;
        }
    }
}
