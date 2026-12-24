/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.desktop.fx;

import java.util.EnumSet;
import java.util.Set;

/** Identifies a data form state using the numeric values shared with C#. */
public enum DataFormState {
    None(0),
    List(1),
    Insert(2),
    Edit(4);

    private final int value;

    //  ● Construction
    /** Associates the constant with its numeric value. */
    DataFormState(int value) {
        this.value = value;
    }

    //  ● Numeric representation
    /** Returns the stable value of this constant. */
    public int value() {
        return value;
    }
    /** Resolves a single value without accepting a combination. */
    public static DataFormState fromValue(int value) {
        for (var item : values()) {
            if (item.value == value) {
                return item;
            }
        }
        throw new IllegalArgumentException("Invalid DataFormState value: " + value);
    }
    /** Combines a set of flags. None contributes no bits. */
    public static int toMask(Set<DataFormState> items) {
        int mask = 0;
        for (var item : items) {
            mask |= item.value;
        }
        return mask;
    }
    /** Decodes known bits and represents zero as an empty set. */
    public static EnumSet<DataFormState> fromMask(int mask) {
        var result = EnumSet.noneOf(DataFormState.class);
        for (var item : values()) {
            if ((mask & item.value) != 0) {
                result.add(item);
                mask &= ~item.value;
            }
        }
        if (mask != 0) {
            throw new IllegalArgumentException("Unknown DataFormState bits: " + mask);
        }
        return result;
    }
}
