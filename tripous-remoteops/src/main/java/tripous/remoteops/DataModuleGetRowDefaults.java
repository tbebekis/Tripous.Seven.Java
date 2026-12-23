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

/** Returns a new row for the specified table and parent in the supplied item tree. */
@RemoteOperationName("DataModule.GetRowDefaults")
public class DataModuleGetRowDefaults extends DataModuleRemoteOperation {
    //  ● Construction
    /** Creates the DataModule.GetRowDefaults handler. */
    public DataModuleGetRowDefaults() {
    }

    //  ● Execution
    /** Returns a new row for the specified table and parent in the supplied item tree. */
    @Override
    protected RemoteResponse executeModule(RemoteRequest request, DataModule module) throws SQLException {
        var packet = getDataModulePacket(request);
        var response = new RemoteResponse();
        response.setResult("Table", module.jsonGetRowDefaults(getStringParam(request, "TableName"),
                getStringParam(request, "ParentId"), packet));
        return response;
    }
}
