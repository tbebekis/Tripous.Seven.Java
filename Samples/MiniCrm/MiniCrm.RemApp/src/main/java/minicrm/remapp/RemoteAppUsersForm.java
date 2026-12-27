/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package minicrm.remapp;

import java.util.concurrent.CompletionStage;

import minicrm.remapp.apphost.AppHost;
import tripous.UserContext;
import tripous.desktop.fx.SysAppUsersForm;

/** Administers accounts through the API using the shared profile editor. */
public final class RemoteAppUsersForm extends SysAppUsersForm {
    //  ● Construction
    /** Creates the remote profile editor for the session registry. */
    public RemoteAppUsersForm() {
    }

    //  ● Account administration
    /** Checks the signed-in actor without requiring a local database module. */
    @Override
    protected boolean canManageAccounts() {
        var context = dataFormContext().userContext();
        var user = context == null ? null : context.currentUser();
        return user != null && user.isActive() && (user.isAdmin() || user.isGod());
    }
    /** Creates a standard user and lets the shared form refresh its list. */
    @Override
    protected CompletionStage<Void> createAccountAsync(String userName, String fullName, String password) {
        return AppHost.createUser(userName, fullName, password);
    }
    /** Uses the authenticated API session for the captured profile identifier. */
    @Override
    protected CompletionStage<Void> resetAccountPasswordAsync(UserContext context, String userId, String password) {
        return AppHost.resetPassword(userId, password);
    }
}
