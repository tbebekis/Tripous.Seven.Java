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
 * Outcome of a table set operation.
 * @param status outcome of the requested operation
 * @param id item identifier when available, including after a confirmed commit
 * @param exception original failure when available
 * @param rowCount number of rows loaded by a successful list select
 */
public record TableSetResult(TableSetResultStatus status, Object id, Exception exception, int rowCount) {
    //  ● Construction
    /** Requires an explicit outcome even when there is no exception. */
    public TableSetResult {
        Objects.requireNonNull(status, "status");
    }
    /** Creates a result without a list row count. */
    public TableSetResult(TableSetResultStatus status, Object id, Exception exception) {
        this(status, id, exception, 0);
    }
}
