/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

import tripous.IExceptionData;
import tripous.TripousRuntimeException;

import java.sql.SQLException;
import java.util.List;
import java.util.Objects;

/** Applies one schema version and keeps diagnostics local to that execution. */
final class SchemaExecutor {
    private final SqlStore store;
    private final SqlProvider provider;
    private String phase = "Create objects";
    private String operation = "Begin transaction";
    private String sqlText;

    //  ● Private methods
    /** Starts a diagnostic step without carrying over the previous statement. */
    private void beginOperation(String description) {
        operation = description;
        sqlText = null;
    }
    /** Expands portable tokens while retaining the original SQL for diagnostics. */
    private void executeSql(SqlTransactionContext context, String description, String statement) throws SQLException {
        operation = description;
        sqlText = statement;
        store.execSql(context, provider.replaceDataTypePlaceholders(statement));
    }
    /** Executes nonblank statements in declaration order. */
    private void executeStatements(SqlTransactionContext context, String description, List<String> statements)
            throws SQLException {
        for (String statement : statements) {
            if (statement != null && !statement.isBlank()) {
                executeSql(context, description, statement);
            }
        }
    }
    /** Creates missing objects by name and commits the first group of statements. */
    private void createObjects(SchemaVersion version) throws SQLException {
        try (var context = store.beginTransactionContext()) {
            executeStatements(context, "Statement before", version.statementsBefore());
            for (var table : version.tables()) {
                beginOperation("Check table " + table.name());
                if (!store.tableExists(context, table.name())) {
                    operation = "Create table " + table.name();
                    sqlText = table.sqlText();
                    store.createTable(context, sqlText);
                }
            }
            for (var view : version.views()) {
                beginOperation("Check view " + view.name());
                if (!store.viewExists(context, view.name())) {
                    executeSql(context, "Create view " + view.name(), view.sqlText());
                }
            }
            executeStatements(context, "Statement before first commit", version.statements());
            beginOperation("Commit transaction");
            context.commit();
        }
    }
    /** Runs changes requiring the first commit and records the version in the same second transaction. */
    private void completeVersion(SchemaVersion version, ITransactionAction afterExecute) throws SQLException {
        phase = "Subsequent structural statements";
        beginOperation("Begin transaction");
        try (var context = store.beginTransactionContext()) {
            executeStatements(context, "Statement after", version.statementsAfter());
            beginOperation("Record schema version");
            if (afterExecute != null) {
                afterExecute.execute(context);
            }
            beginOperation("Commit transaction");
            context.commit();
        }
    }
    /** Attaches the C# schema diagnostics without placing SQL in the exception message. */
    private void addDiagnostics(IExceptionData error, String domain, String connection, int version) {
        var data = error.data();
        data.put("Schema.Domain", domain);
        data.put("Schema.Connection", connection);
        data.put("Schema.Version", version);
        data.put("Schema.Phase", phase);
        data.put("Schema.Operation", operation);
        if (sqlText != null) {
            data.put("Schema.SqlText", sqlText);
        }
        data.put("Schema.Recovery",
                "Earlier structural changes may have been committed; inspect the database before retrying.");
    }

    //  ● Construction
    /** Creates a store for one upgrade without sharing mutable execution state. */
    private SchemaExecutor(DbConnectionInfo info) {
        store = new SqlStore(info);
        provider = info.getSqlProvider();
    }

    //  ● Execution
    /** Applies a version in two transactions with an optional final action before the second commit. */
    static void execute(SchemaVersion version, DbConnectionInfo info, String domain, ITransactionAction afterExecute)
            throws SQLException {
        Objects.requireNonNull(version, "version");
        var executor = new SchemaExecutor(Objects.requireNonNull(info, "info"));
        try {
            executor.createObjects(version);
            executor.completeVersion(version, afterExecute);
        } catch (SQLException ex) {
            var error = TripousSqlException.wrap(ex);
            executor.addDiagnostics(error, domain, info.name(), version.version());
            throw error;
        } catch (RuntimeException ex) {
            var error = TripousRuntimeException.wrap(ex);
            executor.addDiagnostics(error, domain, info.name(), version.version());
            throw error;
        }
    }
}
