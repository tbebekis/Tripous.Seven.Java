/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

import java.sql.SQLException;

/** Work performed after a password update in the account service's transaction. */
@FunctionalInterface
public interface IPasswordChangeAction {
    /** Performs related writes for the affected user. Leave completion to the account service. */
    void execute(SqlTransactionContext context, String userId) throws SQLException;
}
