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
import java.util.ArrayList;
import java.util.List;
import java.util.TreeMap;

/** Database-specific entry point for JDBC access. JDBC connections stay inside the data package. */
public abstract class SqlProvider {
    /** Prefix used by named parameters in Tripous SQL. */
    public static final char GlobalPrefix = ':';

    /** Driver SQL and the ordered occurrences to bind before execution. */
    record CommandPlan(String text, List<SqlParam> parameters) {
    }

    //  ● Private methods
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

    //  ● Transactions
    /** Opens an active context using connection, application and driver defaults in that order. */
    public SqlTransactionContext beginTransactionContext(DbConnectionInfo info) throws SQLException {
        JdbcConnectionSettings settings;
        IsolationLevel level;
        synchronized (info) {
            settings = settingsFor(info);
            level = info.transactionIsolationLevel();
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

    //  ● SQL commands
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
