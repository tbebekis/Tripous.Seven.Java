/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.tests;

import java.time.LocalDate;
import java.util.List;
import java.util.Locale;

import org.junit.jupiter.api.Test;
import tripous.DateTextNormalizer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/** Tests partial-date completion and localized display text. */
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

    //  ● Normalization
    /** Preserves the local order and expands missing parts and abbreviated years. */
    @Test
    void normalizesLocalDates() {
        Locale greek = Locale.forLanguageTag("el-GR");
        int year = LocalDate.now().getYear();
        assertEquals(new DateTextNormalizer.Result("05/01/" + year, LocalDate.of(year, 1, 5)),
                DateTextNormalizer.normalize("5", greek));
        assertEquals("05/03/" + year, DateTextNormalizer.normalize(" 5/3 ", greek).text());
        int expanded = year / 100 * 100 + 24;
        assertEquals(new DateTextNormalizer.Result("05/03/" + expanded, LocalDate.of(expanded, 3, 5)),
                DateTextNormalizer.normalize("5/3/24", greek));
        assertEquals("03/05/2024", DateTextNormalizer.normalize("3/5/2024", Locale.US).text());
        assertEquals(LocalDate.of(2024, 3, 5), DateTextNormalizer.parse("3/5/2024", Locale.US));
        assertEquals("05.03.2024", DateTextNormalizer.normalize("5.3.2024", Locale.GERMANY).text());
    }
    /** ISO input and fallback retain ISO order even with a month-first locale. */
    @Test
    void keepsMatchingPattern() {
        assertEquals(new DateTextNormalizer.Result("2024-03-01", LocalDate.of(2024, 3, 1)),
                DateTextNormalizer.normalize("2024-3", Locale.US));
        assertEquals("0001-01-01", DateTextNormalizer.normalize("0001", Locale.US).text());
        assertEquals("2024-02-29", DateTextNormalizer.normalize("2024-2-29", Locale.UK).text());
        assertEquals(LocalDate.now().getYear() / 100 * 100 + 26,
                DateTextNormalizer.normalize("26", Locale.US).date().getYear());
    }
    /** Both omitted and null locales follow the current formatting locale. */
    @Test
    void usesFormattingLocale() {
        Locale original = Locale.getDefault(Locale.Category.FORMAT);
        try {
            Locale.setDefault(Locale.Category.FORMAT, Locale.UK);
            var expected = new DateTextNormalizer.Result("05/03/2024", LocalDate.of(2024, 3, 5));
            assertEquals(expected, DateTextNormalizer.normalize("5/3/2024"));
            assertEquals(expected, DateTextNormalizer.normalize("5/3/2024", null));
            assertEquals(expected.date(), DateTextNormalizer.parse("5/3/2024"));
            assertEquals(expected.date(), DateTextNormalizer.parse("5/3/2024", null));
        } finally {
            Locale.setDefault(Locale.Category.FORMAT, original);
        }
    }
    /** Rejects missing input, invalid dates, year overflow and extra fields. */
    @Test
    void rejectsInvalidInput() {
        assertNull(DateTextNormalizer.normalize(null));
        assertNull(DateTextNormalizer.parse(null));
        assertNull(DateTextNormalizer.parse(null, "dd/MM/y", today));
        for (String text : List.of("", " ", "31/2", "2030-02-29", "99999999999-01-01", "2030-03-01-02", "x")) {
            assertNull(DateTextNormalizer.normalize(text, Locale.UK), text);
            assertNull(DateTextNormalizer.parse(text, Locale.UK), text);
        }
    }
}
