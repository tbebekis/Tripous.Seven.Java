/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.EnumSet;
import java.util.List;

/** PostgreSQL database access through the standard JDBC API. */
public final class SqlProviderPostgreSql extends SqlProvider {
    private static final String prefix = "jdbc:postgresql:";
    private static final String sequenceSql = """
            SELECT 1 FROM pg_catalog.pg_class
            WHERE oid = pg_catalog.to_regclass(:GeneratorName) AND relkind = 'S'
            """;

    //  ● Private methods
    /** Finds the database component in both short and network JDBC URLs. */
    private static int databaseStart(String url) {
        if (!url.startsWith(prefix)) {
            throw new IllegalArgumentException("Expected a PostgreSQL JDBC URL.");
        }
        if (!url.startsWith("//", prefix.length())) {
            return prefix.length();
        }
        int slash = url.indexOf('/', prefix.length() + 2);
        if (slash < 0 || slash > databaseEnd(url)) {
            throw new IllegalArgumentException("Missing database path in PostgreSQL JDBC URL.");
        }
        return slash + 1;
    }
    /** Keeps driver options separate from the encoded database name. */
    private static int databaseEnd(String url) {
        int query = url.indexOf('?');
        return query < 0 ? url.length() : query;
    }
    /** Executes an administration query on the supplied connection. */
    private Object scalar(Connection connection, String sql, SqlParams params) throws SQLException {
        try (var command = createCommand(connection, sql, params);
             var rows = command.statement().executeQuery()) {
            return rows.next() ? rows.getObject(1) : null;
        }
    }
    /** Rejects identifiers the server would silently truncate. */
    private void checkLength(Connection connection, String name) throws SQLException {
        String sql = "SELECT octet_length(:Name) <= current_setting('max_identifier_length')::integer";
        if (!Boolean.TRUE.equals(scalar(connection, sql, new SqlParams().add("Name", name)))) {
            throw new IllegalArgumentException("The name exceeds the PostgreSQL identifier limit.");
        }
    }
    /** Checks whether the search path resolves the given name to a sequence. */
    private boolean hasSequence(Connection connection, String name) throws SQLException {
        return scalar(connection, sequenceSql, new SqlParams().add("GeneratorName", name)) != null;
    }

    //  ● Construction
    /** Creates a stateless PostgreSQL provider. */
    public SqlProviderPostgreSql() {
    }

    //  ● Database metadata
    /** Infers the logical type of a missing field definition from a physical column. */
    @Override
    DataFieldType getMetadataFieldType(DbMetaColumn column) {
        String type = column.dataType();
        return switch (type) {
            case "int2", "int4" -> DataFieldType.Integer;
            case "int8" -> DataFieldType.Int64;
            case "varchar", "bpchar", "name" -> DataFieldType.String;
            case "text" -> DataFieldType.TextBlob;
            case "numeric" -> DataFieldType.Decimal;
            case "float4", "float8" -> DataFieldType.Double;
            case "date" -> DataFieldType.Date;
            case "timestamp" -> DataFieldType.DateTime;
            case "bytea" -> DataFieldType.Blob;
            default -> super.getMetadataFieldType(column);
        };
    }

    //  ● SQL errors
    /** Recognizes duplicate primary and unique keys reported by PostgreSQL. */
    @Override
    public boolean isUniqueConstraintViolation(SQLException error) {
        return matchesSqlError(error, sql -> "23505".equals(sql.getSQLState()));
    }

