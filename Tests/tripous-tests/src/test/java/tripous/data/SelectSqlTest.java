/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

import org.junit.jupiter.api.Test;
import tripous.BaseDef;
import tripous.Json;

import java.sql.SQLException;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/** Verifies SELECT composition, descriptor copying and the shared JSON format. */
class SelectSqlTest {
    //  ● Composition
    /** The detail key restriction belongs before an existing ORDER BY. */
    @Test
    void insertsDetailConditionBeforeOrdering() {
        var sql = new SelectSql("select Id, CustomerId from Orders order by Id");
        sql.setWhere("Orders.CustomerId in (:Id1, :Id2)");
        assertEquals(String.join(System.lineSeparator(), "select Id, CustomerId", "from Orders",
                "where Orders.CustomerId in (:Id1, :Id2)", "order by Id"), sql.text());
    }
    /** Optional clauses keep their SQL order even if assigned in another order. */
    @Test
    void composesAndReplacesClauses() {
        var sql = new SelectSql();
        sql.setOrderBy(" Kind ");
        sql.setWhereUser(" Active = 1 ");
        sql.setSelect(" Kind, count(*) ");
        sql.setFrom(" Item ");
        sql.setHaving(" count(*) > 1 ");
        sql.setGroupBy(" Kind ");
        sql.setWhere(null);
        assertEquals(String.join(System.lineSeparator(), "select Kind, count(*)", "from Item", "where Active = 1",
                "group by Kind", "having count(*) > 1", "order by Kind"), sql.getSqlText());
        var parsed = new SelectSql(sql.text());
        assertEquals(sql.text(), parsed.text());
        sql.setText("select Id from Customer");
        assertEquals("", sql.whereUser());
        assertEquals("", sql.groupBy());
        assertEquals("", sql.having());
        assertEquals("", sql.orderBy());
        sql.setWhereUser("CountryId = :CountryId");
        String before = sql.text();
        assertThrows(IllegalArgumentException.class, () -> sql.parse("select Id from Customer where ("));
        assertEquals(before, sql.text());
        sql.parse(null);
        assertEquals("", sql.text());
    }
    /** Each disjunction stays grouped, including when a line comment ends the original condition. */
    @Test
    void preservesOrPrecedenceInSqlite() throws SQLException {
        var sql = new SelectSql("select count(*) from (select 1 as X union all select 2 union all select 3) T "
                + "where X = 1 or X = 2");
        sql.setWhereUser("X = :Id or X = 3");
        assertEquals("(X = 1 or X = 2) AND (X = :Id or X = 3)", new SelectSql(sql.text()).where());
        var info = new DbConnectionInfo();
        info.setConnectionString("Database=:memory:");
        var store = new SqlStore(info);
        var params = new SqlParams().add("Id", 2);
        assertEquals(1, store.integerResult(sql.text(), -1, params));
        sql.setWhere("X = 1 or X = 2 -- original");
        sql.setWhereUser("X = :Id or X = 3 -- extra");
        assertEquals(1, store.integerResult(sql.text(), -1, params));
    }

    //  ● Descriptor operations
    /** Validation is explicit and clearing leaves identification unchanged. */
    @Test
    void requiresNameSelectAndFrom() {
        var sql = new SelectSql();
        assertEquals("SelectSql", sql.name());
        assertThrows(IllegalStateException.class, sql::checkDescriptor);
        sql.setSelect("1");
        assertEquals("select 1", sql.text());
        assertThrows(IllegalStateException.class, sql::checkDescriptor);
        sql.setFrom("Item");
        sql.checkDescriptor();
        sql.setName(" ");
        assertThrows(IllegalStateException.class, sql::checkDescriptor);
        sql.setName("Items");
        sql.setTitleKey("ItemList");
        sql.setWhereUser("Id = 1");
        sql.clear();
        assertEquals("", sql.text());
        assertEquals("", sql.from());
        assertEquals("", sql.whereUser());
        assertEquals("Items", sql.name());
        assertEquals("ItemList", sql.titleKey());
    }
    /** Copies retain separate conditions, their own identity metadata and local runtime state. */
    @Test
    void assignAndClonePreserveSeparateConditions() {
        var source = new SelectSql("select Kind from Item where Active = 1 group by Kind having count(*) > 1 order by Kind");
        source.setName("Kinds");
        source.setWhereUser("Country = :Country");
        var target = new SelectSql();
        target.setTag("local");
        target.setTitleKey("Old");
        target.assign(source);
        target.assign(target);
        assertEquals("local", target.tag());
        assertTrue(target.isTitleKeyEmpty());
        assertEquals("Kinds", target.name());
        assertEquals(source.text(), target.text());
        var copy = target.clone();
        assertNull(copy.tag());
        assertEquals(source.text(), copy.text());
        copy.setWhere("Active = 0");
        target.setWhereUser("");
        assertEquals("Country = :Country", copy.whereUser());
        assertEquals("Active = 1", source.where());
        assertEquals("Country = :Country", source.whereUser());
        assertEquals("Active = 1", target.where());
        assertThrows(IllegalArgumentException.class, () -> target.assign(new BaseDef()));
    }

    //  ● JSON
    /** JSON transfers one statement and restores its combined condition as WHERE. */
    @Test
    void serializesOnlyTextAndIdentity() {
        var sql = new SelectSql("select Id from Customer where Active = 1 order by Id");
        sql.setName("Customers");
        sql.setTitleKey("CustomerList");
        sql.setWhereUser("Country = :Country");
        var json = Json.serialize(sql);
        var properties = Json.deserialize(json, Map.class);
        assertEquals(Set.of("Name", "TitleKey", "Text"), properties.keySet());
        assertEquals(sql.text(), properties.get("Text"));
        var restored = Json.deserialize(json, SelectSql.class);
        assertEquals(sql.name(), restored.name());
        assertEquals(sql.titleKey(), restored.titleKey());
        assertEquals(sql.text(), restored.text());
        assertEquals("(Active = 1) AND (Country = :Country)", restored.where());
        assertEquals("", restored.whereUser());
    }
}
