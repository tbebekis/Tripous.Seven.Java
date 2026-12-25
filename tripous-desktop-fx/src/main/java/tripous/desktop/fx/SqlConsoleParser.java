/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.desktop.fx;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.regex.Pattern;

import tripous.Strings;
import tripous.data.DbServerType;

/** Splits console input without interpreting SQL inside comments, identifiers or literals. */
final class SqlConsoleParser {
    private static final Pattern dollar = Pattern.compile("\\$(?:[\\p{L}_][\\p{L}\\p{N}_]*)?\\$");
    private final String text;
    private final DbServerType type;
    private final boolean postgres;
    private final boolean mysql;

    //  ● Protected regions
    /** Recognizes whitespace used by the console, including nonbreaking spaces. */
    private static boolean space(char ch) {
        return Character.isWhitespace(ch) || Character.isSpaceChar(ch) || ch == '\u0085';
    }
    /** Tests whether a prefix starts outside an identifier. */
    private boolean boundary(int at) {
        if (at == 0) {
            return true;
        }
        char ch = text.charAt(at - 1);
        return !Character.isLetterOrDigit(ch) && ch != '_' && ch != '$';
    }
    /** Finds the closing quote, allowing doubled quotes and dialect-specific escapes. */
    private int quotedEnd(int at, char end, boolean escapes) {
        for (int i = at + 1; i < text.length(); i++) {
            char ch = text.charAt(i);
            if (ch == '\\' && escapes) {
                i++;
            } else if (ch == end) {
                if (i + 1 == text.length() || text.charAt(i + 1) != end) {
                    return i + 1;
                }
                i++;
            }
        }
        return text.length();
    }
    /** Consumes a tagged literal through its matching delimiter. */
    private int through(int from, String delimiter) {
        int end = text.indexOf(delimiter, from);
        return end < 0 ? text.length() : end + delimiter.length();
    }
    /** Returns the next offset after a quoted token or the original offset for ordinary text. */
    private int protectedEnd(int at) {
        char ch = text.charAt(at);
        if (ch == '\'' || ch == '"') {
            boolean escaped = mysql || postgres && ch == '\'' && at > 0 && boundary(at - 1)
                    && "Ee".indexOf(text.charAt(at - 1)) >= 0;
            return quotedEnd(at, ch, escaped);
        }
        if (ch == '[' && (type == DbServerType.MsSql || type == DbServerType.Sqlite)) {
            return quotedEnd(at, ']', false);
        }
        if (ch == '`' && (mysql || type == DbServerType.Sqlite)) {
            return quotedEnd(at, ch, false);
        }
        if (postgres && ch == '$' && boundary(at)) {
            var match = dollar.matcher(text).region(at, text.length());
            if (match.lookingAt()) {
                return through(match.end(), match.group());
            }
        }
        if ((type == DbServerType.Oracle || type == DbServerType.Firebird)
                && (ch == 'q' || ch == 'Q') && boundary(at) && at + 2 < text.length() && text.charAt(at + 1) == '\'') {
            char open = text.charAt(at + 2);
            int pair = "([{<".indexOf(open);
            return through(at + 3, (pair < 0 ? open : ")]}>".charAt(pair)) + "'");
        }
        return at;
    }
    /** Handles nested block comments only for providers supporting nesting. */
    private int blockEnd(int at) {
        boolean nested = postgres || type == DbServerType.MsSql || type == DbServerType.Firebird;
        int depth = 1;
        int i = at + 2;
        while (i < text.length() && depth > 0) {
            if (text.startsWith("*/", i)) {
                depth--;
                i += 2;
            } else if (nested && text.startsWith("/*", i)) {
                depth++;
                i += 2;
            } else {
                i++;
            }
        }
        return i;
    }
    /** Recognizes provider line comments. */
    private boolean lineComment(int at) {
        return mysql && text.charAt(at) == '#' || text.startsWith("--", at)
                && (!mysql || at + 2 == text.length() || space(text.charAt(at + 2)));
    }

    /** Reads one identifier without interpreting keyword prefixes as complete commands. */
    private int wordEnd(int at) {
        int i = at + 1;
        while (i < text.length()) {
            char ch = text.charAt(i);
            if (!Character.isLetterOrDigit(ch) && ch != '_' && ch != '$') {
                break;
            }
            i++;
        }
        return i;
    }
    /** For a WITH clause, use the outer data command rather than a nested query. */
    private String commandName(String current, int start, int end, int depth) {
        if (current == null) {
            return text.substring(start, end).toLowerCase(Locale.ROOT);
        }
        if (depth == 0 && current.equals("with")) {
            String word = text.substring(start, end).toLowerCase(Locale.ROOT);
            return switch (word) {
                case "select", "insert", "update", "delete", "merge" -> word;
                default -> current;
            };
        }
        return current;
    }

    //  ● Construction
    /** Uses one dialect throughout a batch. */
    SqlConsoleParser(String text, DbServerType type) {
        this.text = text;
        this.type = Objects.requireNonNull(type, "serverType");
        postgres = type == DbServerType.PostgreSql;
        mysql = type == DbServerType.MySql;
    }

    //  ● Parsing
    /** Returns the first command without rewriting the supplied statement. */
    String command() {
        var items = parse();
        return items.isEmpty() ? "" : items.getFirst().statementName();
    }
    /** Keeps SQL comments and hints intact, removing only console-specific comment lines. */
    List<SqlConsoleStatementItem> parse() {
        var items = new ArrayList<SqlConsoleStatementItem>();
        var sql = new StringBuilder();
        boolean lineStart = true;
        int depth = 0;
        String name = null;
        for (int i = 0; i <= text.length();) {
            boolean end = i == text.length();
            char ch = end ? 0 : text.charAt(i);
            if (end || ch == ';' && depth == 0) {
                if (name != null) {
                    items.add(new SqlConsoleStatementItem(Strings.trim(sql.toString()), name));
                }
                sql.setLength(0);
                name = null;
                lineStart = false;
                i++;
                continue;
            }
            if (space(ch)) {
                sql.append(ch);
                lineStart |= ch == '\r' || ch == '\n';
                i++;
                continue;
            }
            boolean consoleComment = lineStart && (text.startsWith("//", i) || text.startsWith("##", i));
            lineStart = false;
            if (consoleComment || lineComment(i)) {
                int start = i;
                while (i < text.length() && text.charAt(i) != '\r' && text.charAt(i) != '\n') {
                    i++;
                }
                if (!consoleComment) {
                    sql.append(text, start, i);
                }
                continue;
            }
            if (text.startsWith("/*", i)) {
                int next = blockEnd(i);
                sql.append(text, i, next);
                i = next;
                continue;
            }
            int next = protectedEnd(i);
            if (next == i) {
                next++;
                if (ch == '(') {
                    depth++;
                } else if (ch == ')' && depth > 0) {
                    depth--;
                } else if (Character.isLetter(ch) || ch == '_') {
                    next = wordEnd(i);
                    name = commandName(name, i, next, depth);
                }
            }
            if (name == null) {
                name = "";
            }
            sql.append(text, i, next);
            i = next;
        }
        return List.copyOf(items);
    }
}
