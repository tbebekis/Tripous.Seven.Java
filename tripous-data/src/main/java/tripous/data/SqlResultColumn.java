/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

/**
 * One SELECT output column in projection order. The name includes any SQL alias.
 * Unknown types use Object.class. A zero size means the driver supplied no positive precision.
 */
public record SqlResultColumn(String name, Class<?> dataType, int columnSize) {
}
