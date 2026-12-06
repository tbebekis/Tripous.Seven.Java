/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.tests;

import java.time.LocalDate;

import org.junit.jupiter.api.Test;
import tripous.DateTextNormalizer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/** Tests partial-date behavior with a fixed current date. */
class DateTextNormalizerTest {
    private static final LocalDate today = LocalDate.of(2026, 12, 6);

    //  ● Partial dates
    /** Completes day-first dates and rejects invalid calendar days. */
    @Test
    void completesLocalDates() {
        assertEquals(LocalDate.of(2026, 1, 26), DateTextNormalizer.parse("26", "dd/MM/y", today));
        assertEquals(LocalDate.of(2026, 3, 10), DateTextNormalizer.parse("10/3", "dd/MM/y", today));
        assertNull(DateTextNormalizer.parse("2030-02-29", "dd/MM/y", today));
    }
    /** Completes ISO dates and preserves the ISO fallback for month-first input. */
    @Test
    void completesIsoDatesAndFallback() {
        assertEquals(LocalDate.of(2030, 3, 1), DateTextNormalizer.parse("2030-03", "M/d/yy", today));
        assertEquals(LocalDate.of(2026, 1, 1), DateTextNormalizer.parse("26", "M/d/yy", today));
    }
}
