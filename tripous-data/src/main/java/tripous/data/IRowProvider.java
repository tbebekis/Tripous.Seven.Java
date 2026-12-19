/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

import java.util.function.Consumer;

/** Provides access to a named table's current row. */
public interface IRowProvider {
    //  ● Current row
    /** Returns the provider's table name. */
    String name();
    /** Returns the current row, or null if no row is selected. */
    DataRow currentRow();
    /** Updates the current row from the provider's work view. */
    void updateCurrentRow();

    //  ● Subscriptions
    /** Registers a listener for changes to the current row and explicit selection updates. */
    void addCurrentRowChangedListener(Consumer<DataView.PositionChangedArgs> listener);
    /** Removes a current-row listener. */
    void removeCurrentRowChangedListener(Consumer<DataView.PositionChangedArgs> listener);
}
