/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

import java.time.LocalDate;
import java.time.temporal.IsoFields;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Immutable number series pattern. Date tokens and groups of X are enclosed in braces.
 * All X groups consume consecutive positions of one zero-padded positive number.
 */
public final class CodeProviderEntry {
    private static final Set<String> dateTokens = Set.of("YYYY", "YY", "MM", "DD", "Q", "S", "WW");

    /** A validated token and the position of its opening brace in the original pattern. */
    private record Token(int start, String text) {
    }

    private final String pattern;
    private final ResetPeriod resetPeriod;
    private final List<Token> tokens;
    private final int numericDigits;

    //  ● Pattern validation
    /** Finds the tokens once and retains their positions so literal text can be copied unchanged. */
    private static List<Token> parsePattern(String pattern) {
        if (pattern == null || pattern.isBlank()) {
            throw new IllegalArgumentException("The code provider pattern is empty.");
        }
        var result = new ArrayList<Token>();
        for (int i = 0; i < pattern.length(); i++) {
            if (pattern.charAt(i) == '}') {
                throw new IllegalArgumentException("Unexpected closing brace in code provider pattern.");
            }
            if (pattern.charAt(i) != '{') {
                continue;
            }
            int end = pattern.indexOf('}', i + 1);
            if (end < 0) {
                throw new IllegalArgumentException("Unclosed token in code provider pattern.");
            }
            String text = pattern.substring(i + 1, end);
            if (!dateTokens.contains(text) && (text.isEmpty() || !text.chars().allMatch(ch -> ch == 'X'))) {
                throw new IllegalArgumentException("Unknown code provider token: " + text);
            }
            result.add(new Token(i, text));
            i = end;
        }
        return List.copyOf(result);
    }
    /** Requires enough date components to distinguish successive reset periods. */
    private static void checkResetPeriod(ResetPeriod period, Set<String> names) {
        boolean year = names.contains("YYYY") || names.contains("YY");
        boolean valid = switch (period) {
            case None -> true;
            case Year -> year;
            case Semester -> year && names.contains("S");
            case Quarter -> year && names.contains("Q");
            case Month -> year && names.contains("MM");
            case Week -> year && names.contains("WW");
            case Day -> year && names.contains("MM") && names.contains("DD");
        };
        if (!valid) {
            throw new IllegalArgumentException("The pattern does not support reset period " + period + ".");
        }
    }

    //  ● Date components
    /** Uses ASCII digits regardless of the application's formatting locale. */
    private static String padded(int value, int width) {
        if (value < 0) {
            return "-" + padded(-value, width);
        }
        String digits = Integer.toString(value);
        return "0".repeat(Math.max(0, width - digits.length())) + digits;
    }
    /** Uses the ISO week-based year only for weekly numbering. */
    private int year(LocalDate date) {
        return resetPeriod == ResetPeriod.Week ? date.get(IsoFields.WEEK_BASED_YEAR) : date.getYear();
    }
    /** Formats a validated date token for both reset markers and business codes. */
    private String datePart(String token, LocalDate date) {
        return switch (token) {
            case "YYYY" -> padded(year(date), 4);
            case "YY" -> padded(year(date) % 100, 2);
            case "MM" -> padded(date.getMonthValue(), 2);
            case "DD" -> padded(date.getDayOfMonth(), 2);
            case "Q" -> "Q" + date.get(IsoFields.QUARTER_OF_YEAR);
            case "S" -> date.getMonthValue() <= 6 ? "S1" : "S2";
            case "WW" -> "W" + padded(date.get(IsoFields.WEEK_OF_WEEK_BASED_YEAR), 2);
            default -> throw new IllegalStateException("Unknown date token: " + token);
        };
    }

    //  ● Construction
    /** Validates the pattern, its numeric capacity and its agreement with the reset period. */
    public CodeProviderEntry(String pattern, ResetPeriod resetPeriod) {
        this.pattern = pattern;
        this.resetPeriod = Objects.requireNonNull(resetPeriod, "resetPeriod");
        tokens = parsePattern(pattern);
        var names = new HashSet<String>();
        int digits = 0;
        for (var token : tokens) {
            if (token.text().startsWith("X")) {
                digits += token.text().length();
            } else {
                names.add(token.text());
            }
        }
        if (digits == 0) {
            throw new IllegalArgumentException("The code provider pattern requires at least one X token.");
        }
        checkResetPeriod(resetPeriod, names);
        numericDigits = digits;
    }

    //  ● Number series
    /** Returns the full period marker, or an empty string when the series never resets. */
    public String getResetValue(LocalDate date) {
        Objects.requireNonNull(date, "date");
        return switch (resetPeriod) {
            case None -> "";
            case Year -> datePart("YYYY", date);
            case Semester -> datePart("YYYY", date) + "-" + datePart("S", date);
            case Quarter -> datePart("YYYY", date) + "-" + datePart("Q", date);
            case Month -> datePart("YYYY", date) + "-" + datePart("MM", date);
            case Week -> datePart("YYYY", date) + "-" + datePart("WW", date);
            case Day -> date.toString();
        };
    }
    /** Formats a positive number that fits the combined width of all X groups. */
    public String format(LocalDate date, int number) {
        Objects.requireNonNull(date, "date");
        if (number <= 0) {
            throw new IllegalArgumentException("The sequence number must be positive.");
        }
        String digits = padded(number, numericDigits);
        if (digits.length() > numericDigits) {
            throw new IllegalArgumentException("The number exceeds the pattern capacity.");
        }
        var result = new StringBuilder(pattern.length());
        int start = 0;
        int position = 0;
        for (var token : tokens) {
            result.append(pattern, start, token.start());
            String text = token.text();
            if (text.startsWith("X")) {
                result.append(digits, position, position + text.length());
                position += text.length();
            } else {
                result.append(datePart(text, date));
            }
            start = token.start() + text.length() + 2;
        }
        return result.append(pattern, start, pattern.length()).toString();
    }

    //  ● Properties
    /** Returns the original pattern including literal text. */
    public String pattern() {
        return pattern;
    }
    /** Returns the configured reset frequency. */
    public ResetPeriod resetPeriod() {
        return resetPeriod;
    }
    /** Returns the total width of all numeric groups. */
    public int numericDigits() {
        return numericDigits;
    }
}
