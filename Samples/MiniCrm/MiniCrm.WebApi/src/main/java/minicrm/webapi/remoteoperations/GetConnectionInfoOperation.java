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

/** Returns non-secret connection metadata to an active administrator. */
@RemoteOperationName("App.ConnectionInfo")
public final class GetConnectionInfoOperation extends RemoteOperation {
    //  ● Construction
    /** Creates the handler for App.ConnectionInfo. */
    public GetConnectionInfoOperation() {
    }

    //  ● Execution
    /** Returns non-secret connection metadata to an active administrator. */
    @Override
    public RemoteResponse execute(RemoteRequest request) {
        var user = userContext() == null ? null : userContext().currentUser();
        if (user == null || !user.isActive() || !(user.isAdmin() || user.isGod()))
            throw new SecurityException("Administrator access is required.");
        var connection = Db.getDefaultConnectionInfo();
        var result = new RemoteResponse();
        result.setResult("Name", connection.name());
        result.setResult("Provider", connection.dbServerType().name());
        result.setResult("CommandTimeout", connection.commandTimeoutSeconds());
        return result;
    }
}
