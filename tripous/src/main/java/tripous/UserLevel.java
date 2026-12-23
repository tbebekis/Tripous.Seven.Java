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

/** Stable bit values shared with C# and SYS_APP_USER.UserLevelId. */
public enum UserLevel {
    None(0),
    Guest(1),
    User(2),
    Admin(4),
    ClientApp(8),
    Service(0x100),
    God(0x1000);

    private final int value;

    //  ● Construction
    /** Associates a level with its stored bit value. */
    UserLevel(int value) {
        this.value = value;
    }

    //  ● Access
    /**
     * Checks every required level. Admin includes User, User includes Guest and God grants all levels.
     * A missing user has no levels. None contributes no requirement, even in a combined set.
     */
    public static boolean canAccess(AppUser user, EnumSet<UserLevel> required) {
        var levels = user == null ? EnumSet.noneOf(UserLevel.class) : user.userLevel();
        levels.add(None);
        if (levels.contains(Admin)) {
            levels.add(User);
        }
        if (levels.contains(User)) {
            levels.add(Guest);
        }
        return levels.containsAll(required) || levels.contains(God);
    }

    //  ● Numeric representation
    /** Returns the stable value of this flag. */
    public int value() {
        return value;
    }
    /** Combines assigned levels. None contributes no bits. */
    public static int toMask(Set<UserLevel> levels) {
        int mask = 0;
        for (var level : levels) {
            mask |= level.value;
        }
        return mask;
    }
    /** Decodes known flags, representing zero by an empty set and rejecting unknown bits. */
    public static EnumSet<UserLevel> fromMask(int mask) {
        var levels = EnumSet.noneOf(UserLevel.class);
        for (var level : values()) {
            if ((mask & level.value) != 0) {
                levels.add(level);
                mask &= ~level.value;
            }
        }
        if (mask != 0) {
            throw new IllegalArgumentException("Unknown user level bits: " + mask);
        }
        return levels;
    }
}
