/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package minierp.webapi.remoteoperations;

import java.sql.SQLException;

import minierp.lib.AppSettings;
import tripous.Json;
import tripous.remoteops.*;

/** Returns the settings packet available to the current session. */
@RemoteOperationName("Settings.Load")
public final class LoadSettingsOperation extends RemoteOperation {
    //  ● Construction
    /** Creates the handler for Settings.Load. */
    public LoadSettingsOperation() {
    }

    //  ● Execution
    /** Returns the settings packet available to the current session. */
    @Override
    public RemoteResponse execute(RemoteRequest request) throws SQLException {
        var result = new RemoteResponse();
        result.setResult("Settings", Json.deserialize(AppSettings.loadJson(userContext()), Object.class));
        return result;
    }
}
