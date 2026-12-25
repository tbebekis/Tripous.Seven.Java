/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.desktop.fx;

import tripous.data.DbConnectionInfo;

/** Identifies the connection selected by the explorer or requested for interactive SQL. */
public class DbConnectionExplorerEventArgs {
    private final DbConnectionInfo connectionInfo;

    //  ● Construction
    /** Captures the connection at the time of the event. */
    public DbConnectionExplorerEventArgs(DbConnectionInfo connectionInfo) {
        this.connectionInfo = connectionInfo;
    }

    //  ● Properties
    /** Returns the connection, or null when the selection was cleared. */
    public DbConnectionInfo connectionInfo() {
        return connectionInfo;
    }
}
