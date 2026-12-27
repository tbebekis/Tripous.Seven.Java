/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package minicrm.app;

import java.sql.SQLException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CompletionStage;

import minicrm.lib.WebApiUserSessions;
import tripous.UserContext;
import tripous.data.AppUserAccounts;
import tripous.data.Db;
import tripous.desktop.fx.SysAppUsersForm;

/** Resets account passwords and revokes the affected user's remote sessions. */
public final class CrmAppUsersForm extends SysAppUsersForm {
    //  ● Account administration
    /** Performs both writes in the account service's transaction. */
    @Override
    protected CompletionStage<Void> resetAccountPasswordAsync(UserContext context, String userId, String password) {
        var connection = Db.getConnectionInfo(moduleDef().connectionName());
        var accounts = new AppUserAccounts(connection);
        var sessions = new WebApiUserSessions(connection);
        return CompletableFuture.runAsync(() -> {
            try {
                accounts.resetPassword(context, userId, password, sessions::revokeForUser);
            } catch (SQLException failure) {
                throw new CompletionException(failure);
            }
        });
    }
}
