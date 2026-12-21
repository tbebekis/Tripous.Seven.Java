/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

import tripous.ExecTime;

import java.util.Objects;

/**
 * Notification for one stage of a table set commit or delete.
 * @param store store performing the operation
 * @param transaction null before start, active during posting and completed after commit or rollback
 * @param stage transaction stage being reported
 * @param execTime timing relative to the stage
 * @param rowId identifier supplied for deletion, or null for a commit notification
 */
public record TransactionEventArgs(SqlStore store, SqlTransactionContext transaction, TransactionStage stage,
                                   ExecTime execTime, Object rowId) {
    //  ● Construction
    /** Requires a store, stage and timing for every notification. */
    public TransactionEventArgs {
        Objects.requireNonNull(store, "store");
        Objects.requireNonNull(stage, "stage");
        Objects.requireNonNull(execTime, "execTime");
    }
}
