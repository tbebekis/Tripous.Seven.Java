/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

import tripous.AppUser;

import java.sql.SQLException;

/** Work performed in the login transaction after the guarded LastLoginAt update. */
@FunctionalInterface
public interface IAuthenticationAction {
    /** Performs related writes for the authenticated profile. Leave transaction completion to the account service. */
    void execute(SqlTransactionContext context, AppUser profile) throws SQLException;
}
