/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises source positions, protected text and server-specific quoting. */
class SqlParamScannerTest {
    //  ● Scanner
    /** Repeated references retain their source positions, including the prefix. */
    @Test
    void preservesPositionsAndNames() {
        assertEquals(List.of(new SqlParamRef("Value", 4), new SqlParamRef("Value", 18),
                        new SqlParamRef("_Other2", 33)),
                SqlParamScanner.scan("A = :Value OR B = :Value AND C = :_Other2", ':'));
        assertEquals(List.of("Name", "_ok"), SqlParamScanner.scan("@Name :Other @@system @2bad @_ok", '@')
                .stream().map(SqlParamRef::name).toList());
        assertTrue(SqlParamScanner.scan("SELECT 1 /* :hidden", ':').isEmpty());
    }
    /** Each dialect protects quoted text, identifiers and comments. */
    @Test
    void skipsProtectedRegions() {
        for (var type : DbServerType.values()) {
            String sql = "':no'' :no' \"id:no\" -- :no\n /* :no */ col::text = :Ναι";
            sql += switch (type) {
                case PostgreSql -> " array[:Value]::int[], $tag$:no$tag$, $$:no$$, E'it\\'s :no', /* /* */ :no */";
                case MySql -> " `id:no` 'it\\'s :no' # :no\n 1--:Value";
                case MsSql -> " [id:no] /* /* */ :no */ :Value";
                case Sqlite, Oracle, Firebird -> " [id:no] `id:no` :Value";
            };
            assertEquals(List.of("Ναι", "Value"), SqlParamScanner.scan(sql, ':', type)
                    .stream().map(SqlParamRef::name).toList(), type.name());
        }
    }
    /** JDBC positional markers are invalid in Tripous commands except escaped operators. */
    @Test
    void distinguishesPostgreSqlOperators() {
        assertThrows(IllegalArgumentException.class,
                () -> SqlParamScanner.scan("select :x, ?", ':', DbServerType.Sqlite, true));
        assertEquals(1, SqlParamScanner.scan("data ?? :key /* ? */", ':', DbServerType.PostgreSql, true).size());
    }
}
