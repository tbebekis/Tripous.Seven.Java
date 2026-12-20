/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

import java.sql.SQLException;

/** Work inside a store-owned transaction. The store handles completion and cleanup. */
@FunctionalInterface
public interface ITransactionAction {
    /** Runs all operations using the supplied active context. */
    void execute(SqlTransactionContext context) throws SQLException;
}
