/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

/** SQL regions whose contents are opaque to parameter and token scanners. */
final class SqlTextScanner {
    //  ● Private methods
    /** Skips a quoted string or identifier, including doubled terminators. */
    private static int quotedEnd(String text, int start, boolean escapes) {
        char end = text.charAt(start) == '[' ? ']' : text.charAt(start);
        int i = start + 1;
        while (i < text.length()) {
            char ch = text.charAt(i++);
            if (escapes && ch == '\\' && i < text.length()) {
                i++;
            } else if (ch == end) {
                if (i == text.length() || text.charAt(i) != end) {
                    break;
                }
                i++;
            }
        }
        return i;
    }
    /** Tests the boundary before a PostgreSQL escape string or dollar quote. */
    private static boolean boundary(String text, int index) {
        if (index == 0) {
            return true;
        }
        char ch = text.charAt(index - 1);
        return ch != '_' && ch != '$' && !Character.isLetterOrDigit(ch);
    }
    /** Returns the end of a PostgreSQL dollar string or the original index. */
    private static int dollarEnd(String text, int start) {
        int i = start + 1;
        while (i < text.length() && text.charAt(i) != '$') {
            char ch = text.charAt(i);
            if (ch != '_' && !Character.isLetter(ch) && !(i > start + 1 && Character.isDigit(ch))) {
                return start;
            }
            i++;
        }
        if (i == text.length()) {
            return start;
        }
        String delimiter = text.substring(start, i + 1);
        int end = text.indexOf(delimiter, i + 1);
        return end < 0 ? text.length() : end + delimiter.length();
    }
    /** Skips nested comments only in dialects supporting them. */
    private static int commentEnd(String text, int i, boolean nested) {
        int depth = 1;
        while (i < text.length()) {
            if (text.startsWith("*/", i)) {
                i += 2;
                if (--depth == 0) {
                    return i;
                }
            } else if (nested && text.startsWith("/*", i)) {
                depth++;
                i += 2;
            } else {
                i++;
            }
        }
        return i;
    }

    /** MySQL also accepts a hash and requires a separator after a double dash. */
    private static boolean startsLineComment(String text, int i, boolean mysql) {
        if (!text.startsWith("--", i)) {
            return mysql && text.charAt(i) == '#';
        }
        if (!mysql) {
            return true;
        }
        return i + 2 < text.length() && (Character.isWhitespace(text.charAt(i + 2))
                || Character.isISOControl(text.charAt(i + 2)));
    }

    //  ● Construction
    /** Prevents instantiation. */
    private SqlTextScanner() {
    }

    //  ● Scanning
    /** Appends LIMIT to a single list query, ignoring nested queries and protected regions. */
    static String applyLimit(String text, int limit, DbServerType type) {
        if (text == null || text.isBlank() || limit <= 0) {
            throw new IllegalArgumentException("List SQL and a positive row limit are required.");
        }
        int depth = 0;
        int lastCodeEnd = 0;
        int i = 0;
        while (i < text.length()) {
            int start = i;
            int end = skipProtectedRegion(text, start, type);
            if (end != start) {
                if (!text.startsWith("/*", start) && !startsLineComment(text, start, type == DbServerType.MySql)) {
                    lastCodeEnd = end;
                }
                i = end;
                continue;
            }
            char ch = text.charAt(i++);
            if (Character.isWhitespace(ch) || ch == ';') {
                continue;
            }
            if (ch == '(') {
                depth++;
            } else if (ch == ')') {
                depth--;
            } else if (Character.isLetter(ch) || ch == '_') {
                while (i < text.length() && (Character.isLetterOrDigit(text.charAt(i))
                        || text.charAt(i) == '_' || text.charAt(i) == '$')) {
                    i++;
                }
                boolean parameter = start > 0 && ":@$".indexOf(text.charAt(start - 1)) >= 0;
                if (depth == 0 && !parameter && i - start == 5 && text.regionMatches(true, start, "limit", 0, 5)) {
                    throw new IllegalStateException("Tripous list queries must not specify a top-level LIMIT.");
                }
            }
            lastCodeEnd = i;
        }
        if (lastCodeEnd == 0) {
            throw new IllegalArgumentException("A list query is required.");
        }
        return text.substring(0, lastCodeEnd) + " LIMIT " + limit + text.substring(lastCodeEnd);
    }
    /** Returns the first index after a protected region, or the input index for ordinary SQL. */
    static int skipProtectedRegion(String text, int i, DbServerType type) {
        boolean pg = type == DbServerType.PostgreSql;
        boolean mysql = type == DbServerType.MySql;
        char ch = text.charAt(i);
        if (pg && ch == '$' && boundary(text, i)) {
            return dollarEnd(text, i);
        }
        if (ch == '\'' || ch == '"' || (!pg && ch == '`') || (!pg && !mysql && ch == '[')) {
            boolean escapes = (mysql && ch != '`') || (pg && ch == '\'' && i > 0
                    && (text.charAt(i - 1) == 'E' || text.charAt(i - 1) == 'e') && boundary(text, i - 1));
            return quotedEnd(text, i, escapes);
        }
        if (text.startsWith("/*", i)) {
            return commentEnd(text, i + 2, pg || type == DbServerType.MsSql);
        }
        if (startsLineComment(text, i, mysql)) {
            while (i < text.length() && text.charAt(i) != '\n' && text.charAt(i) != '\r') {
                i++;
            }
        }
        return i;
    }
}
