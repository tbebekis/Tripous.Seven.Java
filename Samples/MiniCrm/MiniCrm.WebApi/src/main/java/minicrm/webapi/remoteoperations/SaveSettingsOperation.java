/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package minicrm.webapi.remoteoperations;

import java.sql.SQLException;
import java.util.Map;

import minicrm.lib.AppSettings;
import tripous.Json;
import tripous.remoteops.*;

/** Applies an object containing changes to a permitted settings scope. */
@RemoteOperationName("Settings.Save")
public final class SaveSettingsOperation extends RemoteOperation {
    //  ● Construction
    /** Creates the handler for Settings.Save. */
    public SaveSettingsOperation() {
    }

    //  ● Execution
    /** Applies an object containing changes to a permitted settings scope. */
    @Override
    public RemoteResponse execute(RemoteRequest request) throws SQLException {
        if (!(request.findParam("Changes") instanceof Map<?, ?> changes))
            throw new IllegalArgumentException("Settings changes are required.");
        AppSettings.saveJson(Json.serialize(changes), userContext());
        return new RemoteResponse();
    }
}
