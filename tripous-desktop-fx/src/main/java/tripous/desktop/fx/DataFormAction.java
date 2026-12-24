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

/** Identifies a data form action using the numeric values shared with C#. */
public enum DataFormAction {
    None(0),
    List(1),
    Insert(2),
    Edit(4),
    Delete(8),
    Refresh(16),
    Save(32),
    Cancel(64),
    Ok(128),
    Close(256),
    Home(512),
    Find(1024),
    ToggleIds(2048),
    RefreshList(4096);

    private final int value;

    //  ● Construction
    /** Associates the constant with its numeric value. */
    DataFormAction(int value) {
        this.value = value;
    }

    //  ● Numeric representation
    /** Returns the stable value of this constant. */
    public int value() {
        return value;
    }
    /** Resolves a single value without accepting a combination. */
    public static DataFormAction fromValue(int value) {
        for (var item : values()) {
            if (item.value == value) {
                return item;
            }
        }
        throw new IllegalArgumentException("Invalid DataFormAction value: " + value);
    }
    /** Combines a set of flags. None contributes no bits. */
    public static int toMask(Set<DataFormAction> items) {
        int mask = 0;
        for (var item : items) {
            mask |= item.value;
        }
        return mask;
    }
    /** Decodes known bits and represents zero as an empty set. */
    public static EnumSet<DataFormAction> fromMask(int mask) {
        var result = EnumSet.noneOf(DataFormAction.class);
        for (var item : values()) {
            if ((mask & item.value) != 0) {
                result.add(item);
                mask &= ~item.value;
            }
        }
        if (mask != 0) {
            throw new IllegalArgumentException("Unknown DataFormAction bits: " + mask);
        }
        return result;
    }
}
