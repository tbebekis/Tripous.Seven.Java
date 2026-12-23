/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous;

import java.util.Objects;

/** Exclusive account levels with stable values shared with C# and SYS_APP_USER.UserLevelId. */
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
    /** Associates a level with its stored value. */
    UserLevel(int value) {
        this.value = value;
    }

    //  ● Access
    /** Checks one requirement. Admin inherits User and Guest. Service and ClientApp are independent. */
    public static boolean canAccess(AppUser user, UserLevel required) {
        Objects.requireNonNull(required, "required");
        var level = user == null ? None : user.userLevel();
        return required == None || level == God || level == required
                || level == Admin && (required == User || required == Guest)
                || level == User && required == Guest;
    }

    //  ● Numeric representation
    /** Returns the stable database identifier. */
    public int value() {
        return value;
    }
    /** Rejects unknown identifiers and legacy combinations without assigning a fallback level. */
    public static UserLevel fromValue(int value) {
        for (var level : values()) {
            if (level.value == value) {
                return level;
            }
        }
        throw new IllegalArgumentException("Invalid user level: " + value);
    }
}
