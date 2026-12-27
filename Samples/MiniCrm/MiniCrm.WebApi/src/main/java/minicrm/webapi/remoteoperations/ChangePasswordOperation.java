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

/** Changes the password and retains only the initiating session. */
@RemoteOperationName("AppUser.ChangePassword")
public final class ChangePasswordOperation extends PasswordOperation {
    //  ● Construction
    /** Creates the handler for AppUser.ChangePassword. */
    public ChangePasswordOperation() {
    }

    //  ● Execution
    /** Changes the password and retains only the initiating session. */
    @Override
    public RemoteResponse execute(RemoteRequest request) {
        String current = readText(request, "CurrentPassword");
        String next = readText(request, "NewPassword");
        if (current == null || current.isEmpty() || Strings.isBlank(next))
            return failure("The current and new passwords are required.");
        return executeAccountOperation((accounts, sessions) ->
                accounts.changePassword(userContext(), current, next, (transaction, id) ->
                        sessions.revokeForUser(transaction, id, userContext().sessionId())));
    }
}
