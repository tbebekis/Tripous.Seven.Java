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
import java.util.Objects;

/**
 * Owns one JDBC connection and a single transaction. Use try-with-resources and commit explicitly.
 * Confine the context to the operation that obtained it from the provider.
 */
public final class SqlTransactionContext implements AutoCloseable {
    private final Connection connection;
    private boolean beginCalled;
    private boolean active;
    private boolean completed;
    private boolean closed;

    //  ● Internal transaction startup
    /** Starts a transaction using the selected provider's isolation policy. */
    @FunctionalInterface
    interface ITransactionStarter {
        /** Configures the owned connection and disables auto-commit. */
        void begin(Connection connection) throws SQLException;
    }

    //  ● Private methods
    /** Reports cleanup failures without replacing the original operation's exception. */
    private static void logError(String message, Exception error) {
        // TODO: Route cleanup failures through Sys.logError when available.
        System.getLogger(SqlTransactionContext.class.getName()).log(System.Logger.Level.ERROR, message, error);
    }

    //  ● Construction
    /** Takes exclusive ownership of a fresh provider connection. */
    SqlTransactionContext(Connection connection) {
        this.connection = Objects.requireNonNull(connection, "connection");
    }

    //  ● Internal access
    /** Allows only one start attempt, even if the driver rejects the request. */
    void beginTransaction(ITransactionStarter starter) throws SQLException {
        if (closed || beginCalled) {
            throw new IllegalStateException("The context cannot start another transaction.");
        }
        beginCalled = true;
        if (connection.isClosed() || !connection.getAutoCommit()) {
            throw new SQLException("A fresh open connection in auto-commit mode is required.");
        }
        starter.begin(connection);
        active = true;
    }
    /** Supplies a connection only while this context has an active transaction. */
    Connection activeConnection() {
        if (!isActive()) {
            throw new IllegalStateException("There is no active transaction.");
        }
        return connection;
    }

    //  ● Properties
    /** Returns whether the transaction can still be committed or rolled back. */
    public boolean isActive() {
        return active && !closed;
    }
    /** Returns whether an explicit commit or rollback succeeded. */
    public boolean isCompleted() {
        return completed;
    }

    //  ● Transaction control
    /** Marks completion only after the driver confirms the commit. */
    public void commit() throws SQLException {
        activeConnection().commit();
        completed = true;
        active = false;
    }
    /** Rolls back explicitly so the caller can verify success before restoring in-memory data. */
    public void rollback() throws SQLException {
        activeConnection().rollback();
        completed = true;
        active = false;
    }
    /** Attempts rollback and releases the connection once, logging each cleanup failure. */
    @Override
    public void close() {
        if (closed) {
            return;
        }
        closed = true;
        try {
            if (active) {
                connection.rollback();
            }
        } catch (Exception ex) {
            logError("Transaction cleanup rollback failed.", ex);
        } finally {
            try {
                connection.close();
            } catch (Exception ex) {
                logError("Transaction connection cleanup failed.", ex);
            }
        }
    }
}
