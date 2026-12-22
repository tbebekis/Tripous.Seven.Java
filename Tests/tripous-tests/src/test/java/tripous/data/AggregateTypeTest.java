/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** Checks the numeric identifiers shared with the C# AggregateType enum. */
class AggregateTypeTest {
    //  ● Numeric representation
    /** Verifies both directions against the declared C# order. */
    @Test
    void matchesDeclaredValues() {
        AggregateType[] expected = {AggregateType.None, AggregateType.Sum, AggregateType.Avg,
                AggregateType.Count, AggregateType.Min, AggregateType.Max};
        assertArrayEquals(expected, AggregateType.values());
        for (int i = 0; i < expected.length; i++) {
            assertEquals(i, expected[i].value());
            assertSame(expected[i], AggregateType.fromValue(i));
        }
    }
    /** Rejects values outside the declared range. */
    @Test
    void rejectsUnknownValues() {
        assertThrows(IllegalArgumentException.class, () -> AggregateType.fromValue(-1));
        assertThrows(IllegalArgumentException.class, () -> AggregateType.fromValue(6));
    }
}
