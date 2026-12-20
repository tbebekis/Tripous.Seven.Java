/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.util.List;

/** Owns the prepared statement and retains its SQL and ordered bindings for internal logging. */
final class SqlCommand implements AutoCloseable {
    private final String commandText;
    private final List<SqlParam> parameters;
    private final PreparedStatement statement;

    //  ● Construction
    /** Takes ownership of the prepared statement only. */
    SqlCommand(String commandText, List<SqlParam> parameters, PreparedStatement statement) {
        this.commandText = commandText;
        this.parameters = List.copyOf(parameters);
        this.statement = statement;
    }

    //  ● Properties
    /** Returns the JDBC SQL with positional markers. */
    String commandText() {
        return commandText;
    }
    /** Returns one entry per marker in binding order. */
    List<SqlParam> parameters() {
        return parameters;
    }
    /** Returns the statement for internal execution. */
    PreparedStatement statement() {
        return statement;
    }

    //  ● Lifetime
    /** Closes the statement without affecting the owning transaction or connection. */
    @Override
    public void close() throws SQLException {
        statement.close();
    }
}
