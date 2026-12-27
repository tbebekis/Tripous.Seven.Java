/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package minicrm.webapi.remoteoperations;

import java.sql.SQLException;

import tripous.data.*;
import tripous.remoteops.*;

/** Saves one translation for an active, non-English language. */
@RemoteOperationName("App.ResourceTranslations.Save")
public final class SaveResourceTranslationOperation extends ResourceTranslationOperation {
    //  ● Construction
    /** Creates the handler for App.ResourceTranslations.Save. */
    public SaveResourceTranslationOperation() {
    }

    //  ● Execution
    /** Saves one translation for an active, non-English language. */
    @Override
    public RemoteResponse execute(RemoteRequest request) throws SQLException {
        checkAccess();
        String id = getStringParam(request, "LanguageId");
        var store = SqlStores.createDefaultSqlStore();
        String table = DbConfig.sysLangTableName();
        DataTableDef.validateIdentifier(table);
        String sql = "select Code, CultureName from " + table + " where Id = :Id and IsActive <> 0";
        try (var tblLanguages = store.select(sql, new SqlParams().add("Id", id))) {
            if (tblLanguages.rowCount() != 1)
                throw new IllegalArgumentException("An active language is required.");
            var row = tblLanguages.rows().getFirst();
            String culture = (String) row.get("CultureName");
            if ("EN".equalsIgnoreCase((String) row.get("Code")) || "en".equalsIgnoreCase(culture)
                    || culture != null && culture.regionMatches(true, 0, "en-", 0, 3))
                throw new IllegalStateException("The English source column is read-only.");
        }
        ResourceTranslationService.save(store, id, getStringParam(request, "ResKey"), getStringParam(request, "ResValue"));
        return new RemoteResponse();
    }
}
