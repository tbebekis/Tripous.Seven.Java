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

/** Exercises outer ordering independently of a running database. */
class SqlTextScannerTest {
    //  ● Projection
    /** Preserves distinct aliases for joined columns with the same source name. */
    @Test
    void resolvesQualifiedKeysAndOrdinals() {
        String sql = "select distinct C.Id, C.Name AS CustomerName, N.Name CountryName "
                + "from Customer C join Country N on C.CountryId=N.Id ";
        for (var type : DbServerType.values()) {
            var result = SqlTextScanner.extractOrderBy(sql + "order by C.Name desc, N.Name, C.Id asc, 2", type);
            assertEquals(sql + "\n", result.sql());
            assertEquals("\norder by CustomerName desc, CountryName, Id asc, 2", result.orderBy());
        }
    }
    /** Retains output delimiters, modifiers and wildcard references. */
    @Test
    void preservesQuotedOutputsAndModifiers() {
        String sql = "select [C].[Name] as [Full Name], C.* from Customer C order by C.Name collate Latin1_General_CI_AS, C.Id";
        assertEquals("\norder by [Full Name] collate Latin1_General_CI_AS, Id",
                SqlTextScanner.extractOrderBy(sql, DbServerType.MsSql).orderBy());
        sql = "select C.Name as \"Full Name\" from Customer C order by C.Name desc nulls last";
        assertEquals("\norder by \"Full Name\" desc nulls last",
                SqlTextScanner.extractOrderBy(sql, DbServerType.PostgreSql).orderBy());
        sql = "select C.Name as `Full Name` from Customer C order by `Full Name`";
        assertEquals("\norder by `Full Name`", SqlTextScanner.extractOrderBy(sql, DbServerType.MySql).orderBy());
    }
    /** Rejects a hidden simple sort key on SQL Server and keeps the entire sort inside elsewhere. */
    @Test
    void handlesHiddenKeys() {
        String sql = "select Id from Customer order by Name, Id";
        var error = assertThrows(IllegalStateException.class, () -> SqlTextScanner.extractOrderBy(sql, DbServerType.MsSql));
        assertTrue(error.getMessage().contains("Name"));
        assertUnchanged(sql, DbServerType.Sqlite);
        assertUnchanged("select Name from Customer order by lower(Name)", DbServerType.Oracle);
        assertEquals("\norder by lower(Name)", SqlTextScanner.extractOrderBy(
                "select Name from Customer order by lower(Name)", DbServerType.MsSql).orderBy());
    }

    //  ● Protected regions
    /** Asserts that the original statement retains its full semantics. */
    private static void assertUnchanged(String sql, DbServerType type) {
        var result = SqlTextScanner.extractOrderBy(sql, type);
        assertEquals(sql, result.sql());
        assertEquals("", result.orderBy());
    }
    /** Ignores ordering in literals, comments, array indices, subqueries and window functions. */
    @Test
    void ignoresNestedOrdering() {
        assertUnchanged("select row_number() over(order by Id), 'order by Id' from "
                + "(select Id from T order by Id) Q /* order by Id */", DbServerType.Sqlite);
        assertUnchanged("select $$order by Name$$, arr[1], :order from T -- order by Id", DbServerType.PostgreSql);
        assertUnchanged("select `order by` from T # order by Id", DbServerType.MySql);
        String sql = "select T.Id from T /* nested /* order by Id */ comment */ order -- order by Name\n by T.Id";
        assertEquals("\norder -- order by Name\n by Id", SqlTextScanner.extractOrderBy(sql, DbServerType.MsSql).orderBy());
    }
    /** Explicit paging depends on the inner order. */
    @Test
    void leavesExplicitLimitsInside() {
        assertUnchanged("select distinct top (3) Id from T order by Id", DbServerType.MsSql);
        assertUnchanged("select Id from T order by Id offset 2 rows fetch next 1 rows only", DbServerType.MsSql);
        assertUnchanged("select Id from T order by Id limit 4", DbServerType.MySql);
        assertUnchanged("select Id from T order by Id offset 1", DbServerType.PostgreSql);
        assertUnchanged("select Id from T order by Id fetch first 5 rows only", DbServerType.Oracle);
        assertUnchanged("select first 3 Id from T order by Id", DbServerType.Firebird);
        assertUnchanged("select skip 3 Id from T order by Id", DbServerType.Firebird);
        assertUnchanged("select Id from T order by Id rows 2", DbServerType.Firebird);
    }
}
