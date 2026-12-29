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
import tripous.Strings;
import tripous.data.DataModule;
import tripous.remoteops.*;

/** Posts a saved document and returns its assigned code. */
@RemoteOperationName("Document.Post")
public final class DocumentPostOperation extends DataModuleRemoteOperation {
    //  ● Construction
    /** Creates the handler for Document.Post. */
    public DocumentPostOperation() {
    }

    //  ● Execution
    /** Posts a saved document and returns its assigned code. */
    @Override
    protected RemoteResponse executeModule(RemoteRequest request, DataModule module) throws SQLException {
        if (!(module instanceof DocumentDataModule document))
            throw new IllegalArgumentException("The selected module does not support document posting.");
        String id = getStringParam(request, "Id");
        if (Strings.isBlank(id))
            throw new IllegalArgumentException("A document Id is required.");
        if (!document.edit(id))
            throw new IllegalArgumentException("Document '" + id + "' was not found in module '" + module.name() + "'.");
        String code = document.post();
        var result = new RemoteResponse();
        result.setResult("Id", id);
        result.setResult("Code", code);
        return result;
    }
}
