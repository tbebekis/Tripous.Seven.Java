/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

import java.util.ArrayList;
import java.util.List;

/** Finds named SQL parameters in source order, preserving repeated occurrences. */
public final class SqlParamScanner {
    //  ● Construction
    /** Prevents instantiation. */
    private SqlParamScanner() {
    }

    //  ● Scanning
    /** Scans using Tripous default SQLite quoting rules. */
    public static List<SqlParamRef> scan(String sqlText, char prefix) {
        return scan(sqlText, prefix, DbServerType.Sqlite);
    }
    /** Finds references using the selected server's SQL dialect. */
    static List<SqlParamRef> scan(String sqlText, char prefix, DbServerType serverType) {
        return scan(sqlText, prefix, serverType, false);
    }
    /** Optionally rejects positional input while leaving PostgreSQL JDBC escaped operators intact. */
    static List<SqlParamRef> scan(String text, char prefix, DbServerType type, boolean forCommand) {
        var refs = new ArrayList<SqlParamRef>();
        int i = 0;
        while (i < text.length()) {
            int end = SqlTextScanner.skipProtectedRegion(text, i, type);
            if (end != i) {
                i = end;
                continue;
            }
            char ch = text.charAt(i++);
            if (forCommand && ch == '?') {
                if (type == DbServerType.PostgreSql && i < text.length() && text.charAt(i) == '?') {
                    i++;
                    continue;
                }
                throw new IllegalArgumentException("Use named SQL parameters instead of JDBC placeholders.");
            }
            if (ch != prefix || i == text.length()) {
                continue;
            }
            char first = text.charAt(i);
            if (first == prefix) {
                i++;
            } else if (first == '_' || Character.isLetter(first)) {
                int start = i++;
                while (i < text.length() && (text.charAt(i) == '_' || Character.isLetterOrDigit(text.charAt(i)))) {
                    i++;
                }
                refs.add(new SqlParamRef(text.substring(start, i), start - 1));
            }
        }
        return refs;
    }
}
