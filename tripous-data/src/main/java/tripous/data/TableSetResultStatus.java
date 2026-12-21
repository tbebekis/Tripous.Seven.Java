/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

/** Outcome of a table set operation. */
public enum TableSetResultStatus {
    /** The operation succeeded. */
    Success(0),
    /** No list SELECT was supplied or configured. */
    ListSelectSqlEmpty(1),
    /** The list query failed. */
    ListSelectFailed(2),
    /** The list save was not confirmed. */
    ListSaveFailed(3),
    /** The supplied item identifier is empty or invalid. */
    InvalidId(4),
    /** No item matched the identifier. */
    NotFound(5),
    /** The item could not be loaded. */
    LoadFailed(6),
    /** Commit was not confirmed. Verify the database state before retrying. */
    CommitFailed(7),
    /** The database deletion was not confirmed. */
    DeleteFailed(8),
    /** The database committed successfully but subsequent work failed. */
    AfterCommitFailed(9),
    /** The item changed or was deleted. Rollback of other work is not implied. */
    RowVersionConflict(10);

    private final int value;

    //  ● Construction
    /** Associates the constant with its numeric value in C# Tripous. */
    TableSetResultStatus(int value) {
        this.value = value;
    }

    //  ● Numeric representation
    /** Returns the stable value shared with C# Tripous. */
    public int value() {
        return value;
    }
}
