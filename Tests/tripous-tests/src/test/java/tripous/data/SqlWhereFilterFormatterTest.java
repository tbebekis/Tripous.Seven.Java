/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.sql.SQLException;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;
import static tripous.data.SqlWhereFilterFormatter.*;

/** Verifies generated SQL and parameter binding for list queries. */
class SqlWhereFilterFormatterTest {
    //  ● Conditions
    /** Groups nullable Boolean predicates under negation and binds only the numeric equality. */
    @Test
    void distinguishesLogicalAndNumericEquality() {
        var filters = new SqlFilterDefs();
        filters.add("Enabled", null, DataFieldType.Boolean).setValue(0);
        filters.add("Other", null, DataFieldType.Boolean, BoolOp.AndNot).setValue(-1);
        filters.add("Number", null, DataFieldType.Integer).setValue(2);
        var params = new SqlParams();
        assertEquals("(Enabled is null or Enabled = 0) and not (Other is not null and Other <> 0)"
                + " and (Number = :Filter1)", formatParameterized(filters, params, ""));
        assertEquals(List.of(new SqlParam("Filter1", 2)), params.items());
    }
    /** Skips names in either source and keeps all values out of the SQL text. */
    @Test
    void avoidsExistingNames() {
        var filters = new SqlFilterDefs();
        filters.add("Name").setConditionOp(ConditionOp.Contains).setValue("O'Brien");
        filters.add("Amount", null, DataFieldType.Decimal, BoolOp.And, ConditionOp.Between)
                .setValue(BigDecimal.TEN).setValue2(BigDecimal.valueOf(20));
        var params = new SqlParams().add("FILTER2", "existing");
        assertEquals("(Name like :Filter3) and (Amount between :Filter4 and :Filter5)",
                formatParameterized(filters, params, "select :filter1, ':Filter3' -- :Filter4"));
        assertEquals(List.of("existing", "%O'Brien%", BigDecimal.TEN, BigDecimal.valueOf(20)),
                params.items().stream().map(SqlParam::value).toList());
    }
    /** Comparison syntax and connectors preserve SQL precedence and first-position negation. */
    @Test
    void formatsComparisons() {
        var filters = new SqlFilterDefs();
        var params = new SqlParams();
        assertEquals("", formatParameterized(filters, params, null));
        filters.add("A").setBoolOp(BoolOp.AndNot).setValue(1);
        filters.add("B").setConditionOp(ConditionOp.NotEqual).setValue(2);
        filters.add("C").setBoolOp(BoolOp.Or).setConditionOp(ConditionOp.Greater).setValue(3);
        filters.add("D").setBoolOp(BoolOp.OrNot).setConditionOp(ConditionOp.GreaterOrEqual).setValue(4);
        filters.add("E").setBoolOp(BoolOp.AndNot).setConditionOp(ConditionOp.Less).setValue(5);
        filters.add("F").setConditionOp(ConditionOp.LessOrEqual).setValue(6);
        String expected = "not (A = :Filter1) and (B <> :Filter2) or (C > :Filter3) or not (D >= :Filter4)"
                + " and not (E < :Filter5) and (F <= :Filter6)";
        assertEquals(expected, formatParameterized(filters, params, null));
        filters.get(0).setBoolOp(BoolOp.OrNot);
        assertEquals(expected, formatParameterized(filters, new SqlParams(), null));
    }
    /** Like retains user wildcards while prefix and suffix searches supply their own. */
    @Test
    void formatsPatterns() {
        var filters = new SqlFilterDefs();
        filters.add("A").setConditionOp(ConditionOp.Like).setValue("a_%");
        filters.add("B").setConditionOp(ConditionOp.StartsWith).setValue("b");
        filters.add("C").setConditionOp(ConditionOp.EndsWith).setValue("c");
        var params = new SqlParams();
        assertEquals("(A like :Filter1) and (B like :Filter2) and (C like :Filter3)",
                formatParameterized(filters, params, null));
        assertEquals(List.of("a_%", "b%", "%c"), params.items().stream().map(SqlParam::value).toList());
    }
    /** In expands arrays and iterables while Null consumes no parameter. */
    @Test
    void formatsInAndNull() {
        for (Object values : List.of(new int[]{1, 2}, new Integer[]{1, 2}, List.of(1, 2))) {
            var filters = new SqlFilterDefs();
            filters.add("Id").setConditionOp(ConditionOp.In).setValue(values);
            filters.add("Name").setBoolOp(BoolOp.Or).setConditionOp(ConditionOp.Null);
            var params = new SqlParams();
            assertEquals("(Id in (:Filter1, :Filter2)) or (Name is null)", formatParameterized(filters, params, null));
            assertEquals(List.of(1, 2), params.items().stream().map(SqlParam::value).toList());
        }
    }
    /** Later failures leave caller bindings intact and permit retry without gaps. */
    @Test
    void publishesOnlyOnSuccess() {
        var params = new SqlParams().add("Original", 3);
        var filters = new SqlFilterDefs();
        filters.add("Id").setValue(7);
        var other = filters.add("Other").setConditionOp(ConditionOp.In);
        assertThrows(IllegalStateException.class, () -> formatParameterized(filters, params, null));
        other.setValue(List.of());
        assertThrows(IllegalStateException.class, () -> formatParameterized(filters, params, null));
        other.setValue(List.of(8));
        assertThrows(IllegalStateException.class, () -> applyFilters(
                "select Id, Other from T order by Hidden", filters, params, DbServerType.MsSql));
        assertEquals(List.of(new SqlParam("Original", 3)), params.items());
        assertEquals("(Id = :Filter1) and (Other in (:Filter2))", formatParameterized(filters, params, null));
    }

