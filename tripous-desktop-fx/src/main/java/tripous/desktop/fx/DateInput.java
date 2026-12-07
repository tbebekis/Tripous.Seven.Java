/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.desktop.fx;

import java.time.LocalDate;
import java.time.chrono.IsoChronology;
import java.time.format.DateTimeFormatterBuilder;
import java.time.format.DateTimeParseException;
import java.time.format.FormatStyle;
import java.util.Locale;

import tripous.DateTextNormalizer;

/** Shares localized date parsing between form and grid editors. */
final class DateInput {
    //  ● Construction
    /** Keeps construction on the static parsing method. */
    private DateInput() {
    }

    //  ● Parsing
    /** Completes partial dates using the locale's short date order. */
    static LocalDate parse(String text, Locale locale) {
        if (text == null || text.isBlank()) {
            return null;
        }
        String pattern = DateTimeFormatterBuilder.getLocalizedDateTimePattern(
                FormatStyle.SHORT, null, IsoChronology.INSTANCE, locale);
        LocalDate date = DateTextNormalizer.parse(text, pattern, LocalDate.now());
        if (date == null) {
            throw new DateTimeParseException("Invalid date", text, 0);
        }
        return date;
    }
}
