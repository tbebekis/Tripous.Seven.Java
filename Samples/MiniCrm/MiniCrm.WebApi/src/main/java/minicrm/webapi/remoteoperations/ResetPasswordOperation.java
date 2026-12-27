/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package minicrm.webapi.remoteoperations;

import tripous.Strings;
import tripous.remoteops.*;

/** Resets an account password and revokes all its sessions in the same transaction. */
@RemoteOperationName("AppUser.ResetPassword")
public final class ResetPasswordOperation extends PasswordOperation {
    //  ● Construction
    /** Creates the handler for AppUser.ResetPassword. */
    public ResetPasswordOperation() {
    }

    //  ● Execution
    /** Resets an account password and revokes all its sessions in the same transaction. */
    @Override
    public RemoteResponse execute(RemoteRequest request) {
        String id = readText(request, "UserId");
        String password = readText(request, "NewPassword");
        if (Strings.isBlank(id) || Strings.isBlank(password))
            return failure("The target account and new password are required.");
        return executeAccountOperation((accounts, sessions) ->
                accounts.resetPassword(userContext(), id, password, sessions::revokeForUser));
    }
}
