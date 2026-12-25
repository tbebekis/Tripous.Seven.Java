/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.desktop.fx;

import java.util.List;
import java.util.Objects;

import tripous.data.DbServerType;

/** An immutable editor snapshot and the statements parsed from it. */
public class SqlConsoleHistoryItem {
    private static final List<String> names = List.of("select", "execute", "exec", "insert", "update",
            "delete", "create", "alter", "drop", "truncate");
    private final String sqlText;
    private final DbServerType serverType;
    private final List<SqlConsoleStatementItem> sqlStatements;

    //  ● Construction
    /** Parses the editor text using the default connection dialect. */
    public SqlConsoleHistoryItem(String sqlText) {
        this(sqlText, DbServerType.Sqlite);
    }
    /** Parses semicolon-separated statements for the selected provider. */
    public SqlConsoleHistoryItem(String sqlText, DbServerType serverType) {
        this.sqlText = Objects.requireNonNullElse(sqlText, "");
        this.serverType = Objects.requireNonNull(serverType, "serverType");
        sqlStatements = new SqlConsoleParser(this.sqlText, serverType).parse();
    }

    //  ● Properties
    /** Returns the exact editor text, including comments and line endings. */
    public String sqlText() {
        return sqlText;
    }
    /** Returns the dialect used when the entry was parsed. */
    DbServerType serverType() {
        return serverType;
    }
    /** Returns the statements in execution order. */
    public List<SqlConsoleStatementItem> sqlStatements() {
        return sqlStatements;
    }
    /** Returns the traditional command names without restricting other SQL commands. */
    public static List<String> statementNames() {
        return names;
    }
}
