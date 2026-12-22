/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import tripous.TripousRuntimeException;

import java.math.BigDecimal;
import java.nio.file.Path;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/** Verifies prepared SELECT metadata independently of table loading. */
class SqlResultColumnTest {
    //  ● SQLite
    /** Preserves duplicate aliases and declared types across empty and populated tables. */
    @Test
    void describesProjection(@TempDir Path folder) throws SQLException {
        var info = new DbConnectionInfo();
        info.setConnectionString("Database=" + folder.resolve("projection.db"));
        var store = new SqlStore(info);
        store.execSql("create table Customer (Id integer, Name varchar(73), Active integer, Notes text)");
        String sql = "select C.Name as DisplayName, C.Id, D.Active as Id, C.Notes, C.Id + 1 as NextId "
                + "from Customer C left join Customer D on D.Id=C.Id where C.Id=:Id or D.Id=:Id";
        var params = new SqlParams().add("Id", 1);
        var columns = store.getSelectSqlSchema(sql, params);
        assertEquals(List.of("DisplayName", "Id", "Id", "Notes", "NextId"),
                columns.stream().map(SqlResultColumn::name).toList());
        assertEquals(new SqlResultColumn("DisplayName", String.class, 73), columns.getFirst());
        assertEquals(Long.class, columns.get(1).dataType());
        assertEquals(Long.class, columns.get(2).dataType());
        assertEquals(new SqlResultColumn("Notes", String.class, 0), columns.get(3));
        assertEquals(Object.class, columns.getLast().dataType());
        assertThrows(UnsupportedOperationException.class, columns::clear);
        store.execSql("insert into Customer values (1, 'Alice', 1, null)");
        assertEquals(columns, store.getSelectSqlSchema(sql, params));
        assertEquals(1, params.count());
    }
    /** The expression raises integer overflow if evaluated. Describing it must succeed. */
    @Test
    void doesNotEvaluateRows() throws SQLException {
        var info = new DbConnectionInfo();
        info.setConnectionString("Database=:memory:");
        var store = new SqlStore(info);
        String sql = "select abs(-9223372036854775808) as OverflowValue";
        assertEquals("OverflowValue", store.getSelectSqlSchema(sql).getFirst().name());
        assertThrows(SQLException.class, () -> store.selectResult(sql));
    }
    /** Prepared SQL capture and failure diagnostics follow the usual store conventions. */
    @Test
    void preservesCommandDiagnostics() throws SQLException {
        var info = new DbConnectionInfo();
        info.setConnectionString("Database=:memory:");
        var store = new SqlStore(info);
        String sql = "select :Id as ItemId";
        var captured = new ArrayList<String>();
        boolean previous = Db.settings().logSqlStatements();
        try {
            Db.settings().setLogSqlStatements(true);
            SqlStore.captureSqlStatements(() -> store.getSelectSqlSchema(sql, new SqlParams().add("Id", 1)), captured::add);
            assertEquals(List.of("select ? as ItemId"), captured);
        } finally {
            Db.settings().setLogSqlStatements(previous);
        }
        var missing = assertThrows(TripousRuntimeException.class, () -> store.getSelectSqlSchema(sql));
        assertEquals(sql, missing.data().get("SQL Statement"));
        String invalid = "select Bad from MissingTable";
        var error = assertThrows(TripousSqlException.class, () -> store.getSelectSqlSchema(invalid));
        assertEquals(invalid, error.data().get("SQL Statement"));
        assertThrows(NullPointerException.class, () -> store.getSelectSqlSchema(sql, null));
    }

    //  ● Server integration
    /** Describes a parameterized join and duplicate labels without creating database objects. */
    @ParameterizedTest
    @EnumSource(value = DbServerType.class, mode = EnumSource.Mode.EXCLUDE, names = "Sqlite")
    void describesServerQuery(DbServerType type) throws SQLException {
        String key = "TRIPOUS_TEST_" + type.name().toUpperCase(Locale.ROOT) + "_CONNECTION_STRING";
        String source = System.getenv(key);
        assumeTrue(source != null && !source.isBlank(), key + " is not configured.");
        var info = new DbConnectionInfo();
        info.setDbServerType(type);
        info.setConnectionString(source);
        var store = new SqlStore(info);
        String from = switch (type) {
            case Oracle -> " from dual";
            case Firebird -> " from rdb$database";
            default -> "";
        };
        String number = switch (type) {
            case Oracle -> "number(9)";
            case MySql -> "signed";
            default -> "integer";
        };
        String text = switch (type) {
            case Oracle -> "varchar2(73 char)";
            case MySql -> "char(73)";
            default -> "varchar(73)";
        };
        String row = "(select cast(1 as " + number + ") as Id, cast('Alice' as " + text + ") as LabelText" + from + ")";
        String sql = "select C.LabelText as DisplayName, C.Id, D.Id, C.Id + 1 as NextId from "
                + row + " C left join " + row + " D on C.Id=D.Id";
        var columns = store.getSelectSqlSchema(sql + " where C.Id=:Id or D.Id=:Id", new SqlParams().add("Id", 2));
        assertEquals(4, columns.size());
        assertEquals(List.of("DISPLAYNAME", "ID", "ID", "NEXTID"),
                columns.stream().map(col -> col.name().toUpperCase(Locale.ROOT)).toList());
        assertEquals(String.class, columns.getFirst().dataType());
        assertEquals(73, columns.getFirst().columnSize());
        assertTrue(DataFieldType.getDataFieldType(columns.get(1).dataType()).isInteger(), columns::toString);
        if (type == DbServerType.Oracle) {
            checkOracleIds(info, sql, columns);
        } else {
            assertEquals(columns.get(1), columns.get(2));
        }
        assertTrue(DataFieldType.getDataFieldType(columns.getLast().dataType()).isNumeric(), columns::toString);
        assertEquals(columns, store.getSelectSqlSchema(sql));
    }
    /** Oracle can lose NUMBER precision on the nullable side of a LEFT JOIN. Check each label by position. */
    private static void checkOracleIds(DbConnectionInfo info, String sql, List<SqlResultColumn> columns)
            throws SQLException {
        try (var connection = info.getSqlProvider().openConnection(info);
             var statement = connection.prepareStatement(sql)) {
            var metadata = statement.getMetaData();
            assertEquals(9, metadata.getPrecision(2));
            for (int i = 2; i <= 3; i++) {
                assertEquals("NUMBER", metadata.getColumnTypeName(i));
                int precision = metadata.getPrecision(i);
                assertTrue(precision == 9 || precision == 0, "Unexpected ID precision: " + precision);
                Class<?> expected = precision == 9 ? Integer.class : BigDecimal.class;
                assertEquals(new SqlResultColumn(metadata.getColumnLabel(i), expected, precision), columns.get(i - 1));
            }
        }
    }
}
