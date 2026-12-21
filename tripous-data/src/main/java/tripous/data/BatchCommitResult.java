/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

import java.util.Objects;

/**
 * Confirmed progress of a batch commit.
 * @param status outcome of the batch
 * @param committedCount number of posts in confirmed commits
 * @param lastCommittedIteration zero-based iteration of the last confirmed post, or -1 if none
 * @param exception original failure when available
 */
public record BatchCommitResult(BatchCommitStatus status, int committedCount, int lastCommittedIteration,
                                Exception exception) {
    //  ● Construction
    /** Requires an explicit batch outcome. */
    public BatchCommitResult {
        Objects.requireNonNull(status, "status");
    }
}
