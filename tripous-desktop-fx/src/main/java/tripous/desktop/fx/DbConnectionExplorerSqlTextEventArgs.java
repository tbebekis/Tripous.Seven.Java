/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.desktop.fx;

import tripous.data.DbConnectionInfo;

/** Supplies SQL text for the editor together with its originating connection. */
public class DbConnectionExplorerSqlTextEventArgs extends DbConnectionExplorerEventArgs {
    private final String sqlText;

    //  ● Construction
    /** Captures the connection and the requested text. */
    public DbConnectionExplorerSqlTextEventArgs(DbConnectionInfo connectionInfo, String sqlText) {
        super(connectionInfo);
        this.sqlText = sqlText;
    }

    //  ● Properties
    /** Returns the SQL text to display. */
    public String sqlText() {
        return sqlText;
    }
}
