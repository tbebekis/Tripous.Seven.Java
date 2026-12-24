/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.desktop.fx;

import java.util.List;
import java.util.concurrent.CompletionStage;

import tripous.data.JsonItemFactBox;

/** Optional item source capability for loading server-defined FactBoxes. */
@FunctionalInterface
public interface IFactBoxDataSource {
    /** Loads the saved item's packets without blocking the JavaFX application thread. */
    CompletionStage<List<JsonItemFactBox>> loadFactBoxesAsync(Object rowId);
}
