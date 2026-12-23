/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.remoteops;

import tripous.data.DataModule;
import tripous.data.JsonSelectFilters;

import java.sql.SQLException;

/** Runs a registered list query and reports the name selected by the module. */
@RemoteOperationName("DataModule.SelectList")
public class DataModuleSelectList extends DataModuleRemoteOperation {
    //  ● Construction
    /** Creates the DataModule.SelectList handler. */
    public DataModuleSelectList() {
    }

    //  ● Execution
    /** Runs a registered list query and reports the name selected by the module. */
    @Override
    protected RemoteResponse executeModule(RemoteRequest request, DataModule module) throws SQLException {
        var filters = JsonSelectFilters.from(request.findParam("Filters"));
        var result = module.jsonSelectList(getStringParam(request, "SelectName"), filters);
        var response = new RemoteResponse();
        response.setResult("Table", result.table());
        response.setResult("SelectName", result.selectedName());
        return response;
    }
}
