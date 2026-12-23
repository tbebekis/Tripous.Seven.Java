/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.remoteops;

import tripous.data.DataModule;
import tripous.data.TableSetResultStatus;

import java.sql.SQLException;

/** Commits the supplied item tree and returns its reloaded packet. */
@RemoteOperationName("DataModule.Commit")
public class DataModuleCommit extends DataModuleRemoteOperation {
    //  ● Construction
    /** Creates the DataModule.Commit handler. */
    public DataModuleCommit() {
    }

    //  ● Execution
    /** Commits the supplied item tree and returns its reloaded packet. */
    @Override
    protected RemoteResponse executeModule(RemoteRequest request, DataModule module) throws SQLException {
        return createDataModuleResponse(module.jsonCommit(getDataModulePacket(request)));
    }
    /** Publishes the ID after a confirmed commit, even if subsequent work failed. */
    @Override
    protected void addOperationResults(RemoteResponse response, DataModule module) {
        var result = module == null ? null : module.lastTableSetResult();
        if (result != null && result.id() != null && (result.status() == TableSetResultStatus.Success
                || result.status() == TableSetResultStatus.AfterCommitFailed)) {
            response.setResult("Id", result.id());
        }
    }
}
