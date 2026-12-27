/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package minicrm.webapi.remoteoperations;

import tripous.data.Db;
import tripous.remoteops.*;

/** Toggles server SQL logging for an active administrator. */
@RemoteOperationName("App.ToggleLogSql")
public final class ToggleLogSqlOperation extends RemoteOperation {
    private static final Object lock = new Object();

    //  ● Construction
    /** Creates the handler for App.ToggleLogSql. */
    public ToggleLogSqlOperation() {
    }

    //  ● Execution
    /** Toggles server SQL logging for an active administrator. */
    @Override
    public RemoteResponse execute(RemoteRequest request) {
        var user = userContext() == null ? null : userContext().currentUser();
        if (user == null || !user.isActive() || !(user.isAdmin() || user.isGod()))
            throw new SecurityException("Administrator access is required to change SQL logging.");
        synchronized (lock) {
            boolean enabled = !Db.settings().logSqlStatements();
            Db.settings().setLogSqlStatements(enabled);
            var result = new RemoteResponse();
            result.setResult("Enabled", enabled);
            return result;
        }
    }
}
