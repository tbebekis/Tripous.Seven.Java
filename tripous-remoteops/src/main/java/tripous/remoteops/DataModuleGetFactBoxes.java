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

/** Returns the visible FactBoxes and their count for the selected item. */
@RemoteOperationName("DataModule.GetFactBoxes")
public class DataModuleGetFactBoxes extends DataModuleRemoteOperation {
    //  ● Construction
    /** Creates the DataModule.GetFactBoxes handler. */
    public DataModuleGetFactBoxes() {
    }

    //  ● Execution
    /** Returns the visible FactBoxes and their count for the selected item. */
    @Override
    protected RemoteResponse executeModule(RemoteRequest request, DataModule module) throws SQLException {
        String id = getStringParam(request, "KeyValue");
        if (id.isBlank()) {
            id = getStringParam(request, "Id");
        }
        var boxes = module.jsonGetFactBoxes(id);
        var response = new RemoteResponse();
        response.setResult("FactBoxes", boxes);
        response.setResult("FactBoxCount", boxes.size());
        return response;
    }
}
