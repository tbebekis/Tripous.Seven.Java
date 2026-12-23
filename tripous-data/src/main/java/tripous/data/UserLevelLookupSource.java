/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

import tripous.UserLevel;

/** Supplies the application user levels offered by the profile editor. */
public final class UserLevelLookupSource extends LookupSource {
    //  ● Construction
    /** Creates a source for the registered UserLevel lookup. */
    public UserLevelLookupSource() {
    }

    //  ● Choices
    /** Offers each declared level exactly once, retaining the live list. */
    @Override
    public void reload() {
        clearList();
        for (var level : UserLevel.values()) {
            list.add(new LookupItem(level.value(), level.name()));
        }
    }
}
