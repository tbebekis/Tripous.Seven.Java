/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

/** Stage of a transaction notification. */
public enum TransactionStage {
    /** Opening the transaction. */
    Start(0),
    /** Writing changes to the database. */
    Post(1),
    /** Committing the transaction. */
    Commit(2),
    /** Rolling back the transaction. */
    Rollback(3);

    private final int value;

    //  ● Construction
    /** Associates the constant with its numeric value in C# Tripous. */
    TransactionStage(int value) {
        this.value = value;
    }

    //  ● Numeric representation
    /** Returns the stable value shared with C# Tripous. */
    public int value() {
        return value;
    }
}
