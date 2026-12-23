/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.remoteops;

import tripous.data.DataModule;

/** Returns the initial module metadata and empty working tables. */
@RemoteOperationName("DataModule.Initialize")
public class DataModuleInitialize extends DataModuleRemoteOperation {
    //  ● Construction
    /** Creates the DataModule.Initialize handler. */
    public DataModuleInitialize() {
    }

    //  ● Execution
    /** Returns the initial module metadata and empty working tables. */
    @Override
    protected RemoteResponse executeModule(RemoteRequest request, DataModule module) {
        return createDataModuleResponse(module.jsonInitialize());
    }
}
