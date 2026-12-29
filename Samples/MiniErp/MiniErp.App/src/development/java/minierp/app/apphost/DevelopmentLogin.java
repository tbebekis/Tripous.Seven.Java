/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package minierp.app.apphost;

import java.math.BigDecimal;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;

import tripous.AppUser;
import tripous.Strings;
import tripous.UserLevel;
import tripous.data.Config;
import tripous.data.DataTableDef;
import tripous.data.Db;
import tripous.data.DbConfig;
import tripous.data.SqlParams;
import tripous.data.SqlStores;

/** Optional sign-in for isolated development databases only. */
final class DevelopmentLogin {
    static final String APP_NAME = "Tripous.MiniErp.Java.Development";
    static final boolean DEBUG_MODE = true;

    //  ● Construction
    /** Prevents instantiation. */
    private DevelopmentLogin() {
    }

    //  ● Startup
    /** Resolves a named or sole active account and records the login in one transaction. */
    static AppUser signIn() throws SQLException {
        if (!"false".equalsIgnoreCase(Config.getValue("UseUsers"))) {
            return null;
        }
        String table = DbConfig.sysAppUserTableName();
        DataTableDef.validateIdentifier(table);
        String sql = "select Id, UserName, FullName, UserLevelId, CultureCode from " + table + " where IsActive <> 0";
        String name = System.getenv("TRIPOUS_MINI_ERP_DEBUG_USER");
        var params = new SqlParams();
        if (Strings.isBlank(name)) {
            sql = Db.getDefaultConnectionInfo().getSqlProvider().applyRowLimit(sql, 2);
        } else {
            sql += " and UserName = :UserName";
            params.add("UserName", Strings.trim(name));
        }
        var store = SqlStores.createDefaultSqlStore();
        try (var transaction = store.beginTransactionContext();
                var tblUsers = store.select(transaction, sql, params)) {
            if (tblUsers.rowCount() != 1) {
                return null;
            }
            var row = tblUsers.rows().getFirst();
            int level = new BigDecimal(row.get("UserLevelId").toString()).intValueExact();
            var user = AppUser.builder().id((String) row.get("Id")).userName((String) row.get("UserName"))
                    .fullName((String) row.get("FullName")).cultureCode((String) row.get("CultureCode"))
                    .userLevel(UserLevel.fromValue(level)).isActive(true).lastLoginAt(Instant.now()).build();
            String update = "update " + table + " set LastLoginAt = :UtcNow where Id = :Id"
                    + " and UserName = :UserName and UserLevelId = :LevelId and IsActive <> 0";
            var values = new SqlParams().add("UtcNow", LocalDateTime.ofInstant(user.lastLoginAt(), ZoneOffset.UTC))
                    .add("Id", user.id()).add("UserName", user.userName()).add("LevelId", level);
            if (store.execSql(transaction, update, values) != 1) {
                return null;
            }
            transaction.commit();
            return user;
        }
    }
}
