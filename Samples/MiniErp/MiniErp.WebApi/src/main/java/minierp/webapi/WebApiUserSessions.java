/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package minierp.webapi;

import java.sql.SQLException;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.StringJoiner;

import tripous.data.*;

/** Maintains the shared session table without depending on an HTTP framework. */
public final class WebApiUserSessions {
    private final DbConnectionInfo connection;
    private final SqlStore store;

    //  ● Construction
    /** Uses the application's configured database. */
    public WebApiUserSessions(DbConnectionInfo connection) {
        this.connection = connection;
        store = new SqlStore(connection);
    }

    //  ● Sessions
    /** Invalidates all sessions of the specified user. */
    public void revokeForUser(SqlTransactionContext transaction, String userId) throws SQLException {
        revokeForUser(transaction, userId, null);
    }
    /** Optionally retains the session that initiated a password change. */
    public void revokeForUser(SqlTransactionContext transaction, String userId, String retainedSessionId) throws SQLException {
        String sql = "update AppUserSession set RevokedAt = :UtcNow where AppUserId = :UserId and RevokedAt is null";
        var params = new SqlParams().add("UtcNow", LocalDateTime.now(ZoneOffset.UTC)).add("UserId", userId);
        if (retainedSessionId != null && !retainedSessionId.isEmpty()) {
            sql += " and Id <> :RetainedSessionId";
            params.add("RetainedSessionId", retainedSessionId);
        }
        store.execSql(transaction, sql, params);
    }
    /** Deletes at most one batch, checking expiry again at deletion time. */
    public int deleteInactiveBatch(LocalDateTime utcNow, int batchSize) throws SQLException {
        if (batchSize <= 0) {
            throw new IllegalArgumentException("The session batch size must be positive.");
        }
        String inactive = "(ExpiresAt <= :UtcNow or RevokedAt is not null)";
        String sql = connection.getSqlProvider().applyRowLimit(
                "select Id from AppUserSession where " + inactive + " order by Id", batchSize);
        var params = new SqlParams().add("UtcNow", utcNow);
        try (var tbl = store.select(sql, params)) {
            if (tbl.rowCount() == 0) {
                return 0;
            }
            var ids = new StringJoiner(", ");
            int index = 0;
            for (var row : tbl.rows()) {
                String name = "Id" + index++;
                params.add(name, row.get("Id"));
                ids.add(":" + name);
            }
            return store.execSql("delete from AppUserSession where Id in (" + ids + ") and " + inactive, params);
        }
    }
}
