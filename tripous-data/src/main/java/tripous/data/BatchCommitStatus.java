/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

/** Outcome of a batch that may span several transactions. */
public enum BatchCommitStatus {
    /** All required transactions committed. */
    Success(0),
    /** Any active transaction was rolled back. Earlier transactions may have committed. */
    Failed(1),
    /** The outcome of the current transaction could not be confirmed. */
    TransactionOutcomeUnknown(2),
    /** A transaction committed but the work immediately following it failed. */
    AfterCommitFailed(3);

    private final int value;

    //  ● Construction
    /** Associates the constant with its numeric value in C# Tripous. */
    BatchCommitStatus(int value) {
        this.value = value;
    }

    //  ● Numeric representation
    /** Returns the stable value shared with C# Tripous. */
    public int value() {
        return value;
    }
}
