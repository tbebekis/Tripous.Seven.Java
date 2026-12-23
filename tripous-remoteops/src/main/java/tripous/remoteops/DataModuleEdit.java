/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.remoteops;

import tripous.data.DataModule;

import java.sql.SQLException;

/** Loads an existing item by its record ID. */
@RemoteOperationName("DataModule.Edit")
public class DataModuleEdit extends DataModuleRemoteOperation {
    //  ● Construction
    /** Creates the DataModule.Edit handler. */
    public DataModuleEdit() {
    }

    //  ● Execution
    /** Loads an existing item by its record ID. */
    @Override
    protected RemoteResponse executeModule(RemoteRequest request, DataModule module) throws SQLException {
        return createDataModuleResponse(module.jsonEdit(getStringParam(request, "Id")));
    }
}
