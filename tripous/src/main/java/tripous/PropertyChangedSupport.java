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
import java.util.function.Consumer;

/** Synchronous property notifications for classes independent of any UI toolkit. */
public class PropertyChangedSupport {
    private final Object source;
    private final CopyOnWriteArrayList<Consumer<PropertyChangedArgs>> listeners = new CopyOnWriteArrayList<>();

    //  ● Construction
    /** Starts with no subscribers. */
    protected PropertyChangedSupport() {
        source = this;
    }
    /** Reports changes on behalf of an owner that uses composition. */
    PropertyChangedSupport(Object source) {
        this.source = Objects.requireNonNull(source, "source");
    }

    //  ● Subscriptions
    /** Subscribes a listener in registration order. */
    public final void addPropertyChangedListener(Consumer<PropertyChangedArgs> listener) {
        listeners.add(Objects.requireNonNull(listener, "listener"));
    }
    /** Removes one matching subscription. */
    public final void removePropertyChangedListener(Consumer<PropertyChangedArgs> listener) {
        listeners.remove(listener);
    }

    //  ● Notifications
    /** Notifies the current subscribers on the calling thread after a change. */
    protected final void notifyPropertyChanged(String propertyName) {
        var args = new PropertyChangedArgs(source, propertyName);
        for (var listener : listeners) {
            listener.accept(args);
        }
    }
}
