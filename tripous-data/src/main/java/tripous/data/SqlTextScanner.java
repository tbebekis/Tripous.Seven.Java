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

    /** Separates an inserted clause from the following token. */
    private static String insertClause(String text, int at, String clause) {
        String space = at < text.length() && !Character.isWhitespace(text.charAt(at)) ? " " : "";
        return text.substring(0, at) + clause + space + text.substring(at);
    }

    //  ● Construction
    /** Prevents instantiation. */
    private SqlTextScanner() {
    }

    //  ● Scanning
    /** Removes the final terminator and ends any line comment before appending SQL. */
    static String prepareForAppend(String text, DbServerType type) {
        int last = 0;
        for (int i = 0; i < text.length();) {
            int end = skipProtectedRegion(text, i, type);
            if (end > i) {
                if (!text.startsWith("/*", i) && !startsLineComment(text, i, type == DbServerType.MySql)) {
                    last = end;
                }
                i = end;
            } else if (!Character.isWhitespace(text.charAt(i++))) {
                last = i;
            }
        }
        if (last > 0 && text.charAt(last - 1) == ';') {
            text = text.substring(0, last - 1) + text.substring(last);
        }
        return text + "\n";
    }
    /** Applies a dialect-specific limit to the outer query only. */
    static String applyLimit(String text, int limit, DbServerType type) {
        if (text == null || text.isBlank() || limit <= 0) {
            throw new IllegalArgumentException("List SQL and a positive row limit are required.");
        }
        boolean mysql = type == DbServerType.MySql;
        boolean pg = type == DbServerType.PostgreSql;
        boolean ms = type == DbServerType.MsSql;
        int depth = 0, last = 0, lock = -1, select = -1, top = -1, hint = -1;
        boolean afterSelect = false, compound = false, ordered = false;
        for (int i = 0; i < text.length();) {
            int start = i;
            if (mysql && text.startsWith("/*!", start)) {
                throw new IllegalStateException("Executable comments are not allowed in MySQL list queries.");
            }
            int end = skipProtectedRegion(text, start, type);
            if (end > start) {
                if (!text.startsWith("/*", start) && !startsLineComment(text, start, mysql)) {
                    last = end;
                    afterSelect = false;
                }
                i = end;
                continue;
            }
            char ch = text.charAt(i++);
            if (Character.isWhitespace(ch)) {
                continue;
            }
            boolean nextAfterSelect = false;
            if (ch == '(' || (pg && ch == '[')) {
                depth++;
            } else if (ch == ')' || (pg && ch == ']')) {
                depth--;
            } else if (Character.isLetter(ch) || ch == '_') {
                while (i < text.length() && (Character.isLetterOrDigit(text.charAt(i))
                        || text.charAt(i) == '_' || text.charAt(i) == '$')) {
                    i++;
                }
                if (depth == 0 && (start == 0 || ":@$".indexOf(text.charAt(start - 1)) < 0)) {
                    String word = text.substring(start, i).toUpperCase(java.util.Locale.ROOT);
                    boolean conflict = switch (type) {
                        case Sqlite, MySql -> word.equals("LIMIT");
                        case PostgreSql -> word.equals("LIMIT") || word.equals("FETCH");
                        case Oracle -> word.equals("FETCH") || word.equals("OFFSET") || word.equals("FOR");
                        case Firebird -> word.equals("FETCH") || word.equals("OFFSET") || word.equals("ROWS")
                                || (afterSelect && (word.equals("FIRST") || word.equals("SKIP")));
                        case MsSql -> (afterSelect && word.equals("TOP"))
                                || (ordered && (word.equals("OFFSET") || word.equals("FETCH")));
                    };
                    if (conflict) {
                        throw new IllegalStateException("Tripous list queries must not specify a top-level " + word + ".");
                    }
                    if (mysql && lock < 0 && (word.equals("FOR") || word.equals("LOCK"))) {
                        lock = last;
                    }
                    nextAfterSelect = word.equals("SELECT");
                    if (ms) {
                        if (nextAfterSelect && select < 0) {
                            select = start;
                            top = i;
                        } else if (afterSelect && (word.equals("DISTINCT") || word.equals("ALL"))) {
                            nextAfterSelect = true;
                            if (!compound && top == last) {
                                top = i;
                            }
                        }
                        compound |= word.equals("UNION") || word.equals("INTERSECT") || word.equals("EXCEPT");
                        ordered |= word.equals("ORDER");
                        if (word.equals("OPTION")) {
                            hint = last;
                        }
                    }
                }
            }
            afterSelect = nextAfterSelect;
            last = i;
        }
        if (last > 0 && text.charAt(last - 1) == ';') {
            last--;
            if (type == DbServerType.Oracle) {
                text = text.substring(0, last) + text.substring(last + 1);
            }
        }
        if (last == 0) {
            throw new IllegalArgumentException("A list query is required.");
        }
        if (ms) {
            if (select < 0) {
                throw new IllegalStateException("SQL Server requires an outer SELECT.");
            }
            if (!compound) {
                return insertClause(text, top, " TOP (" + limit + ")");
            }
            int end = hint < 0 ? last : hint;
            if (ordered) {
                return text.substring(0, end) + " OFFSET 0 ROWS FETCH NEXT " + limit + " ROWS ONLY" + text.substring(end);
            }
            return text.substring(0, select) + "SELECT TOP (" + limit + ") * FROM (" + text.substring(select, end)
                    + ") AS TripousList" + text.substring(end);
        }
        if (lock >= 0) {
            return insertClause(text, lock, " LIMIT " + limit);
        }
        String clause = type == DbServerType.Firebird || type == DbServerType.Oracle
                ? " FETCH FIRST " + limit + " ROWS ONLY" : " LIMIT " + limit;
        return text.substring(0, last) + clause + text.substring(last);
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