    //  ● Properties
    /** Selects PostgreSQL syntax during SQL scanning. */
    @Override
    public DbServerType serverType() {
        return DbServerType.PostgreSql;
    }
    /** Returns the conventional administrator name. */
    @Override
    public String superUser() {
        return "postgres";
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

    //  ● Database administration
    /** Checks the JDBC scheme before opening a connection. */
    @Override
    public JdbcConnectionSettings normalizeConnectionString(JdbcConnectionSettings settings) {
        databaseStart(settings.url());
        return settings;
    }
    /** Returns the decoded database name without driver options. */
    @Override
    public String getDatabaseName(JdbcConnectionSettings settings) {
        String url = settings.url();
        return URLDecoder.decode(url.substring(databaseStart(url), databaseEnd(url)), StandardCharsets.UTF_8);
    }
    /** Creates a missing UTF-8 database through the postgres maintenance database in auto-commit mode. */
    @Override
    public boolean createDatabase(JdbcConnectionSettings settings) throws SQLException {
        String name = getDatabaseName(settings);
        if (name.isBlank()) {
            throw new IllegalArgumentException("A database name is required.");
        }
        try (var existing = openConnection(settings)) {
            return false;
        } catch (SQLException ex) {
            if (!"3D000".equals(ex.getSQLState())) {
                throw ex;
            }
        }
        String url = settings.url();
        String maintenance = url.substring(0, databaseStart(url)) + "postgres" + url.substring(databaseEnd(url));
        try (var connection = openConnection(new JdbcConnectionSettings(maintenance, settings.properties()))) {
            checkLength(connection, name);
            String sql = "CREATE DATABASE " + quoteName(name) + " ENCODING 'UTF8'";
            try (var command = createCommand(connection, sql, new SqlParams())) {
                command.statement().executeUpdate();
            } catch (SQLException ex) {
                if ("42P04".equals(ex.getSQLState()) || ("23505".equals(ex.getSQLState())
                        && scalar(connection, "SELECT 1 FROM pg_catalog.pg_database WHERE datname = :Name",
                        new SqlParams().add("Name", name)) != null)) {
                    return false;
                }
                throw ex;
            }
        }
        if (!waitUntilDatabaseReady(settings, 10, 1000)) {
            throw new SQLException("The new PostgreSQL database did not accept a connection.");
        }
        return true;
    }

    //  ● SQL expressions
    /** Returns the server clock in UTC. */
    @Override
    public String serverDateTimeSql() {
        return "SELECT CURRENT_TIMESTAMP AT TIME ZONE 'UTC'";
    }
    /** Resolves ordinary, partitioned and foreign tables through the search path. */
    @Override
    public String tableExistsSql() {
        return "SELECT relname FROM pg_catalog.pg_class WHERE oid = pg_catalog.to_regclass(:TableName) AND relkind IN ('r', 'p', 'f')";
    }
    /** Resolves views and materialized views through the search path. */
    @Override
    public String viewExistsSql() {
        return "SELECT relname FROM pg_catalog.pg_class WHERE oid = pg_catalog.to_regclass(:ViewName) AND relkind IN ('v', 'm')";
    }
    /** Locks matching rows and returns only the requested fields. */
    @Override
    public String selectRowsForUpdateSql(String tableName, String keyFieldName, List<String> fieldNames,
            int parameterCount) {
        return buildRowsForUpdateSql(tableName, keyFieldName, fieldNames, parameterCount,
                false, "", " FOR UPDATE");
    }
    /** Locks the selected row until the transaction ends. */
    @Override
    public String selectForUpdateSql(String tableName, String fieldName) {
        return lockingSelect(tableName, fieldName, "", " FOR UPDATE");
    }

    //  ● SQL type definitions
    /** PostgreSQL varchar stores Unicode text in UTF-8 databases. */
    @Override
    public String nVarcharSql() {
        return "varchar";
    }
    /** Returns the double precision floating point type. */
    @Override
    public String floatSql() {
        return "double precision";
    }
    /** Returns the binary string type. */
    @Override
    public String blobSql() {
        return "bytea";
    }
    /** Leaves nullable fields unconstrained. */
    @Override
    public String nullSql() {
        return " ";
    }

    //  ● Table alterations
    /** Supports every direct alteration defined by Tripous. */
    @Override
    public EnumSet<AlterTableType> supportedAlterTableTypes() {
        return AlterTableType.all();
    }

    //  ● Key generation
    /** Returns the key produced by this INSERT, independently of any trigger sequences. */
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
    /** Advances a named sequence on the caller's connection. */
    @Override
    public String nextIdByGeneratorSql(String generatorName) {
        checkIdentifier(generatorName);
        return "SELECT pg_catalog.nextval('" + generatorName + "')";
    }
    /** Checks for a visible sequence with the given name. */
    @Override
    public boolean generatorExists(JdbcConnectionSettings settings, String generatorName) throws SQLException {
        checkIdentifier(generatorName);
        try (var connection = openConnection(settings)) {
            return hasSequence(connection, generatorName);
        }
    }
    /** Creates a sequence and verifies that a different relation did not occupy its name. */
    @Override
    public void createGenerator(JdbcConnectionSettings settings, String generatorName) throws SQLException {
        checkIdentifier(generatorName);
        try (var context = beginTransactionContext(settings)) {
            var connection = context.activeConnection();
            checkLength(connection, generatorName);
            String sql = "CREATE SEQUENCE IF NOT EXISTS " + generatorName;
            try (var command = createCommand(connection, sql, new SqlParams())) {
                command.statement().executeUpdate();
            }
            if (!hasSequence(connection, generatorName)) {
                throw new IllegalStateException("The name does not resolve to a PostgreSQL sequence.");
            }
            context.commit();
        }
    }
    /** Sets the last value of a named sequence. */
    @Override
    public void setGeneratorTo(JdbcConnectionSettings settings, String generatorName, long value) throws SQLException {
        checkIdentifier(generatorName);
        try (var connection = openConnection(settings)) {
            scalar(connection, "SELECT pg_catalog.setval(:GeneratorName::regclass, :Value)",
                    new SqlParams().add("GeneratorName", generatorName).add("Value", value));
        }
    }
    /** Prefers the single primary key's attached sequence, then the conventional G_ sequence. */
    @Override
    public void setTableGeneratorTo(JdbcConnectionSettings settings, String tableName, long value) throws SQLException {
        checkIdentifier(tableName);
        String sql = """
                SELECT pg_catalog.setval(
                    COALESCE(
                        (SELECT pg_catalog.pg_get_serial_sequence(:TableName, a.attname)::regclass
                         FROM pg_catalog.pg_index i
                         JOIN pg_catalog.pg_attribute a ON a.attrelid = i.indrelid AND a.attnum = i.indkey[0]
                         WHERE i.indrelid = pg_catalog.to_regclass(:TableName)
                             AND i.indisprimary AND i.indnkeyatts = 1),
                        (SELECT c.oid::regclass FROM pg_catalog.pg_class c
                         WHERE c.oid = pg_catalog.to_regclass(:GeneratorName) AND c.relkind = 'S')
                    ), :Value)
                """;
        var params = new SqlParams().add("TableName", tableName).add("GeneratorName", "G_" + tableName).add("Value", value);
        try (var connection = openConnection(settings)) {
            if (scalar(connection, sql, params) == null) {
                throw new IllegalStateException("No PostgreSQL sequence was found for table '" + tableName + "'.");
            }
        }
    }
}
