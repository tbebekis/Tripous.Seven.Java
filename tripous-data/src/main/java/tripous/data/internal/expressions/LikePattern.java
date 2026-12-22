/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data.internal.expressions;

import tripous.data.internal.DataValueComparer;

/** A System.Data pattern has one literal segment and optional wildcards at either end. */
record LikePattern(String literal, boolean leading, boolean trailing) {
    //  ● Parsing
    /** Decodes single-character bracket escapes before matching without regular expressions. */
    static LikePattern parse(String pattern) {
        var text = new StringBuilder();
        boolean leading = false;
        boolean trailing = false;
        for (int i = 0; i < pattern.length(); i++) {
            char ch = pattern.charAt(i);
            if (ch == '*' || ch == '%') {
                if (text.isEmpty()) {
                    leading = true;
                } else {
                    trailing = true;
                }
                continue;
            }
            if (trailing) {
                throw new IllegalArgumentException("LIKE wildcards must be at the beginning or end");
            }
            if (ch == '[') {
                if (i + 2 >= pattern.length() || pattern.charAt(i + 2) != ']') {
                    throw new IllegalArgumentException("Expected a single escaped character in LIKE");
                }
                ch = pattern.charAt(i + 1);
                i += 2;
            }
            text.append(ch);
        }
        return new LikePattern(text.toString(), leading, trailing);
    }

    //  ● Matching
    /** Applies the current table rules even when the pattern was parsed under another locale. */
    boolean matches(String text, DataValueComparer comparer) {
        if (!leading && !trailing) {
            return comparer.compare(text, literal) == 0;
        }
        return comparer.containsText(text, literal, !leading, !trailing);
    }
}
