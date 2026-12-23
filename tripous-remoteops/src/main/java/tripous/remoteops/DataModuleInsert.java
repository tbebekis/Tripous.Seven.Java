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

/** Starts a new item with the module's insertion defaults. */
@RemoteOperationName("DataModule.Insert")
public class DataModuleInsert extends DataModuleRemoteOperation {
    //  ● Construction
    /** Creates the DataModule.Insert handler. */
    public DataModuleInsert() {
    }

    //  ● Execution
    /** Starts a new item with the module's insertion defaults. */
    @Override
    protected RemoteResponse executeModule(RemoteRequest request, DataModule module) throws SQLException {
        return createDataModuleResponse(module.jsonInsert());
    }
}
