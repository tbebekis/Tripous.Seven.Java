/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package minierp.common;

/** Defines whether increases to an account are normally recorded as debits or credits. */
public enum NormalBalance {
    /** No normal balance is specified. */
    None(0),
    /** Debit-nature account. Typical for Assets and Expenses. */
    Debit(1),
    /** Credit-nature account. Typical for Liabilities, Equity and Revenue. */
    Credit(2);

    private final int value;

    //  ● Construction
    /** Associates the member with its stored value. */
    NormalBalance(int value) {
        this.value = value;
    }

    //  ● Numeric representation
    /** Returns the stable database value. */
    public int value() {
        return value;
    }
    /** Resolves a stored value and rejects unknown codes. */
    public static NormalBalance fromValue(int value) {
        for (var item : values()) {
            if (item.value == value) {
                return item;
            }
        }
        throw new IllegalArgumentException("Invalid NormalBalance value " + value);
    }
}
