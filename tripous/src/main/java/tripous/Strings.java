/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous;

import java.util.ArrayList;
import java.util.List;

/** Text comparisons and English caption helpers shared by Tripous applications. */
public final class Strings {
    //  ● Internal helpers
    /** Matches .NET whitespace, including nonbreaking spaces and next line. */
    private static boolean isWhitespace(char ch) {
        return ch >= '\t' && ch <= '\r' || ch == '\u0085' || Character.isSpaceChar(ch);
    }

    //  ● Construction
    /** Prevents instantiation. */
    private Strings() {
    }

    //  ● Whitespace
    /** Tests whether the text is null, empty or composed entirely of .NET whitespace. */
    public static boolean isBlank(String text) {
        if (text == null) {
            return true;
        }
        for (int i = 0; i < text.length(); i++) {
            if (!isWhitespace(text.charAt(i))) {
                return false;
            }
        }
        return true;
    }
    /** Trims both ends using .NET whitespace rules. Null returns an empty string. */
    public static String trim(String text) {
        if (text == null) {
            return "";
        }
        int start = 0;
        int end = text.length();
        while (start < end && isWhitespace(text.charAt(start))) {
            start++;
        }
        while (end > start && isWhitespace(text.charAt(end - 1))) {
            end--;
        }
        return text.substring(start, end);
    }

    //  ● Comparisons
    /** Compares text using Java's equalsIgnoreCase. Two null values compare equal. */
    public static boolean isSameText(String a, String b) {
        return a == null ? b == null : a.equalsIgnoreCase(b);
    }
    /**
     * Checks a suffix ignoring case. Null or blank text always returns false.
     * @throws NullPointerException if the text is nonblank and the suffix is null
     */
    public static boolean endsWithText(String text, String suffix) {
        return !isBlank(text) && text.regionMatches(true, text.length() - suffix.length(), suffix, 0, suffix.length());
    }

    //  ● Captions
    /** Splits mixed-case names into a mutable word list, keeping acronyms such as SQL and ID together. */
    public static List<String> splitToWordList(String text) {
        List<String> words = new ArrayList<>();
        if (isBlank(text)) {
            return words;
        }
        int start = 0;
        for (int i = 1; i < text.length(); i++) {
            if (Character.isUpperCase(text.charAt(i))
                    && (Character.isLowerCase(text.charAt(i - 1))
                    || (i + 1 < text.length() && Character.isLowerCase(text.charAt(i + 1))))) {
                words.add(text.substring(start, i));
                start = i;
            }
        }
        words.add(text.substring(start));
        return words;
    }
    /** Applies the Tripous English plural rules for captions, preserving null, blank and single-character words. */
    public static String toPlural(String word) {
        if (isBlank(word) || word.length() < 2) {
            return word;
        }
        if (endsWithText(word, "us") || endsWithText(word, "ss")) {
            return word + "es";
        }
        if (endsWithText(word, "s")) {
            return word;
        }
        if (endsWithText(word, "y") && "aeiou".indexOf(Character.toLowerCase(word.charAt(word.length() - 2))) < 0) {
            return word.substring(0, word.length() - 1) + "ies";
        }
        if (endsWithText(word, "x") || endsWithText(word, "ch") || endsWithText(word, "sh")) {
            return word + "es";
        }
        return word + "s";
    }
}
