/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous;

import java.util.function.BiFunction;

/** Resolves display text while preserving the original resource key for lookup. */
public final class Texts {
    private static volatile ILocalizer current;
    private static volatile boolean splitKeys = true;

    //  ● Private methods
    /** Separates words at lower-to-upper transitions and at the end of acronyms. */
    private static String splitKey(String key) {
        var result = new StringBuilder(key.length());
        for (int i = 0; i < key.length(); i++) {
            char ch = key.charAt(i);
            if (i > 0 && Character.isUpperCase(ch)) {
                char previous = key.charAt(i - 1);
                boolean endsAcronym = Character.isUpperCase(previous) && i + 1 < key.length()
                        && Character.isLowerCase(key.charAt(i + 1));
                if (Character.isLowerCase(previous) || endsAcronym) {
                    result.append(' ');
                }
            }
            result.append(ch);
        }
        return result.toString();
    }
    /** Prepares the fallback before lookup and formats the selected display text. */
    private static String getText(String key, String fallback, BiFunction<ILocalizer, String, String> lookup) {
        if (key == null || key.isBlank()) {
            return fallback == null || fallback.isBlank() ? key : fallback.replace("__", " ");
        }
        if (fallback == null || fallback.isBlank()) {
            fallback = splitKeys ? splitKey(key.replace("__", " ")) : key;
        }
        var localizer = current;
        String result = localizer == null ? null : lookup.apply(localizer, fallback);
        return (result == null || result.isBlank() ? fallback : result).replace("__", " ");
    }

    //  ● Construction
    /** Prevents construction of this static utility class. */
    private Texts() {
    }

    //  ● Lookup
    /** Resolves a key in the current UI language. */
    public static String L(String key) {
        return L(key, null);
    }
    /** Resolves a key in the current UI language with an optional fallback. */
    public static String L(String key, String fallback) {
        return getText(key, fallback, (localizer, text) -> localizer.getText(key, text));
    }
    /** Resolves a key for a specific language identifier. */
    public static String L(String languageId, String key, String fallback) {
        return getText(key, fallback, (localizer, text) -> localizer.getText(languageId, key, text));
    }
    /** Historical alias for current-language lookup. */
    public static String GS(String key) {
        return L(key);
    }
    /** Historical alias for current-language lookup with a fallback. */
    public static String GS(String key, String fallback) {
        return L(key, fallback);
    }

    //  ● Properties
    /** Returns the application localizer, or null when only fallbacks are used. */
    public static ILocalizer current() {
        return current;
    }
    /** Installs the application localizer. Pass null to use fallbacks alone. */
    public static void setCurrent(ILocalizer value) {
        current = value;
    }
    /** Returns whether generated fallbacks separate words. Enabled by default. */
    public static boolean splitKeys() {
        return splitKeys;
    }
    /** Controls word splitting for generated fallbacks. */
    public static void setSplitKeys(boolean value) {
        splitKeys = value;
    }
}
