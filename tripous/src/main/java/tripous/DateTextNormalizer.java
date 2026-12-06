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
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/** Completes partial date input using the Tripous date-entry rules. */
public final class DateTextNormalizer {
    private static final String isoPattern = "yyyy-MM-dd";
    private static final Pattern firstNumber = Pattern.compile("[0-9]+");

    //  ● Parsing helpers
    /** Attempts to complete a date using the field order of one pattern. */
    private static LocalDate parsePattern(String text, String pattern, LocalDate today) {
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
        int dateFieldCount = 0;
        for (int index = 0; index < fields.size(); index++) {
            String field = fields.get(index).replaceAll("^['\"]+|['\"]+$", "");
            if (field.isEmpty()) {
                continue;
            }
            String value = index < values.size() ? values.get(index) : null;
            switch (Character.toUpperCase(field.charAt(0))) {
                case 'D' -> day = value;
                case 'M' -> month = value;
                case 'Y' -> year = value;
                default -> {
                    continue;
                }
            }
            dateFieldCount++;
        }
        if (dateFieldCount != 3 || (day == null && month == null && year == null)) {
            return null;
        }
        try {
            int fullYear = year == null ? today.getYear() : completeYear(year, today.getYear());
            if (fullYear < 1 || fullYear > 9999) {
                return null;
            }
            return LocalDate.of(fullYear, month == null ? 1 : Integer.parseInt(month),
                    day == null ? 1 : Integer.parseInt(day));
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
    /** Parses using ISO or local short date order. Returns null if both formats fail. */
    public static LocalDate parse(String input, String localPattern, LocalDate today) {
        String text = input.strip();
        var firstPart = firstNumber.matcher(text);
        boolean isoLike = text.indexOf('-') >= 0 || firstPart.find() && firstPart.group().length() == 4;
        String preferred = isoLike ? isoPattern : localPattern;
        String fallback = isoLike ? localPattern : isoPattern;
        LocalDate date = parsePattern(text, preferred, today);
        return date != null || preferred.equalsIgnoreCase(fallback) ? date : parsePattern(text, fallback, today);
    }
}
