/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous;

/** A completed list change. Reset uses index -1 and absent items are null. */
public record CollectionChangedArgs<T>(TripousList<T> source, CollectionChangeAction action,
                                       int index, T oldItem, T newItem) {
}
