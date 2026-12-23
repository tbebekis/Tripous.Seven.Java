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

/** Deletes an item using the registered module's version policy. */
@RemoteOperationName("DataModule.Delete")
public class DataModuleDelete extends DataModuleRemoteOperation {
    //  ● Construction
    /** Creates the DataModule.Delete handler. */
    public DataModuleDelete() {
    }

    //  ● Execution
    /** Deletes an item using the registered module's version policy. */
    @Override
    protected RemoteResponse executeModule(RemoteRequest request, DataModule module) throws SQLException {
        String id = getStringParam(request, "Id");
        // An explicitly null version must fail the versioned overload's validation.
        if (request.params() != null && request.params().containsKey("ExpectedRowVersion")) {
            module.jsonDelete(id, getStringParam(request, "ExpectedRowVersion"));
        } else {
            module.jsonDelete(id);
        }
        var response = new RemoteResponse();
        response.setResult("Success", true);
        return response;
    }
}
