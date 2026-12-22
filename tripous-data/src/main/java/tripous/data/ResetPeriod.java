/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

/** Specifies when a business number series starts again. */
public enum ResetPeriod {
    None(0),
    Year(1),
    Semester(2),
    Quarter(3),
    Month(4),
    Week(5),
    Day(6);

    private final int value;

    //  ● Construction
    /** Associates the period with its stored ResetPeriodId. */
    ResetPeriod(int value) {
        this.value = value;
    }

    //  ● Numeric representation
    /** Returns the stable number series period ID. */
    public int value() {
        return value;
    }
    /** Resolves a stored period ID and rejects unknown values. */
    public static ResetPeriod fromValue(int value) {
        for (var period : values()) {
            if (period.value == value) {
                return period;
            }
        }
        throw new IllegalArgumentException("Invalid reset period: " + value);
    }
}
