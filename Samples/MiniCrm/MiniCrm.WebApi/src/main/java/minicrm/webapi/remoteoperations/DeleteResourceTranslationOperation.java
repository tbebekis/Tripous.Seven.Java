/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package minicrm.webapi.remoteoperations;

import java.sql.SQLException;

import tripous.data.ResourceTranslationService;
import tripous.data.SqlStores;
import tripous.remoteops.*;

/** Deletes one resource key across all languages. */
@RemoteOperationName("App.ResourceTranslations.Delete")
public final class DeleteResourceTranslationOperation extends ResourceTranslationOperation {
    //  ● Construction
    /** Creates the handler for App.ResourceTranslations.Delete. */
    public DeleteResourceTranslationOperation() {
    }

    //  ● Execution
    /** Deletes one resource key across all languages. */
    @Override
    public RemoteResponse execute(RemoteRequest request) throws SQLException {
        checkAccess();
        ResourceTranslationService.deleteResourceKey(SqlStores.createDefaultSqlStore(), getStringParam(request, "ResKey"));
        return new RemoteResponse();
    }
}
