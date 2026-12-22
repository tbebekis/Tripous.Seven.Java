/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

import java.sql.SQLException;
import java.util.UUID;

/** Shared SQL for the system string resource table. */
final class ResourceTranslationService {
    //  ● Construction
    /** Prevents construction of this static service. */
    private ResourceTranslationService() {
    }

    //  ● Resource statements
    /** Reads all stored translations in key order. */
    static String selectResourcesSql(String table) {
        return "select LanguageId, ResKey, ResValue from " + table + " order by ResKey";
    }
    /** Leaves duplicate recovery to the caller that owns the transaction. */
    static TripousSqlException insertResource(SqlStore store, SqlTransactionContext context, String table,
                                              String languageId, String key, String value) throws SQLException {
        String sql = "insert into " + table + " (Id, LanguageId, ResKey, ResValue)"
                + " values (:Id, :LanguageId, :ResKey, :ResValue)";
        var params = new SqlParams().add("Id", UUID.randomUUID().toString()).add("LanguageId", languageId)
                .add("ResKey", key).add("ResValue", value);
        return store.insertOrGetDuplicate(context, sql, params);
    }
}
