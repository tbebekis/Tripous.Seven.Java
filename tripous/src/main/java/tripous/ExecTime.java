/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous;

import java.util.EnumSet;
import java.util.Set;

/** Timing relative to an operation. Use an EnumSet to combine flags. */
public enum ExecTime {
    /** No timing specified. */
    None(0),
    /** Before the operation. */
    Before(1),
    /** During the operation. */
    During(2),
    /** After the operation. */
    After(4);

    private final int value;

    //  ● Construction
    /** Associates the constant with its numeric value in C# Tripous. */
    ExecTime(int value) {
        this.value = value;
    }

    //  ● Numeric representation
    /** Returns the stable value shared with C# Tripous. */
    public int value() {
        return value;
    }
    /** Combines flags into a mask. None contributes no bits. */
    public static int toMask(Set<ExecTime> flags) {
        int mask = 0;
        for (var flag : flags) {
            mask |= flag.value;
        }
        return mask;
    }
    /** Decodes known flags, representing zero by an empty set and rejecting unknown bits. */
    public static EnumSet<ExecTime> fromMask(int mask) {
        var flags = EnumSet.noneOf(ExecTime.class);
        for (var flag : values()) {
            if ((mask & flag.value) != 0) {
                flags.add(flag);
                mask &= ~flag.value;
            }
        }
        if (mask != 0) {
            throw new IllegalArgumentException("Unknown ExecTime bits: " + mask);
        }
        return flags;
    }
}