    //  ● Query composition
    /** Empty filters preserve the statement exactly, including its terminator. */
    @Test
    void leavesUnfilteredSqlAlone() {
        String sql = "select Id from T order by Hidden; -- end";
        assertEquals(sql, applyFilters(sql, new SqlFilterDefs(), new SqlParams(), DbServerType.MsSql));
    }
    /** Provider rules distinguish literals and comments from occupied parameter names. */
    @Test
    void usesProviderForParameterScan() {
        var filters = new SqlFilterDefs();
        filters.add("Id").setValue(4);
        var pg = new SqlParams();
        applyFilters("select :Filter2 as Id, $$:Filter1$$ as TextValue", filters, pg, DbServerType.PostgreSql);
        assertEquals("Filter1", pg.get(0).name());
        var mysql = new SqlParams();
        applyFilters("select :Filter1 as Id # :Filter2", filters, mysql, DbServerType.MySql);
        assertEquals("Filter2", mysql.get(0).name());
        assertEquals("(Id = :Filter3)", formatParameterized(filters, new SqlParams(), "select :Filter1 # :Filter2"));
    }

    //  ● Database execution
    /** Exercises joined projections, nested ordering and window evaluation before filtering. */
    @Test
    void filtersJoinedRowsInSqlite() throws SQLException {
        var info = new DbConnectionInfo();
        info.setConnectionString("Database=:memory:");
        var store = new SqlStore(info);
        String sql = """
                select C.Id, C.Name as Customer, N.Name as Country, C.Active,
                       row_number() over (order by C.Name) as PositionNumber
                from (select 1 Id, 'Bob' Name, 0 Active union all select 2, 'Alice', 1
                      union all select 3, 'Zoe', 0 order by Id desc) C
                join (select 'Greece' Name) N on 1=1
                where 'order by' = 'order by'
                order -- ignore order by Id
                by C.Name desc, N.Name, C.Id; -- end""";
        var filters = new SqlFilterDefs();
        filters.add("Active").setValue(0);
        filters.add("Nation", "Country").setValue("Greece");
        var params = new SqlParams();
        String filtered = applyFilters(sql, filters, params, DbServerType.Sqlite);
        assertTrue(filtered.contains("by Customer desc, Country, Id"));
        try (var tbl = store.select(filtered, params)) {
            assertEquals(2, tbl.rows().size());
            assertEquals("Zoe", tbl.rows().get(0).get("Customer"));
            assertEquals(2L, tbl.rows().get(1).get("PositionNumber"));
        }
        try (var tbl = store.select(store.applyRowLimit(filtered, 1), params)) {
            assertEquals(1, tbl.rows().size());
            assertEquals("Zoe", tbl.rows().getFirst().get("Customer"));
        }
    }
    /** The inner LIMIT selects rows before filtering, including with a trailing line comment. */
    @Test
    void preservesInnerLimitInSqlite() throws SQLException {
        var info = new DbConnectionInfo();
        info.setConnectionString("Database=:memory:");
        var store = new SqlStore(info);
        var filters = new SqlFilterDefs();
        filters.add("Active").setValue(0);
        String sql = "select Id, Active from (select 1 Id, 0 Active union all select 2, 1) T order by Id desc limit 1; -- end";
        var params = new SqlParams();
        try (var tbl = store.select(applyFilters(sql, filters, params, DbServerType.Sqlite), params)) {
            assertTrue(tbl.rows().isEmpty());
        }
    }
    /** Runs a read-only filtered projection against an existing SQL Server catalog. */
    @Test
    void sortsProjectedAliasesInSqlServer() throws SQLException {
        String source = System.getenv("TRIPOUS_TEST_MSSQL_CONNECTION_STRING");
        assumeTrue(source != null && !source.isBlank(), "No SQL Server connection configured.");
        var info = new DbConnectionInfo();
        info.setDbServerType(DbServerType.MsSql);
        info.setConnectionString(source);
        var store = new SqlStore(info);
        var filters = new SqlFilterDefs();
        filters.add("Active").setValue(1);
        String sql = "select C.Id, C.Name as [Customer Name], C.Active "
                + "from (values (1,'Alice',1),(2,'Zoe',1),(3,'Bob',0)) C(Id,Name,Active) order by C.Name desc";
        var params = new SqlParams();
        String filtered = applyFilters(sql, filters, params, DbServerType.MsSql);
        try (var tbl = store.select(store.applyRowLimit(filtered, 1), params)) {
            assertEquals(1, tbl.rows().size());
            assertEquals("Zoe", tbl.rows().getFirst().get("Customer Name"));
        }
        assertThrows(IllegalStateException.class, () -> applyFilters(
                "select Id, Active from T order by Name", filters, new SqlParams(), DbServerType.MsSql));
    }
}
