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

/** Actions offered by a locator's reference menu. */
public enum LocatorActions {
    ShowList(1),
    View(2),
    Add(4),
    Edit(8);

    private final int value;

    //  ● Construction
    /** Associates an action with its C# bit value. */
    LocatorActions(int value) {
        this.value = value;
    }

    //  ● Action sets
    /** Returns an independent empty set, equivalent to None in C#. */
    public static EnumSet<LocatorActions> none() {
        return EnumSet.noneOf(LocatorActions.class);
    }
    /** Returns an independent set of all reference actions. */
    public static EnumSet<LocatorActions> all() {
        return EnumSet.allOf(LocatorActions.class);
    }

    //  ● Numeric representation
    /** Returns the stable value of this action. */
    public int value() {
        return value;
    }
    /** Combines actions into a C# mask. */
    public static int toMask(Set<LocatorActions> actions) {
        int mask = 0;
        for (var action : actions) {
            mask |= action.value;
        }
        return mask;
    }
    /** Decodes a mask and rejects any unknown bits. */
    public static EnumSet<LocatorActions> fromMask(int mask) {
        var actions = none();
        for (var action : values()) {
            if ((mask & action.value) != 0) {
                actions.add(action);
                mask &= ~action.value;
            }
        }
        if (mask != 0) {
            throw new IllegalArgumentException("Unknown locator action bits: " + mask);
        }
        return actions;
    }
}
