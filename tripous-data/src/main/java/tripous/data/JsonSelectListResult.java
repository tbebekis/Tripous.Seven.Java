/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

/** Returns the list packet together with the registered name of the selected query. */
public record JsonSelectListResult(JsonDataTable table, String selectedName) {
}
