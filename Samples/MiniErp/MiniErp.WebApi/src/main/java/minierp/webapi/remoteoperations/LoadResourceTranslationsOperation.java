/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package minierp.webapi.remoteoperations;

import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Map;

import tripous.data.JsonDataTable;
import tripous.data.ResourceTranslationService;
import tripous.data.SqlStores;
import tripous.remoteops.*;

/** Returns the translation table with its language column mappings. */
@RemoteOperationName("App.ResourceTranslations.Load")
public final class LoadResourceTranslationsOperation extends ResourceTranslationOperation {
    //  ● Construction
    /** Creates the handler for App.ResourceTranslations.Load. */
    public LoadResourceTranslationsOperation() {
    }

    //  ● Execution
    /** Returns the translation table with its language column mappings. */
    @Override
    public RemoteResponse execute(RemoteRequest request) throws SQLException {
        checkAccess();
        try (var tblTranslations = ResourceTranslationService.load(SqlStores.createDefaultSqlStore())) {
            var languages = new ArrayList<Map<String, Object>>();
            for (var col : tblTranslations.columns()) {
                if (col.extendedProperties().get("LanguageId") instanceof String id)
                    languages.add(Map.of("ColumnName", col.name(), "LanguageId", id, "ReadOnly", col.readOnly()));
            }
            var result = new RemoteResponse();
            result.setResult("Table", new JsonDataTable(tblTranslations));
            result.setResult("Languages", languages);
            return result;
        }
    }
}
