/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous;

import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Arrays;

/** Generates passwords and checks optional character and length requirements. */
public final class Passwords {
    /** Special characters shared by generation and validation in both Tripous implementations. */
    public static final String SPECIAL_CHARS = "!@#$%^*()-_=+[]{}|?";
    private static final String UPPER = "ABCDEFGHIJKLMNOPQRSTUVWXYZ";
    private static final String LOWER = "abcdefghijklmnopqrstuvwxyz";
    private static final String DIGITS = "0123456789";
    private static final SecureRandom random = new SecureRandom();

    //  ● Random selection
    /** Chooses one character uniformly from the supplied nonempty alphabet. */
    private static char randomChar(String alphabet) {
        return alphabet.charAt(random.nextInt(alphabet.length()));
    }
    /** Shuffles all positions, including those initially reserved for required categories. */
    private static void shuffle(char[] chars) {
        for (int i = chars.length - 1; i > 0; i--) {
            int j = random.nextInt(i + 1);
            char temp = chars[i];
            chars[i] = chars[j];
            chars[j] = temp;
        }
    }

    //  ● Construction
    /** Prevents instantiation. */
    private Passwords() {
    }

    //  ● Generation
    /** Generates twelve characters with at least one from each category. */
    public static String generatePassword() {
        return generatePassword(12);
    }
    /** Generates a password using all four categories. */
    public static String generatePassword(int minLength) {
        return generatePassword(minLength, true);
    }
    /** Includes lowercase letters, digits and special characters, optionally adding uppercase letters. */
    public static String generatePassword(int minLength, boolean useUpperCase) {
        return generatePassword(minLength, useUpperCase, true);
    }
    /** Includes digits and special characters plus the selected letter categories. */
    public static String generatePassword(int minLength, boolean useUpperCase, boolean useLowerCase) {
        return generatePassword(minLength, useUpperCase, useLowerCase, true);
    }
    /** Includes special characters plus the selected letter and digit categories. */
    public static String generatePassword(int minLength, boolean useUpperCase, boolean useLowerCase, boolean useNumbers) {
        return generatePassword(minLength, useUpperCase, useLowerCase, useNumbers, true);
    }
    /**
     * Uses only the selected categories and includes each at least once.
     * The length is raised to the category count when necessary.
     * @throws IllegalArgumentException if no category is enabled
     */
    public static String generatePassword(int minLength, boolean useUpperCase, boolean useLowerCase,
                                          boolean useNumbers, boolean useSpecialChars) {
        var sets = new ArrayList<String>(4);
        if (useUpperCase) {
            sets.add(UPPER);
        }
        if (useLowerCase) {
            sets.add(LOWER);
        }
        if (useNumbers) {
            sets.add(DIGITS);
        }
        if (useSpecialChars) {
            sets.add(SPECIAL_CHARS);
        }
        if (sets.isEmpty()) {
            throw new IllegalArgumentException("At least one character category must be selected.");
        }
        String alphabet = String.join("", sets);
        char[] result = new char[Math.max(minLength, sets.size())];
        try {
            for (int i = 0; i < result.length; i++) {
                result[i] = randomChar(i < sets.size() ? sets.get(i) : alphabet);
            }
            shuffle(result);
            return new String(result);
        } finally {
            Arrays.fill(result, '\0');
        }
    }

    //  ● Validation
    /** Requires all four categories and a length from eight through twelve. */
    public static boolean isValid(String password) {
        return isValid(password, 8);
    }
    /** Requires all four categories with a default maximum length of twelve. */
    public static boolean isValid(String password, int minLength) {
        return isValid(password, minLength, 12);
    }
    /** Requires all four categories within the supplied length limits. */
    public static boolean isValid(String password, int minLength, int maxLength) {
        return isValid(password, minLength, maxLength, true);
    }
    /** Requires uppercase letters, digits and special characters, with optional lowercase enforcement. */
    public static boolean isValid(String password, int minLength, int maxLength, boolean useLowerChars) {
        return isValid(password, minLength, maxLength, useLowerChars, true);
    }
    /** Requires digits, special characters and the selected letter categories. */
    public static boolean isValid(String password, int minLength, int maxLength, boolean useLowerChars,
                                  boolean useUpperChars) {
        return isValid(password, minLength, maxLength, useLowerChars, useUpperChars, true);
    }
    /** Requires special characters and the selected letter and digit categories. */
    public static boolean isValid(String password, int minLength, int maxLength, boolean useLowerChars,
                                  boolean useUpperChars, boolean useDigitChars) {
        return isValid(password, minLength, maxLength, useLowerChars, useUpperChars, useDigitChars, true);
    }
    /**
     * Checks required categories without prohibiting additional characters. C# validation takes
     * lowercase before uppercase. The minimum is at least six and the maximum at least eight.
     * Reversed bounds after normalization restore the default range of eight through twelve.
     */
    public static boolean isValid(String password, int minLength, int maxLength, boolean useLowerChars,
                                  boolean useUpperChars, boolean useDigitChars, boolean useSpecialChars) {
        minLength = Math.max(6, minLength);
        maxLength = Math.max(8, maxLength);
        if (maxLength < minLength) {
            minLength = 8;
            maxLength = 12;
        }
        if (password == null || password.length() < minLength || password.length() > maxLength) {
            return false;
        }
        boolean nonBlank = false;
        boolean lower = false;
        boolean upper = false;
        boolean digit = false;
        boolean special = false;
        for (int i = 0; i < password.length(); i++) {
            char ch = password.charAt(i);
            // Match .NET Char.IsWhiteSpace and Char.IsLower/IsUpper on UTF-16 code units.
            nonBlank |= !(Character.isSpaceChar(ch) || ch >= '\t' && ch <= '\r' || ch == 0x85);
            lower |= Character.getType(ch) == Character.LOWERCASE_LETTER;
            upper |= Character.getType(ch) == Character.UPPERCASE_LETTER;
            digit |= Character.isDigit(ch);
            special |= SPECIAL_CHARS.indexOf(ch) >= 0;
        }
        return nonBlank && (!useLowerChars || lower) && (!useUpperChars || upper)
                && (!useDigitChars || digit) && (!useSpecialChars || special);
    }
}
