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

/** UI surfaces on which a command may appear, using the C# bit values. */
public enum CommandPlace {
    None(0),
    Menu(1),
    ToolBar(2),
    TreeView(4);

    private final int value;

    //  ● Construction
    /** Associates a place with its stored bit value. */
    CommandPlace(int value) {
        this.value = value;
    }

    //  ● Numeric representation
    /** Returns the stable value of this flag. */
    public int value() {
        return value;
    }
    /** Combines placements. None contributes no bits. */
    public static int toMask(Set<CommandPlace> places) {
        int mask = 0;
        for (var place : places) {
            mask |= place.value;
        }
        return mask;
    }
    /** Decodes known flags, representing zero by an empty set and rejecting unknown bits. */
    public static EnumSet<CommandPlace> fromMask(int mask) {
        var places = EnumSet.noneOf(CommandPlace.class);
        for (var place : values()) {
            if ((mask & place.value) != 0) {
                places.add(place);
                mask &= ~place.value;
            }
        }
        if (mask != 0) {
            throw new IllegalArgumentException("Unknown command placement bits: " + mask);
        }
        return places;
    }
}
