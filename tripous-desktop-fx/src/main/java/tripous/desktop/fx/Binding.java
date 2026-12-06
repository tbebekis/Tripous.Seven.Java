/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.desktop.fx;

/** A connection between a JavaFX control and a Tripous data source. */
public abstract class Binding implements AutoCloseable {
    //  ● Construction
    /** Creates the base for a control-specific binding. */
    protected Binding() {
    }

    //  ● Pending edits
    /** Applies pending editor text before a form accepts its result. */
    public void applyPendingEdit() {
    }

    //  ● Lifecycle
    /** Disconnects the binding and releases its listeners. */
    @Override
    public abstract void close();
}
