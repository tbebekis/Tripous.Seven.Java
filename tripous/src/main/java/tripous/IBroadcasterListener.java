/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous;

/** Receives named notifications from the application broadcaster. */
@FunctionalInterface
public interface IBroadcasterListener {
    //  ● Notifications
    /** Handles a synchronous or posted message on the delivery thread. */
    void processBroadcasterMessage(BroadcasterArgs args);
    /** Returns true to skip this recipient during delivery or scheduling. */
    default boolean isDisposed() {
        return false;
    }
}
