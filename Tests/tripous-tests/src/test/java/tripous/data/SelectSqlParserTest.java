/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises outer SELECT clauses and the reusable parser state. */
class SelectSqlParserTest {
    //  ● Helpers
    /** Checks that no clause from a previous statement remains. */
    private static void checkEmpty(SelectSqlParser parser) {
        assertEquals("", parser.select());
        assertEquals("", parser.from());
        assertEquals("", parser.where());
        assertEquals("", parser.groupBy());
        assertEquals("", parser.having());
        assertEquals("", parser.orderBy());
    }

    //  ● Outer clauses
    /** Subqueries and window ordering remain part of the surrounding clause. */
    @Test
    void keepsNestedSelectsAndWindowFunctions() {
        var parser = SelectSqlParser.execute("""
                select C.Id, row_number() over (order by C.Name) as Position
                from (select Id, Name from Customer where Active = 1) C
                where C.Id in (select O.CustomerId from Orders O where O.Total > 100)
                order by C.Name
                """);
        assertEquals("C.Id, row_number() over (order by C.Name) as Position", parser.select());
        assertEquals("(select Id, Name from Customer where Active = 1) C", parser.from());
        assertEquals("C.Id in (select O.CustomerId from Orders O where O.Total > 100)", parser.where());
        assertEquals("C.Name", parser.orderBy());
    }
    /** Quoted delimiters and comments protect keywords and unmatched parentheses. */
    @Test
    void skipsProtectedRegions() {
        String columns = "[name]] from fake], 'where '' order by (' as Value, \"from\", `having` /* ) from */";
        var parser = new SelectSqlParser("select " + columns + " from Customer -- where hidden )\n"
                + "where Id = 1 order by Id");
        assertEquals(columns, parser.select());
        assertEquals("Customer -- where hidden )", parser.from());
        assertEquals("Id = 1", parser.where());
        assertEquals("", parser.having());
        assertEquals("Id", parser.orderBy());
    }
    /** Both compound keywords allow multiple spaces, tabs and newlines. */
    @Test
    void recognizesGroupedClausesAcrossWhitespace() {
        for (String separator : new String[]{" ", "   ", "\t", "\r\n", " \n\t "}) {
            var parser = new SelectSqlParser("SELECT Kind, COUNT(*) FROM Item GrOuP" + separator
                    + "By Kind HAVING COUNT(*) > 1 ORDER" + separator + "BY Kind DESC");
            assertEquals("Kind, COUNT(*)", parser.select());
            assertEquals("Item", parser.from());
            assertEquals("Kind", parser.groupBy());
            assertEquals("COUNT(*) > 1", parser.having());
            assertEquals("Kind DESC", parser.orderBy());
        }
    }
    /** Identifier fragments and named parameters are not clause delimiters. */
    @Test
    void requiresWholeKeywords() {
        var parser = new SelectSqlParser("select Selected, From_1, SomeWhere, GroupBy, OrderBy from Orders "
                + "where A = :From and B = @Having and C = :Where order by OrderId");
        assertEquals("Selected, From_1, SomeWhere, GroupBy, OrderBy", parser.select());
        assertEquals("Orders", parser.from());
        assertEquals("A = :From and B = @Having and C = :Where", parser.where());
        assertEquals("OrderId", parser.orderBy());
    }

    //  ● Parser state
    /** A new parse replaces all old clauses, including those absent in the new text. */
    @Test
    void resetsOnReuse() {
        var parser = new SelectSqlParser("select Kind from Item where Active = 1 group by Kind having count(*) > 1 order by Kind");
        parser.parse("select Id from Customer");
        assertEquals("Id", parser.select());
        assertEquals("Customer", parser.from());
        assertEquals("", parser.where());
        assertEquals("", parser.groupBy());
        assertEquals("", parser.having());
        assertEquals("", parser.orderBy());
        parser.parse(" \t ");
        checkEmpty(parser);
        parser.parse("select 1");
        assertEquals("1", parser.select());
        parser.parse(null);
        checkEmpty(parser);
    }
    /** Parsing fails without publishing partial results and the parser remains reusable. */
    @Test
    void rejectsUnbalancedParentheses() {
        var parser = new SelectSqlParser("select Id from Customer");
        for (String sql : new String[]{"select Id from Customer where Id in ((1, 2)",
                "select Id from Customer where Id = 1)", "select ) ( from Item"}) {
            assertThrows(IllegalArgumentException.class, () -> parser.parse(sql));
            checkEmpty(parser);
        }
        parser.parse("select (1 + 2) from Item");
        assertEquals("(1 + 2)", parser.select());
        assertEquals("Item", parser.from());
    }
    /** Manual clauses use the same diagnostic labels as the C# parser. */
    @Test
    void displaysAndClearsAssignedClauses() {
        var parser = new SelectSqlParser(null);
        parser.setSelect("Kind");
        parser.setFrom("Item");
        parser.setWhere("Active = 1");
        parser.setGroupBy("Kind");
        parser.setHaving("COUNT(*) > 1");
        parser.setOrderBy("Kind");
        assertEquals("""
                select : Kind
                from : Item
                where : Active = 1
                group by : Kind
                having : COUNT(*) > 1
                order by : Kind
                """.replace("\n", System.lineSeparator()), parser.toString());
        parser.setWhere(null);
        parser.setHaving("   ");
        assertEquals("", parser.where());
        assertEquals("", parser.having());
        parser.clear();
        checkEmpty(parser);
    }
}
