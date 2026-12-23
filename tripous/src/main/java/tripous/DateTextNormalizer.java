/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous;

import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.chrono.IsoChronology;
import java.time.format.DateTimeFormatterBuilder;
import java.time.format.FormatStyle;
import java.time.temporal.ChronoField;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/** Completes partial date input using the Tripous date-entry rules. */
public final class DateTextNormalizer {
    private static final String isoPattern = "yyyy-MM-dd";
    private static final Pattern firstNumber = Pattern.compile("[0-9]+");

    /** The completed text in the matching pattern's field order and its calendar date. */
    public record Result(String text, LocalDate date) {
    }

    //  ● Parsing helpers
    /** Tries the most likely pattern first and retains the format that succeeded. */
    private static Result normalize(String input, String localPattern, LocalDate today) {
        if (input == null || input.isBlank()) {
            return null;
        }
        String text = input.strip();
        var firstPart = firstNumber.matcher(text);
        boolean isoLike = text.indexOf('-') >= 0 || firstPart.find() && firstPart.group().length() == 4;
        String preferred = isoLike ? isoPattern : localPattern;
        String fallback = isoLike ? localPattern : isoPattern;
        Result result = parsePattern(text, preferred, today);
        return result != null || preferred.equalsIgnoreCase(fallback) ? result : parsePattern(text, fallback, today);
    }
    /** Attempts to complete a date using the field order of one pattern. */
    private static Result parsePattern(String text, String pattern, LocalDate today) {
        char separator = separatorOf(pattern);
        for (int index = 0; index < text.length(); index++) {
            char character = text.charAt(index);
            if (character != separator && character != ' ' && (character < '0' || character > '9')) {
                return null;
            }
        }
        List<String> fields = parts(pattern, separator);
        List<String> values = parts(text, separator);
        if (values.isEmpty() || values.size() > fields.size()) {
            return null;
        }
        String day = null;
        String month = null;
        String year = null;
        var output = new DateTimeFormatterBuilder();
        int dateFieldCount = 0;
        for (int index = 0; index < fields.size(); index++) {
            String field = fields.get(index).replaceAll("^['\"]+|['\"]+$", "");
            if (field.isEmpty()) {
                continue;
            }
            String value = index < values.size() ? values.get(index) : null;
            ChronoField part;
            switch (Character.toUpperCase(field.charAt(0))) {
                case 'D' -> {
                    day = value;
                    part = ChronoField.DAY_OF_MONTH;
                }
                case 'M' -> {
                    month = value;
                    part = ChronoField.MONTH_OF_YEAR;
                }
                case 'Y' -> {
                    year = value;
                    part = ChronoField.YEAR;
                }
                default -> {
                    continue;
                }
            }
            if (dateFieldCount++ > 0) {
                output.appendLiteral(separator);
            }
            output.appendValue(part, part == ChronoField.YEAR ? 4 : 2);
        }
        if (dateFieldCount != 3 || (day == null && month == null && year == null)) {
            return null;
        }
        try {
            int fullYear = year == null ? today.getYear() : completeYear(year, today.getYear());
            if (fullYear < 1 || fullYear > 9999) {
                return null;
            }
            LocalDate date = LocalDate.of(fullYear, month == null ? 1 : Integer.parseInt(month),
                    day == null ? 1 : Integer.parseInt(day));
            return new Result(output.toFormatter(Locale.ROOT).format(date), date);
        } catch (DateTimeException | NumberFormatException exception) {
            return null;
        }
    }
    /** Finds the first separator in a short date pattern. */
    private static char separatorOf(String pattern) {
        for (int index = 0; index < pattern.length(); index++) {
            char character = pattern.charAt(index);
            if (!Character.isLetter(character) && character != '\'' && character != '"') {
                return character;
            }
        }
        return '/';
    }
    /** Splits a pattern or input into nonempty, trimmed parts. */
    private static List<String> parts(String text, char separator) {
        List<String> result = new ArrayList<>();
        for (String part : text.split(Pattern.quote(String.valueOf(separator)))) {
            if (!part.isBlank()) {
                result.add(part.strip());
            }
        }
        return result;
    }
    /** Completes a short year with the leading digits of the current year. */
    private static int completeYear(String year, int currentYear) {
        return switch (year.length()) {
            case 1 -> currentYear / 10 * 10 + Integer.parseInt(year);
            case 2 -> currentYear / 100 * 100 + Integer.parseInt(year);
            case 3 -> currentYear / 1000 * 1000 + Integer.parseInt(year);
            default -> Integer.parseInt(year);
        };
    }

    //  ● Construction
    /** Keeps date completion on the static parsing method. */
    private DateTextNormalizer() {
    }

    //  ● Date completion
    /** Completes a date using ISO or the default formatting locale. Returns null on failure. */
    public static Result normalize(String input) {
        return normalize(input, null);
    }
    /**
     * Completes ISO or local short dates with two-digit days and months and a four-digit year.
     * A null locale selects the default formatting locale. Blank or invalid input returns null.
     */
    public static Result normalize(String input, Locale locale) {
        Locale effective = locale == null ? Locale.getDefault(Locale.Category.FORMAT) : locale;
        String pattern = DateTimeFormatterBuilder.getLocalizedDateTimePattern(
                FormatStyle.SHORT, null, IsoChronology.INSTANCE, effective);
        return normalize(input, pattern, LocalDate.now());
    }
    /** Parses ISO or local dates using the default formatting locale. Returns null on failure. */
    public static LocalDate parse(String input) {
        return parse(input, null);
    }
    /** Parses ISO or local dates. A null locale uses the formatting default. Returns null on failure. */
    public static LocalDate parse(String input, Locale locale) {
        Result result = normalize(input, locale);
        return result == null ? null : result.date();
    }
    /** Parses using ISO or local short date order. Returns null if both formats fail. */
    public static LocalDate parse(String input, String localPattern, LocalDate today) {
        Result result = normalize(input, localPattern, today);
        return result == null ? null : result.date();
    }
}
