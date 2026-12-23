/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous;

import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BiConsumer;

/** Base for explicitly registered listeners that can forward selected messages to local subscribers. */
public abstract class BroadcasterListener implements IBroadcasterListener, AutoCloseable {
    private static volatile boolean active = true;
    private final CopyOnWriteArrayList<BiConsumer<BroadcasterListener, BroadcasterArgs>> handlers =
            new CopyOnWriteArrayList<>();

    //  ● Construction
    /** Creates an unregistered listener. Call register after the concrete object is fully initialized. */
    protected BroadcasterListener() {
    }

    //  ● Subscriptions
    /** Registers this instance with the application broadcaster. */
    public final void register() {
        Broadcaster.add(this);
    }
    /** Removes this instance from future broadcasts. */
    public final void unregister() {
        Broadcaster.remove(this);
    }
    /** Unregisters this instance when a resource scope ends. */
    @Override
    public final void close() {
        unregister();
    }
    /** Subscribes to messages forwarded by this listener. */
    public final void addMessageListener(BiConsumer<BroadcasterListener, BroadcasterArgs> handler) {
        handlers.add(Objects.requireNonNull(handler, "handler"));
    }
    /** Removes one matching local subscription. */
    public final void removeMessageListener(BiConsumer<BroadcasterListener, BroadcasterArgs> handler) {
        handlers.remove(handler);
    }

    //  ● Notifications
    /** Handles an incoming broadcast and optionally calls onMessage to forward it. */
    @Override
    public abstract void processBroadcasterMessage(BroadcasterArgs args);
    /** Supplies this listener and the original message to each local subscriber when forwarding is active. */
    protected final void onMessage(BroadcasterArgs args) {
        if (active) {
            for (var handler : handlers) {
                handler.accept(this, args);
            }
        }
    }

    //  ● Properties
    /** Returns whether forwarding through onMessage is enabled across all listener instances. */
    public static boolean active() {
        return active;
    }
    /** Controls local forwarding independently of the global broadcaster. */
    public static void setActive(boolean value) {
        active = value;
    }
}
