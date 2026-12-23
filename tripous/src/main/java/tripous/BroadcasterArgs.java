/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous;

import java.util.HashMap;
import java.util.Map;

/** One named notification shared by all its recipients, including the original parameter map. */
public record BroadcasterArgs(String eventName, Object sender, Map<String, Object> params) {
    //  ● Construction
    /** Substitutes an empty name and a fresh mutable map for null arguments. */
    public BroadcasterArgs {
        if (eventName == null) {
            eventName = "";
        }
        if (params == null) {
            params = new HashMap<>();
        }
    }
    /** Creates a notification with an empty parameter map. */
    public BroadcasterArgs(String eventName, Object sender) {
        this(eventName, sender, null);
    }
    /** Creates a notification without a sender or initial parameters. */
    public BroadcasterArgs(String eventName) {
        this(eventName, null);
    }
}
