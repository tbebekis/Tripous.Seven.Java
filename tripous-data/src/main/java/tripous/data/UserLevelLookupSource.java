/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

import tripous.UserLevel;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.TreeMap;

/** Supplies the application user levels offered by the profile editor. */
public final class UserLevelLookupSource extends LookupSource {
    /** One stored mask and its display text in ascending bit order. */
    record Level(int value, String text) {
    }

    static final List<Level> levels = buildLevels(Arrays.stream(UserLevel.values())
            .map(level -> new Level(level.value(), level.name())).toList());

    //  ● Level combinations
    /** Doubles the ordered list for each distinct single bit, ignoring aliases and composite constants. */
    static List<Level> buildLevels(List<Level> declarations) {
        var bits = new TreeMap<Integer, String>();
        for (var level : declarations) {
            if (level.value() > 0 && Integer.bitCount(level.value()) == 1) {
                bits.putIfAbsent(level.value(), level.text());
            }
        }
        if (bits.size() > 10) {
            throw new IllegalStateException("The user level list supports at most 10 individual flags.");
        }
        var result = new ArrayList<Level>();
        result.add(new Level(0, UserLevel.None.name()));
        for (var bit : bits.entrySet()) {
            int count = result.size();
            for (int i = 0; i < count; i++) {
                var previous = result.get(i);
                String prefix = previous.value() == 0 ? "" : previous.text() + ", ";
                result.add(new Level(previous.value() | bit.getKey(), prefix + bit.getValue()));
            }
        }
        return List.copyOf(result);
    }

    //  ● Construction
    /** Creates a source for the registered UserLevel lookup. */
    public UserLevelLookupSource() {
    }

    //  ● Choices
    /** Offers God alone and every combination without God, retaining the live list. */
    @Override
    public void reload() {
        clearList();
        int god = UserLevel.God.value();
        for (var level : levels) {
            if (level.value() == god || (level.value() & god) == 0) {
                list.add(new LookupItem(level.value(), level.text()));
            }
        }
    }
}
