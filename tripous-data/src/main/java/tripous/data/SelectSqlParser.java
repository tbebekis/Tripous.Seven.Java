/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

import java.util.EnumMap;
import java.util.Locale;

/**
 * Splits a single SELECT into its outer clauses, retaining the original clause bodies.
 * This is a clause splitter for ordinary queries. It does not validate SQL grammar or
 * handle leading WITH clauses, set operations or dialect-specific trailing clauses.
 */
public final class SelectSqlParser {
    private enum Clause {
        Select, From, Where, GroupBy, Having, OrderBy
    }

    private final EnumMap<Clause, String> clauses = new EnumMap<>(Clause.class);

    //  ● Private methods
    /** Returns the first position after an identifier or keyword. */
    private static int wordEnd(String text, int start) {
        int i = start;
        while (i < text.length()) {
            char ch = text.charAt(i);
            if (!Character.isLetterOrDigit(ch) && ch != '_' && ch != '$') {
                break;
            }
            i++;
        }
        return i;
    }
    /** Matches BY after one or more whitespace characters, including line breaks. */
    private static int byEnd(String text, int start) {
        int i = start;
        while (i < text.length() && Character.isWhitespace(text.charAt(i))) {
            i++;
        }
        return i > start && text.regionMatches(true, i, "by", 0, 2) && wordEnd(text, i) == i + 2
                ? i + 2 : start;
    }
    /** Returns the clause introduced by a complete outer keyword. */
    private static Clause keyword(String word) {
        return switch (word.toUpperCase(Locale.ROOT)) {
            case "SELECT" -> Clause.Select;
            case "FROM" -> Clause.From;
            case "WHERE" -> Clause.Where;
            case "GROUP" -> Clause.GroupBy;
            case "HAVING" -> Clause.Having;
            case "ORDER" -> Clause.OrderBy;
            default -> null;
        };
    }
    /** Stores a manually assigned body, treating missing or blank text as an empty clause. */
    private void setClause(Clause clause, String value) {
        clauses.put(clause, value == null || value.isBlank() ? "" : value);
    }

    //  ● Construction
    /** Parses the supplied statement. Null or blank text yields empty clauses. */
    public SelectSqlParser(String text) {
        parse(text);
    }

    //  ● Parsing
    /** Creates a parser with the clauses of the supplied statement. */
    public static SelectSqlParser execute(String text) {
        return new SelectSqlParser(text);
    }
    /** Replaces all clauses. Unbalanced parentheses raise IllegalArgumentException and leave the parser empty. */
    public void parse(String text) {
        clear();
        if (text == null || text.isBlank()) {
            return;
        }
        var result = new EnumMap<Clause, String>(Clause.class);
        Clause current = null;
        int body = 0;
        int depth = 0;
        for (int i = 0; i < text.length();) {
            // Use the same default quoting rules as the C# parser, independently of a connection.
            int end = SqlTextScanner.skipProtectedRegion(text, i, DbServerType.Sqlite);
            if (end > i) {
                i = end;
                continue;
            }
            int start = i;
            char ch = text.charAt(i++);
            if (ch == '(') {
                depth++;
            } else if (ch == ')') {
                if (--depth < 0) {
                    throw new IllegalArgumentException("Unexpected closing parenthesis at index " + start);
                }
            } else if (depth == 0 && (Character.isLetterOrDigit(ch) || ch == '_' || ch == '$')) {
                i = wordEnd(text, start);
                if (start > 0 && ":@".indexOf(text.charAt(start - 1)) >= 0) {
                    continue;
                }
                var next = keyword(text.substring(start, i));
                if (next == null) {
                    continue;
                }
                if (next == Clause.GroupBy || next == Clause.OrderBy) {
                    int afterBy = byEnd(text, i);
                    if (afterBy == i) {
                        continue;
                    }
                    i = afterBy;
                }
                if (current != null) {
                    result.put(current, text.substring(body, start).strip());
                }
                current = next;
                body = i;
            }
        }
        if (depth != 0) {
            throw new IllegalArgumentException("Unclosed parenthesis in SELECT statement");
        }
        if (current != null) {
            result.put(current, text.substring(body).strip());
        }
        clauses.putAll(result);
    }
    /** Removes all parsed and manually assigned clauses. */
    public void clear() {
        clauses.clear();
    }
    /** Lists the six clause bodies for diagnostics. */
    @Override
    public String toString() {
        return "select : %s%nfrom : %s%nwhere : %s%ngroup by : %s%nhaving : %s%norder by : %s%n"
                .formatted(select(), from(), where(), groupBy(), having(), orderBy());
    }

    //  ● Clauses
    /** Returns the SELECT body without the keyword. */
    public String select() {
        return clauses.getOrDefault(Clause.Select, "");
    }
    /** Sets the SELECT body without the keyword. */
    public void setSelect(String value) {
        setClause(Clause.Select, value);
    }
    /** Returns the FROM body without the keyword. */
    public String from() {
        return clauses.getOrDefault(Clause.From, "");
    }
    /** Sets the FROM body without the keyword. */
    public void setFrom(String value) {
        setClause(Clause.From, value);
    }
    /** Returns the WHERE body without the keyword. */
    public String where() {
        return clauses.getOrDefault(Clause.Where, "");
    }
    /** Sets the WHERE body without the keyword. */
    public void setWhere(String value) {
        setClause(Clause.Where, value);
    }
    /** Returns the GROUP BY body without the keyword. */
    public String groupBy() {
        return clauses.getOrDefault(Clause.GroupBy, "");
    }
    /** Sets the GROUP BY body without the keyword. */
    public void setGroupBy(String value) {
        setClause(Clause.GroupBy, value);
    }
    /** Returns the HAVING body without the keyword. */
    public String having() {
        return clauses.getOrDefault(Clause.Having, "");
    }
    /** Sets the HAVING body without the keyword. */
    public void setHaving(String value) {
        setClause(Clause.Having, value);
    }
    /** Returns the ORDER BY body without the keyword. */
    public String orderBy() {
        return clauses.getOrDefault(Clause.OrderBy, "");
    }
    /** Sets the ORDER BY body without the keyword. */
    public void setOrderBy(String value) {
        setClause(Clause.OrderBy, value);
    }
}
