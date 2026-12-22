/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data.internal;

import java.text.Collator;
import java.text.Normalizer;
import java.util.Locale;
import java.util.Objects;

/** Compares table values without changing stored text or identifier matching. */
public final class DataValueComparer {
    private final Locale locale;
    private final boolean caseSensitive;
    private Collator collator;

    //  ● Private methods
    /** Creates the locale rules only for tables that actually compare text. */
    private Collator collator() {
        if (collator == null) {
            collator = Collator.getInstance(locale);
            collator.setStrength(Collator.TERTIARY);
            collator.setDecomposition(Collator.CANONICAL_DECOMPOSITION);
        }
        return collator;
    }
    /** Ignores trailing DataTable padding and folds case without losing Greek accents. */
    private String prepare(String text) {
        return fold(trimPadding(text));
    }
    /** Removes padding without changing internal spaces used for pattern searches. */
    private static String trimPadding(String text) {
        int end = text.length();
        while (end > 0 && (text.charAt(end - 1) == ' ' || text.charAt(end - 1) == '\u3000')) {
            end--;
        }
        return text.substring(0, end);
    }
    /** Folds case and width while leaving the supplied boundaries intact. */
    private String fold(String value) {
        int end = value.length();
        if (caseSensitive) {
            return value;
        }
        // Fold only width variants and Latin ligatures. General NFKC would also merge unrelated symbols.
        StringBuilder folded = null;
        for (int i = 0; i < end; i++) {
            char ch = value.charAt(i);
            if (ch >= '\uFF01' && ch <= '\uFF5E' || ch >= '\uFB00' && ch <= '\uFB06') {
                if (folded == null) {
                    folded = new StringBuilder(end).append(value, 0, i);
                }
                folded.append(Normalizer.normalize(String.valueOf(ch), Normalizer.Form.NFKC));
            } else if (folded != null) {
                folded.append(ch);
            }
        }
        return (folded == null ? value : folded.toString()).toLowerCase(locale).replace('ς', 'σ');
    }

    //  ● Construction
    /** Captures the comparison settings for one table. */
    public DataValueComparer(Locale locale, boolean caseSensitive) {
        this.locale = Objects.requireNonNull(locale, "locale");
        this.caseSensitive = caseSensitive;
    }

    //  ● Comparison
    /** Returns the culture used for text values. */
    public Locale locale() {
        return locale;
    }
    /** Reports whether case distinguishes text values. */
    public boolean caseSensitive() {
        return caseSensitive;
    }
    /** Orders two non-null text values. */
    public int compare(String left, String right) {
        return left.equals(right) ? 0 : collator().compare(prepare(left), prepare(right));
    }
    /** Searches canonically equivalent text, treating trailing padding as significant inside a pattern. */
    public boolean containsText(String text, String literal, boolean atStart, boolean atEnd) {
        String source = Normalizer.normalize(prepare(text), Normalizer.Form.NFC);
        String part = Normalizer.normalize(atEnd ? prepare(literal) : fold(literal), Normalizer.Form.NFC);
        if (atStart) {
            return source.startsWith(part);
        }
        return atEnd ? source.endsWith(part) : source.contains(part);
    }
    /** Preserves ordinary equality for nulls and non-text values. */
    public boolean matches(Object left, Object right) {
        return left instanceof String a && right instanceof String b ? compare(a, b) == 0 : Objects.equals(left, right);
    }
    /** Returns a hash key consistent with pairwise equality for bulk uniqueness checks. */
    public Object key(Object value) {
        return value instanceof String text ? collator().getCollationKey(prepare(text)) : value;
    }
}
