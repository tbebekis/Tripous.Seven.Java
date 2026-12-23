/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous;

import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

/** Delivers named application messages to a snapshot of registered listeners. */
public final class Broadcaster {
    private static final CopyOnWriteArrayList<IBroadcasterListener> listeners = new CopyOnWriteArrayList<>();
    private static volatile boolean active = true;

    //  ● Delivery
    /** Iterates a stable snapshot without holding a lock during listener calls. */
    private static void dispatch(String eventName, Object sender, Map<String, Object> params, boolean async) {
        if (!active) {
            return;
        }
        var args = new BroadcasterArgs(eventName, sender, params);
        for (var listener : listeners) {
            if (listener.isDisposed() || sender == listener) {
                continue;
            }
            if (async) {
                Thread.startVirtualThread(() -> listener.processBroadcasterMessage(args));
            } else {
                listener.processBroadcasterMessage(args);
            }
        }
    }

    //  ● Construction
    /** Prevents instantiation. */
    private Broadcaster() {
    }

    //  ● Subscriptions
    /** Registers a non-null listener once, in registration order. */
    public static void add(IBroadcasterListener listener) {
        if (listener != null) {
            listeners.addIfAbsent(listener);
        }
    }
    /** Removes the listener from future snapshots. A missing or null listener is ignored. */
    public static void remove(IBroadcasterListener listener) {
        if (listener != null) {
            listeners.remove(listener);
        }
    }

    //  ● Notifications
    /** Sends a message with an initially empty parameter map on the calling thread. */
    public static void send(String eventName, Object sender) {
        send(eventName, sender, null);
    }
    /** Calls recipients in order. A listener exception stops delivery and propagates to the caller. */
    public static void send(String eventName, Object sender, Map<String, Object> params) {
        dispatch(eventName, sender, params, false);
    }
    /** Posts a message with an initially empty parameter map. */
    public static void post(String eventName, Object sender) {
        post(eventName, sender, null);
    }
    /**
     * Starts one virtual thread per eligible recipient without waiting for completion.
     * Recipients share the same arguments. Treat the map as read-only or coordinate concurrent writes.
     * Exceptions from callbacks follow the virtual thread's uncaught exception policy.
     */
    public static void post(String eventName, Object sender, Map<String, Object> params) {
        dispatch(eventName, sender, params, true);
    }

    //  ● Properties
    /** Returns whether the broadcaster accepts new notifications. */
    public static boolean active() {
        return active;
    }
    /** Enables or disables new notifications without cancelling deliveries already in progress. */
    public static void setActive(boolean value) {
        active = value;
    }
}
