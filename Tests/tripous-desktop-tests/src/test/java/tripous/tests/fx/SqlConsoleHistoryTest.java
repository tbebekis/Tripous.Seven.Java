/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.tests.fx;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tripous.data.DbConnectionInfo;
import tripous.data.DbServerType;
import tripous.data.SqlStore;
import tripous.desktop.fx.SqlConsoleHistory;
import tripous.desktop.fx.SqlConsoleHistoryItem;
import tripous.desktop.fx.SqlConsoleStatementItem;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises SQL history, console boundaries and the text actually submitted to SQLite. */
public class SqlConsoleHistoryTest {
    //  ● History
    /** Preserves exact text and reports bounded navigation, including endpoint restoration. */
    @Test
    void navigation() {
        var history = new SqlConsoleHistory();
        var events = new ArrayList<String>();
        Runnable listener = () -> events.add(history.currentSqlText());
        history.addCurrentSqlTextChangedListener(listener);
        history.prior();
        history.next();
        history.add(null);
        history.add(" \u0085\u00a0\t");
        assertNull(history.current());
        assertTrue(history.bof() && history.eof());
        assertEquals("", history.currentSqlText());
        assertTrue(events.isEmpty());
        String first = " select 1\r\n";
        String last = "select 2";
        history.add(first);
        var original = history.current();
        history.add(first);
        assertSame(original, history.current());
        history.add(last);
        assertFalse(history.bof());
        history.prior();
        assertSame(original, history.current());
        assertTrue(history.bof());
        assertFalse(history.eof());
        history.prior();
        history.next();
        history.next();
        history.removeCurrentSqlTextChangedListener(listener);
        history.prior();
        history.add(last);
        assertTrue(history.eof());
        assertEquals(List.of(first, first, last, first, first, last, last), events);
    }
    /** Queries differing only in a literal's case must reach the database unchanged. */
    @Test
    void literalCase(@TempDir Path directory) throws Exception {
        var info = new DbConnectionInfo();
        info.setConnectionString("Database=" + directory.resolve("case.db"));
        var store = new SqlStore(info);
        var history = new SqlConsoleHistory();
        for (String value : List.of("a", "A")) {
            history.add("SELECT '" + value + "' AS Value");
            var statement = history.current().sqlStatements().getFirst();
            assertEquals(value, store.select(statement.sqlText()).rows().getFirst().get(0));
        }
        history.prior();
        assertEquals("SELECT 'a' AS Value", history.currentSqlText());
    }

    //  ● Statements
    /** Uses only explicit separators and retains line breaks inside a statement. */
    @Test
    void boundaries() {
        String sql = "select 1\r\nselect 2";
        var item = new SqlConsoleHistoryItem(";;" + sql + "; ; -- ignored ;\n /* ; */ ;");
        assertEquals(1, item.sqlStatements().size());
        assertEquals(sql, item.sqlStatements().getFirst().sqlText());
        assertThrows(UnsupportedOperationException.class, () -> item.sqlStatements().clear());
        assertTrue(new SqlConsoleHistoryItem(null).sqlStatements().isEmpty());
        assertTrue(new SqlConsoleHistoryItem(" // ;\n ## ;\r-- ;\n/* ; */").sqlStatements().isEmpty());
        assertEquals("", new SqlConsoleStatementItem(null).statementName());
        assertTrue(SqlConsoleHistoryItem.statementNames().contains("truncate"));
    }
    /** Executes compound queries and data changes through the same provider as the console. */
    @Test
    void multiline(@TempDir Path directory) throws Exception {
        String sql = """
                create table Notes (Value text);
                // ignored ; delete
                insert into Notes
                select 'it''s; fine'
                union all
                select 'other';
                ## ignored ; drop
                /* ; */ select Value from (
                  select Value from Notes
                  where Value <> 'other' -- ; delete
                )
                union all
                select 'last'
                """;
        var item = new SqlConsoleHistoryItem(sql);
        assertEquals(sql, item.sqlText());
        var statements = item.sqlStatements();
        assertEquals(List.of("create", "insert", "select"),
                statements.stream().map(SqlConsoleStatementItem::statementName).toList());
        var info = new DbConnectionInfo();
        info.setConnectionString("Database=" + directory.resolve("batch.db"));
        var store = new SqlStore(info);
        store.execSql(statements.getFirst().sqlText());
        assertEquals(2, store.execSql(statements.get(1).sqlText()));
        var rows = store.select(statements.getLast().sqlText()).rows();
        assertEquals(List.of("it's; fine", "last"), rows.stream().map(row -> row.get(0)).toList());
    }
    /** Distinguishes the outer command from the inner SELECT of a CTE. */
    @Test
    void commonTableExpressions() {
        String prefix = "/* ; */ WITH a AS (\n select 1\n), b AS (select * from a)\n";
        assertTrue(new SqlConsoleStatementItem(prefix + "SELECT * FROM b").isSelect());
        assertEquals("delete", new SqlConsoleStatementItem(prefix + "DELETE FROM t").statementName());
        assertFalse(new SqlConsoleStatementItem("insert into t\nselect 1").isSelect());
    }
    /** Verifies quoted tokens without requiring servers for dialect-specific syntax. */
    @Test
    void dialects() {
        checkQuoted(DbServerType.Sqlite, "\"semi;colon\", [a;b], 'first\n## ;\n// ;\nlast'");
        checkQuoted(DbServerType.MsSql, "[a]];b] /* outer /* ; */ ; */");
        checkQuoted(DbServerType.PostgreSql, "$x$it's;ok$x$, $$;$$, E'a\\';b'");
        checkQuoted(DbServerType.MySql, "'a\\';b', `a;b` # ;\n + 1");
        checkQuoted(DbServerType.Oracle, "q'[a';b]'");
        checkQuoted(DbServerType.Firebird, "q'{a';b}'");
    }
    /** Confirms that provider changes cannot reuse an obsolete parse. */
    @Test
    void changeDialect() {
        var history = new SqlConsoleHistory();
        String text = "select $$a;b$$";
        history.add(text, DbServerType.Sqlite);
        assertEquals(2, history.current().sqlStatements().size());
        history.add(text, DbServerType.PostgreSql);
        assertEquals(1, history.current().sqlStatements().size());
    }

    //  ● Helpers
    /** Requires exactly two statements, preserving the original expression. */
    private static void checkQuoted(DbServerType type, String expression) {
        String first = "SELECT " + expression;
        var item = new SqlConsoleHistoryItem(first + "; SELECT 2", type);
        assertEquals(List.of(first, "SELECT 2"),
                item.sqlStatements().stream().map(SqlConsoleStatementItem::sqlText).toList());
    }
}
