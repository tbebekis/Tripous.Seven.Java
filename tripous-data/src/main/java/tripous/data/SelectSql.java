/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

import tripous.BaseDef;
import tripous.IDef;
import tripous.JsonIgnore;

import java.util.Objects;

/**
 * An editable SELECT descriptor for statements supported by {@link SelectSqlParser}.
 * JSON stores the composed Text. Use assign or clone to retain a separate user condition.
 */
public class SelectSql extends BaseDef {
    private String select = "";
    private String from = "";
    private String where = "";
    private String whereUser = "";
    private String groupBy = "";
    private String having = "";
    private String orderBy = "";

    //  ● Private methods
    /** Tests an optional clause body. */
    private static boolean blank(String body) {
        return body == null || body.isBlank();
    }
    /** Appends a nonempty clause on a new line. */
    private static void appendClause(StringBuilder sql, String keyword, String body) {
        if (!blank(body)) {
            sql.append(System.lineSeparator()).append(keyword).append(' ').append(body.strip());
        }
    }
    /** Keeps a trailing line comment from swallowing a generated closing parenthesis. */
    private static String conditionGroup(String body) {
        String text = body.strip();
        if (text.contains("--")) {
            for (int i = 0; i < text.length();) {
                int end = SqlTextScanner.skipProtectedRegion(text, i, DbServerType.Sqlite);
                if (end == text.length() && text.startsWith("--", i)) {
                    return "(" + text + System.lineSeparator() + ")";
                }
                i = end > i ? end : i + 1;
            }
        }
        return "(" + text + ")";
    }

    //  ● Construction
    /** Creates an empty descriptor with the standard Tripous name. */
    public SelectSql() {
        setName("SelectSql");
    }
    /** Creates a descriptor from the outer clauses of a statement. */
    public SelectSql(String statementText) {
        this();
        parse(statementText);
    }

    //  ● Descriptor operations
    /** Requires a descriptor name and both SELECT and FROM. */
    @Override
    public void checkDescriptor() {
        super.checkDescriptor();
        if (blank(select) || blank(from)) {
            throw new IllegalStateException("SELECT and FROM clauses are required.");
        }
    }
    /** Copies identity and separate clauses while retaining the target's runtime tag and listeners. */
    @Override
    public void assign(IDef source) {
        Objects.requireNonNull(source, "source");
        if (source == this) {
            return;
        }
        if (!(source instanceof SelectSql other)) {
            throw new IllegalArgumentException("The source must be a SelectSql.");
        }
        setName(other.assignedName);
        setTitleKey(other.assignedTitleKey);
        select = other.select;
        from = other.from;
        where = other.where;
        whereUser = other.whereUser;
        groupBy = other.groupBy;
        having = other.having;
        orderBy = other.orderBy;
    }
    /** Returns an independent descriptor without merging WHERE and the user condition. */
    @Override
    public SelectSql clone() {
        return (SelectSql) super.clone();
    }
    /** Clears all clauses and retains the descriptor identity. */
    @Override
    public void clear() {
        select = "";
        from = "";
        where = "";
        whereUser = "";
        groupBy = "";
        having = "";
        orderBy = "";
    }

    //  ● SQL text
    /** Replaces the clauses after successful parsing and resets the additional condition. */
    public void parse(String statementText) {
        var parser = SelectSqlParser.execute(statementText);
        select = parser.select();
        from = parser.from();
        where = parser.where();
        whereUser = "";
        groupBy = parser.groupBy();
        having = parser.having();
        orderBy = parser.orderBy();
    }
    /** Composes the statement with each condition grouped when both are present. */
    public String getSqlText() {
        if (blank(select)) {
            return "";
        }
        var sql = new StringBuilder("select ").append(select.strip());
        appendClause(sql, "from", from);
        String condition = where;
        if (!blank(whereUser)) {
            condition = blank(where) ? whereUser : conditionGroup(where) + " AND " + conditionGroup(whereUser);
        }
        appendClause(sql, "where", condition);
        appendClause(sql, "group by", groupBy);
        appendClause(sql, "having", having);
        appendClause(sql, "order by", orderBy);
        return sql.toString();
    }
    /** Returns the composed SQL stored in JSON. */
    public String text() {
        return getSqlText();
    }
    /** Parses the supplied SQL as a new statement. */
    public void setText(String value) {
        parse(value);
    }

    //  ● Clauses
    /** Returns the SELECT body without its keyword. */
    @JsonIgnore
    public String select() {
        return select;
    }
    /** Sets the SELECT body without its keyword. */
    public void setSelect(String value) {
        select = value;
    }
    /** Returns the FROM body without its keyword. */
    @JsonIgnore
    public String from() {
        return from;
    }
    /** Sets the FROM body without its keyword. */
    public void setFrom(String value) {
        from = value;
    }
    /** Returns the WHERE body without its keyword. */
    @JsonIgnore
    public String where() {
        return where;
    }
    /** Sets the WHERE body without its keyword. */
    public void setWhere(String value) {
        where = value;
    }
    /** Returns the additional application-supplied condition. */
    @JsonIgnore
    public String whereUser() {
        return whereUser;
    }
    /** Sets the additional application-supplied condition. */
    public void setWhereUser(String value) {
        whereUser = value;
    }
    /** Returns the GROUP BY body without its keyword. */
    @JsonIgnore
    public String groupBy() {
        return groupBy;
    }
    /** Sets the GROUP BY body without its keyword. */
    public void setGroupBy(String value) {
        groupBy = value;
    }
    /** Returns the HAVING body without its keyword. */
    @JsonIgnore
    public String having() {
        return having;
    }
    /** Sets the HAVING body without its keyword. */
    public void setHaving(String value) {
        having = value;
    }
    /** Returns the ORDER BY body without its keyword. */
    @JsonIgnore
    public String orderBy() {
        return orderBy;
    }
    /** Sets the ORDER BY body without its keyword. */
    public void setOrderBy(String value) {
        orderBy = value;
    }
}
