/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.desktop.fx;

import java.util.Objects;

import tripous.data.DbServerType;

/** One SQL console statement and its leading command. */
public class SqlConsoleStatementItem {
    private final String sqlText;
    private final String statementName;

    //  ● Construction
    /** Describes one statement using the default connection dialect. */
    public SqlConsoleStatementItem(String sqlText) {
        this(sqlText, DbServerType.Sqlite);
    }
    /** Describes one statement without changing its original text. */
    public SqlConsoleStatementItem(String sqlText, DbServerType serverType) {
        this.sqlText = Objects.requireNonNullElse(sqlText, "");
        statementName = new SqlConsoleParser(this.sqlText, serverType).command();
    }
    /** Accepts a command already identified while splitting a batch. */
    SqlConsoleStatementItem(String sqlText, String command) {
        this.sqlText = sqlText;
        statementName = command;
    }

    //  ● Properties
    /** Returns the SQL to pass to the store. */
    public String sqlText() {
        return sqlText;
    }
    /** Returns the lower-case command or an empty string when no command is recognized. */
    public String statementName() {
        return statementName;
    }
    /** Reports whether the statement requests a SELECT result. */
    public boolean isSelect() {
        return statementName.equals("select");
    }
}
