/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package minierp.webapi.remoteoperations;

import java.sql.SQLException;

import minierp.lib.DocumentDataModule;
import tripous.data.DataModule;
import tripous.remoteops.*;

/** Recalculates the working draft without saving it. */
@RemoteOperationName("Document.Calculate")
public final class DocumentCalculateOperation extends DataModuleRemoteOperation {
    //  ● Construction
    /** Creates the handler for Document.Calculate. */
    public DocumentCalculateOperation() {
    }

    //  ● Execution
    /** Recalculates the working draft without saving it. */
    @Override
    protected RemoteResponse executeModule(RemoteRequest request, DataModule module) throws SQLException {
        if (!(module instanceof DocumentDataModule document))
            throw new IllegalArgumentException("The selected module does not support document calculation.");
        return createDataModuleResponse(document.jsonCalculate(getDataModulePacket(request),
                getStringParam(request, "TableName"), getStringParam(request, "FieldName"), getStringParam(request, "RowKey")));
    }
}
