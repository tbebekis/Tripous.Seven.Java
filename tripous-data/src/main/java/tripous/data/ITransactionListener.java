/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

import java.sql.SQLException;

/**
 * Receives synchronous transaction stage notifications. Execute related SQL through
 * the supplied store and active context. The caller owns the transaction. Listeners
 * must never commit, roll back or close the supplied context.
 */
@FunctionalInterface
public interface ITransactionListener {
    /** Reports SQL failures to the caller so it can handle them at the current stage. */
    void handle(TransactionEventArgs args) throws SQLException;
}
