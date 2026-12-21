/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

import java.util.EnumSet;
import java.util.Set;

/** Optional table set behavior. An empty set selects the defaults. */
public enum TableSetFlags {
    /** No optional behavior. */
    None(0),
    /** Generate missing list save statements from database metadata. */
    GenerateSql(1),
    /** Delete masters first so foreign key constraints can reject the deletion. */
    NoCascadeDeletes(4);

    private final int value;

    //  ● Construction
    /** Associates the constant with its numeric value in C# Tripous. */
    TableSetFlags(int value) {
        this.value = value;
    }

    //  ● Numeric representation
    /** Returns the stable value shared with C# Tripous. */
    public int value() {
        return value;
    }
    /** Combines flags into a mask. None contributes no bits. */
    public static int toMask(Set<TableSetFlags> flags) {
        int mask = 0;
        for (var flag : flags) {
            mask |= flag.value;
        }
        return mask;
    }
    /** Decodes known flags, representing zero by an empty set and rejecting unknown bits. */
    public static EnumSet<TableSetFlags> fromMask(int mask) {
        var flags = EnumSet.noneOf(TableSetFlags.class);
        for (var flag : values()) {
            if ((mask & flag.value) != 0) {
                flags.add(flag);
                mask &= ~flag.value;
            }
        }
        if (mask != 0) {
            throw new IllegalArgumentException("Unknown TableSetFlags bits: " + mask);
        }
        return flags;
    }
}
