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

/** Exercises dialect limits without requiring a running server. */
class SqlRowLimitTest {
    /** Limits the outer SELECT or the complete set expression before hints. */
    @Test
    void sqlServer() {
        var p = new SqlProviderMsSql();
        assertEquals("WITH Q AS (SELECT TOP 1 x FROM t) SELECT DISTINCT TOP (3) x FROM Q",
                p.applyRowLimit("WITH Q AS (SELECT TOP 1 x FROM t) SELECT DISTINCT x FROM Q", 3));
        assertEquals("SELECT TOP (3) * FROM (select 1 union select 2) AS TripousList;",
                p.applyRowLimit("select 1 union select 2;", 3));
        assertEquals("select 1 union select 2 order by 1 OFFSET 0 ROWS FETCH NEXT 3 ROWS ONLY option(recompile)",
                p.applyRowLimit("select 1 union select 2 order by 1 option(recompile)", 3));
        assertThrows(IllegalStateException.class, () -> p.applyRowLimit("select all /* x */ top 3 x from t", 1));
    }
    /** Keeps locking clauses, quoted text and comments intact. */
    @Test
    void limitDialects() {
        var mysql = new SqlProviderMySql();
        assertEquals("select * from t LIMIT 2 for update; # lock",
                mysql.applyRowLimit("select * from t for update; # lock", 2));
        assertThrows(IllegalStateException.class, () -> mysql.applyRowLimit("select 1 /*! limit 5 */", 2));
        var pg = new SqlProviderPostgreSql();
        String sql = "select $$limit$$, :limit, (select 1 limit 1), array[1,2]";
        assertEquals(sql + " LIMIT 2; -- end", pg.applyRowLimit(sql + "; -- end", 2));
        assertThrows(IllegalStateException.class, () -> pg.applyRowLimit("select 1 fetch first row only", 2));
        assertEquals("select $$;$$ -- ;\n", SqlTextScanner.prepareForAppend("select $$;$$; -- ;", pg.serverType()));
    }
    /** Oracle requires an unterminated statement while Firebird retains its terminator. */
    @Test
    void fetchDialects() {
        var oracle = new SqlProviderOracle();
        var firebird = new SqlProviderFirebird();
        assertEquals("select x from t FETCH FIRST 2 ROWS ONLY -- end", oracle.applyRowLimit("select x from t; -- end", 2));
        assertEquals("select x from t FETCH FIRST 2 ROWS ONLY;", firebird.applyRowLimit("select x from t;", 2));
        assertThrows(IllegalStateException.class, () -> oracle.applyRowLimit("select x from t for update", 2));
        assertThrows(IllegalStateException.class, () -> firebird.applyRowLimit("select first 1 x from t", 2));
    }
}
