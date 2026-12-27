/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package minicrm.webapi.remoteoperations;

import tripous.remoteops.*;

/** Creates a user through the administrator account service. */
@RemoteOperationName("AppUser.Create")
public final class CreateUserOperation extends PasswordOperation {
    //  ● Construction
    /** Creates the handler for AppUser.Create. */
    public CreateUserOperation() {
    }

    //  ● Execution
    /** Creates a user through the administrator account service. */
    @Override
    public RemoteResponse execute(RemoteRequest request) {
        return executeAccountOperation((accounts, sessions) -> accounts.createUser(userContext(),
                readText(request, "UserName"), readText(request, "FullName"), readText(request, "Password")));
    }
}
