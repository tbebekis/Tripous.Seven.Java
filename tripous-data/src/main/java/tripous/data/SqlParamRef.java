/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

/** A parameter occurrence with its unprefixed name and zero-based prefix position in the SQL text. */
public record SqlParamRef(String name, int index) {
}
