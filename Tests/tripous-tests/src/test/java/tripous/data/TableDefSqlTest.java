/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

import org.junit.jupiter.api.Test;

import java.sql.SQLException;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Verifies generated item statements and their use with working tables. */
class TableDefSqlTest {
    //  ● Fixtures
    /** Defines a customer with a fixed key type independent of application defaults. */
    private static TableDef customer(DataFieldType type) {
        var table = new TableDef();
        table.setName("Customer");
        table.addId("Id", type);
        return table;
    }

    //  ● SQL generation
    /** UI flags allow storage while extra, calculated and server-managed fields have distinct roles. */
    @Test
    void generatesFiveStatementsForNativeFields() {
        var table = customer(DataFieldType.String);
        table.addString("Name").addFlags(FieldFlags.Hidden, FieldFlags.ReadOnlyUI, FieldFlags.ReadOnly);
        table.addInteger("LengthOfName").setExpression("LEN(Name)");
        table.addString("Notes").addFlags(FieldFlags.Extra);
        table.addDateTime("Created").addFlags(FieldFlags.NoInsertUpdate);
        for (var mode : OidMode.values()) {
            var sqls = table.buildSql(mode);
            assertEquals("select Id, Name, Created from Customer", sqls.selectSql());
            assertEquals("select Id, Name, Created from Customer where Id = :Id", sqls.selectRowSql());
            assertEquals("insert into Customer (Id, Name) values (:Id, :Name)", sqls.insertRowSql());
            assertEquals("update Customer set Name = :Name where Id = :Id", sqls.updateRowSql());
            assertEquals("delete from Customer where Id = :Id", sqls.deleteRowSql());
            assertEquals("", sqls.deleteSql());
            assertEquals("", sqls.selectByMasterIdSql());
        }
    }
    /** Both integer key sizes respect the provider mode and the declared key spelling. */
    @Test
    void usesIntegerKeyStrategy() {
        for (var type : List.of(DataFieldType.Integer, DataFieldType.Int64)) {
            var table = new TableDef();
            table.setName("Customer");
            table.addId("CustomerId", type);
            table.addString("Name");
            table.setKeyField("customerid");
            assertThrows(IllegalStateException.class, () -> table.buildSql(OidMode.None));
            var sqls = table.buildSql(OidMode.Generator);
            assertEquals("insert into Customer (CustomerId, Name) values (:CustomerId, :Name)", sqls.insertRowSql());
            assertEquals("update Customer set Name = :Name where CustomerId = :CustomerId", sqls.updateRowSql());
            assertEquals("insert into Customer (Name) values (:Name)", table.buildSql(OidMode.AutoInc).insertRowSql());
        }
    }
    /** Empty write lists yield empty statements and descriptor validation still applies. */
    @Test
    void omitsEmptyWritesAndChecksDescriptor() {
        var table = customer(DataFieldType.Integer);
        var sqls = table.buildSql(OidMode.AutoInc);
        assertEquals("", sqls.insertRowSql());
        assertEquals("", sqls.updateRowSql());
        table.setKeyField("Missing");
        assertThrows(IllegalStateException.class, () -> table.buildSql(OidMode.AutoInc));
    }
    /** A local snapshot replaces its source and suppresses an otherwise redundant join. */
    @Test
    void writesSnapshotWithoutProjectingItsSource() {
        var table = customer(DataFieldType.Integer);
        table.addInteger("CountryId");
        table.addString("CountryName").setSnapshotOf("c.name");
        var join = table.addJoin("CountryId", "Country", "C");
        join.addIntegerId();
        join.addString("Name");
        var sqls = table.buildSql(OidMode.AutoInc);
        assertEquals("select Id, CountryId, CountryName from Customer where Customer.Id = :Id", sqls.selectRowSql());
        assertEquals("insert into Customer (CountryId, CountryName) values (:CountryId, :CountryName)", sqls.insertRowSql());
        assertEquals("update Customer set CountryId = :CountryId, CountryName = :CountryName where Id = :Id",
                sqls.updateRowSql());
    }
    /** Parent joins precede their children even when only a descendant projects a column. */
    @Test
    void keepsNecessaryAncestorsAndRepeatedTableAliases() {
        var table = customer(DataFieldType.Integer);
        table.addInteger("CountryId");
        table.addInteger("OtherId");
        table.addInteger("RegionCode").setSnapshotOf("C.RegionId");
        var country = table.addJoin("CountryId", "Country", "C");
        country.addInteger("RegionId");
        country.addJoin("RegionId", "Region").addString("Name").setAlias("RegionName");
        table.addJoin("OtherId", "Country", "Other").addString("Name");
        var sqls = table.buildSql(OidMode.AutoInc);
        assertEquals("select Customer.Id, Customer.CountryId, Customer.OtherId, Customer.RegionCode, "
                + "Region.Name as RegionName, Other.Name as Other__Name from Customer "
                + "left join Country C on C.Id = Customer.CountryId "
                + "left join Region on Region.Id = C.RegionId "
                + "left join Country Other on Other.Id = Customer.OtherId where Customer.Id = :Id", sqls.selectRowSql());
        try (var tbl = table.createDescriptorTable()) {
            assertEquals(List.of("Id", "CountryId", "OtherId", "RegionCode", "RegionName", "Other__Name"),
                    tbl.columns().stream().map(DataColumn::name).toList());
        }
    }

    //  ● SQLite
    /** Runs all five statements in one transaction and calculates a local result from the joined name. */
    @Test
    void executesGeneratedStatementsWithJoinAndExpression() throws SQLException {
        var info = new DbConnectionInfo();
        info.setConnectionString("Database=:memory:");
        var store = new SqlStore(info);
        var table = customer(DataFieldType.Integer);
        table.addString("Name");
        table.addInteger("CountryId");
        table.addInteger("CountryLength").setExpression("LEN(C__Name)");
        table.addJoin("CountryId", "Country", "C").addString("Name");
        try (var tbl = table.createDescriptorTable()) {
            var sqls = tbl.sqls();
            sqls.assignFrom(table.buildSql(store.oidMode()));
            store.execSql(context -> {
                store.execSql(context, "create table Country (Id integer primary key, Name text)");
                store.execSql(context, "insert into Country values (7, 'Greece')");
                store.execSql(context, "create table Customer (Id integer primary key, Name text, CountryId integer)");
                var added = tbl.addNewRow();
                added.set("Name", "Dana");
                added.set("CountryId", 7);
                assertEquals(-1, added.get("Id"));
                assertEquals(1, store.execSql(context, sqls.insertRowSql(), added));
                assertEquals(1, store.selectTo(context, tbl, sqls.selectSql()));
                var row = tbl.rows().getFirst();
                assertEquals(1, row.get("Id"));
                assertEquals("Greece", row.get("C__Name"));
                assertEquals(6, row.get("CountryLength"));
                row.set("Name", "Jo");
                row.set("CountryId", 99);
                assertEquals(1, store.execSql(context, sqls.updateRowSql(), row));
                assertEquals(1, store.selectTo(context, tbl, sqls.selectRowSql(), row));
                var updated = tbl.rows().getFirst();
                assertEquals("Jo", updated.get("Name"));
                assertNull(updated.get("C__Name"));
                assertNull(updated.get("CountryLength"));
                assertEquals(1, store.execSql(context, sqls.deleteRowSql(), updated));
                assertEquals(0, store.selectTo(context, tbl, sqls.selectSql()));
            });
        }
    }
}
