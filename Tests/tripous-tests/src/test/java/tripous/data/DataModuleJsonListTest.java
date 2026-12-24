/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.math.BigDecimal;
import java.nio.file.Path;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.NoSuchElementException;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/** Executes registered JSON list queries and validates client filters against server declarations. */
class DataModuleJsonListTest {
    private final DbConnectionInfo info = new DbConnectionInfo();
    private final ModuleDef definition = new ModuleDef();
    private final int previousLimit = Db.settings().defaultRowLimit();

    //  ● Fixtures
    /** Defines the item table independently of the projected list. */
    @BeforeEach
    void prepare(@TempDir Path directory) {
        info.setName("JsonList" + UUID.randomUUID());
        info.setConnectionString("Database=" + directory.resolve("list.db"));
        definition.setName("Customers");
        definition.setConnectionName(info.name());
        definition.table().setName("Customer");
        definition.table().addStringId();
        definition.table().addString("Name", 24);
        Db.settings().setDefaultRowLimit(1);
    }
    /** Restores the application limit and removes only local registrations. */
    @AfterEach
    void restore() {
        Db.settings().setDefaultRowLimit(previousLimit);
        Db.connections().remove(info.name());
        DbSchemas.remove(info.name());
    }
    /** Registers an ordered SELECT with aliases and typed filters. */
    private SelectDef declare(String name) {
        var select = definition.selectList().add("ByName", "select C.Id, C.Name as Customer, C.IsActive, C.Amount from "
                + name + " C order by C.Name; -- list");
        select.addFilter("Search", "Customer", DataFieldType.String, BoolOp.Or, ConditionOp.Contains, "Customer name");
        select.addFilter("Active", "IsActive", DataFieldType.Boolean);
        select.addFilter("Amount", "Amount", DataFieldType.Integer);
        select.displayLabels().put("Customer", "Customer name");
        select.setColumnType("Customer", DataColumnType.Memo);
        return select;
    }
    /** Creates three rows with distinct alphabetical and key order. */
    private void populate(SqlStore store, String name) throws SQLException {
        store.execSql("insert into " + name + " values ('a', 'Alice', 0, 5)");
        store.execSql("insert into " + name + " values ('b', 'Zoe', -1, 20)");
        store.execSql("insert into " + name + " values ('c', 'Bob', 2, 10)");
    }
    /** Registers the local SQLite table. */
    private void seed() throws SQLException {
        Db.connections().add(info);
        var store = new SqlStore(info);
        store.execSql("create table Customer (Id text primary key, Name text, IsActive integer, Amount integer)");
        populate(store, "Customer");
    }
    /** Creates a client operand without specifying a SQL column or logical type. */
    private static JsonSelectFilter filter(String name, String condition, Object value) {
        var filter = new JsonSelectFilter();
        filter.setName(name);
        filter.setConditionOp(condition);
        filter.setValue(value);
        return filter;
    }
    /** Simulates the filter array received from a JSON client. */
    private static JsonSelectFilters filters(JsonSelectFilter... items) {
        return JsonSelectFilters.from(List.of(items));
    }
    /** Reads the projected name from a result constrained to a single row. */
    private static Object customer(JsonSelectListResult result) {
        assertEquals(1, result.table().rows().size());
        return result.table().rows().getFirst().data()[1];
    }

    //  ● Filter validation
    /** Uses declared names, types and defaults without mutating shared descriptors. */
    @Test
    void resolvesDeclaredFilters() {
        var select = declare("Customer");
        var source = select.filterDefs().get("Search");
        source.setValue("Unchanged");
        var first = filter("search", null, "oe");
        first.setSelectName("BYNAME");
        first.setValue2("Ignored");
        var second = filter("SEARCH", "startsWith", "B");
        second.setBoolOp("or");
        try (var module = new DataModule()) {
            var active = module.createSelectFilters(select, filters(first, second));
            assertEquals(2, active.size());
            var copy = active.getFirst();
            assertNotSame(source, copy);
            assertEquals("Search", copy.name());
            assertEquals("Customer", copy.fieldName());
            assertEquals("Customer name", copy.titleKey());
            assertEquals(DataFieldType.String, copy.filterDataType());
            assertEquals(BoolOp.And, copy.boolOp());
            assertEquals(ConditionOp.Contains, copy.conditionOp());
            assertEquals("oe", copy.value());
            assertNull(copy.value2());
            assertEquals(BoolOp.Or, active.getLast().boolOp());
            assertEquals(ConditionOp.StartsWith, active.getLast().conditionOp());
            assertEquals("Unchanged", source.value());
            assertEquals(BoolOp.Or, source.boolOp());
            var numeric = filter("Search", "8", "a");
            numeric.setBoolOp("2");
            assertEquals(BoolOp.Or, module.createSelectFilter(select, numeric).boolOp());
            assertTrue(module.createSelectFilters(select, null).isEmpty());
            assertTrue(module.createSelectFilters(select, filters(filter("Search", null, null),
                    filter("Amount", "Between", 5))).isEmpty());
        }
    }
    /** Checks the full operator matrix and rejects unregistered fields and mismatched queries. */
    @Test
    void rejectsUnsupportedFilters() {
        var select = declare("Customer");
        try (var module = new DataModule()) {
            for (var type : DataFieldType.values()) {
                var expected = switch (type) {
                    case Boolean -> EnumSet.of(ConditionOp.Equal);
                    case String -> EnumSet.of(ConditionOp.Equal, ConditionOp.StartsWith, ConditionOp.EndsWith, ConditionOp.Contains);
                    case Integer, Int64, Double, Decimal, Decimal_, Date, DateTime ->
                            EnumSet.of(ConditionOp.Equal, ConditionOp.GreaterOrEqual, ConditionOp.LessOrEqual, ConditionOp.Between);
                    default -> EnumSet.noneOf(ConditionOp.class);
                };
                assertEquals(expected, module.getFilterConditionOps(type));
            }
            assertThrows(IllegalArgumentException.class, () -> module.createSelectFilter(select, null));
            var other = filter("Search", null, "Joe");
            other.setSelectName("Elsewhere");
            for (var bad : List.of(other, filter(" ", null, 2), filter("Customer", null, "x"),
                    filter("Active", "Between", true), filter("Amount", "Contains", 2),
                    filter("Search", "Greater", null), filter("Search", "unknown", "x"))) {
                assertThrows(IllegalArgumentException.class, () -> module.createSelectFilter(select, bad));
            }
            for (var op : List.of("None", "AndNot", "OrNot", "bad", "4")) {
                var bad = filter("Search", null, "Bob");
                bad.setBoolOp(op);
                assertThrows(IllegalArgumentException.class, () -> module.createSelectFilter(select, bad));
            }
            assertThrows(IllegalStateException.class, () -> module.buildListSelectSql(new SelectDef(), null));
        }
    }
    /** Converts operands with invariant numeric precision and ISO dates. */
    @Test
    void convertsTypedValues() {
        try (var module = new DataModule()) {
            assertEquals(42, module.convertSelectFilterValue("42", DataFieldType.Integer));
            assertEquals(9007199254740993L, module.convertSelectFilterValue("9007199254740993", DataFieldType.Int64));
            var amount = new BigDecimal("123456789012345.6789012345");
            assertEquals(amount, module.convertSelectFilterValue(amount.toString(), DataFieldType.Decimal));
            assertEquals(amount, module.convertSelectFilterValue(amount, DataFieldType.Decimal_));
            assertEquals(1.25, module.convertSelectFilterValue("1.25", DataFieldType.Double));
            assertEquals(LocalDate.of(2026, 12, 22), module.convertSelectFilterValue("2026-12-22", DataFieldType.Date));
            assertEquals(LocalDateTime.of(2026, 12, 22, 10, 30),
                    module.convertSelectFilterValue("2026-12-22T10:30:00", DataFieldType.DateTime));
            for (var value : List.of(true, "True", -1, "2", 1L << 32)) {
                assertEquals(1, module.convertSelectFilterValue(value, DataFieldType.Boolean));
            }
            for (var value : List.of(false, "FALSE", "0")) {
                assertEquals(0, module.convertSelectFilterValue(value, DataFieldType.Boolean));
            }
            assertThrows(ArithmeticException.class, () -> module.convertSelectFilterValue(1.5, DataFieldType.Integer));
            assertThrows(ArithmeticException.class, () -> module.convertSelectFilterValue(2147483648L, DataFieldType.Integer));
            assertThrows(ArithmeticException.class, () -> module.convertSelectFilterValue("9223372036854775808", DataFieldType.Int64));
            assertThrows(IllegalArgumentException.class, () -> module.convertSelectFilterValue("x", DataFieldType.Blob));
        }
    }

    //  ● Local queries
    /** Rejects invalid requests before executing SQL and resets the preceding operation result. */
    @Test
    void validatesBeforeLoading() throws SQLException {
        seed();
        declare("Customer");
        definition.selectList().add("NoFilters", "select Name from Customer");
        definition.selectList().add("Limited", "select Name from Customer limit 2").addFilter("Name");
        try (var module = definition.create()) {
            module.jsonSelectList("ByName");
            assertEquals(TableSetResultStatus.Success, module.lastTableSetResult().status());
            assertThrows(NoSuchElementException.class, () -> module.jsonSelectList("Missing"));
            assertNull(module.lastTableSetResult());
            var search = filters(filter("Name", "Contains", "oe"));
            assertThrows(IllegalArgumentException.class, () -> module.jsonSelectList("NoFilters", search));
            assertThrows(IllegalStateException.class, () -> module.jsonSelectList("Limited", search));
            assertEquals("Alice", module.listTable().rows().getFirst().get("Customer"));
        }
    }
    /** Only server declarations may extend ordinary text filters to include ranges. */
    @Test
    void restrictsStringRanges() throws SQLException {
        seed();
        var select = declare("Customer");
        select.addFilter("Range", "Customer", DataFieldType.String, BoolOp.And, ConditionOp.Between);
        try (var module = definition.create()) {
            var range = filter("Range", "Between", "B");
            range.setValue2("D");
            assertEquals("Bob", customer(module.jsonSelectList(null, filters(range))));
            range.setConditionOp(null);
            assertEquals("Bob", customer(module.jsonSelectList(null, filters(range))));
            range.setValue2(null);
            assertEquals("Alice", customer(module.jsonSelectList(null, filters(range))));
            var forbidden = filter("Search", "Between", "B");
            forbidden.setValue2("D");
            assertThrows(IllegalArgumentException.class, () -> module.jsonSelectList(null, filters(forbidden)));
        }
    }
    /** Application hooks can replace the SQL with bound values or customize Boolean input. */
    @Test
    void honorsOverrides() throws SQLException {
        seed();
        declare("Customer");
        definition.selectList().add("Custom", "select Id, Name as Customer, IsActive, Amount from Customer");
        try (var module = new DataModule() {
            private int direct;

            //  ● Overrides
            /** Counts the unmodified query path. */
            @Override
            public int listSelect(SelectDef select) throws SQLException {
                direct++;
                return super.listSelect(select);
            }
            /** Supplies a custom parameterized query. */
            @Override
            protected FilteredSql buildListSelectSql(SelectDef select, JsonSelectFilters filters) {
                if (select.name().equals("Custom")) {
                    return new FilteredSql(select.sqlText() + " where Name=:Name", new SqlParams().add("Name", "Zoe"));
                }
                return super.buildListSelectSql(select, filters);
            }
            /** Accepts a named flag in addition to the standard Boolean forms. */
            @Override
            protected int convertSelectFilterBoolean(Object value) {
                return "yes".equals(value) ? 1 : super.convertSelectFilterBoolean(value);
            }
        }) {
            module.initialize(definition);
            assertEquals("Alice", customer(module.jsonSelectList(" ")));
            assertEquals("Zoe", customer(module.jsonSelectList("custom")));
            assertEquals("Bob", customer(module.jsonSelectList("ByName", filters(filter("Active", null, "yes")))));
            assertEquals(1, module.direct);
        }
    }
    /** Provides the declared presentation type for a SQLite expression with no values. */
    @Test
    void describesEmptyExpressions() throws SQLException {
        seed();
        definition.selectList().add("Empty", "select upper(Name) as Caption from Customer where 1=0")
                .setColumnType("Caption", DataColumnType.Text);
        try (var module = definition.create()) {
            var packet = module.jsonSelectList(null).table();
            assertTrue(packet.rows().isEmpty());
            assertEquals(DataFieldType.String.value(), packet.columns().getFirst().dataType());
        }
    }

    //  ● Provider integration
    /** Exercises parameter binding, projection, ordering and the final row limit on a private table. */
    @ParameterizedTest
    @EnumSource(DbServerType.class)
    void selectsFilteredList(DbServerType type) throws SQLException {
        if (type != DbServerType.Sqlite) {
            String key = "TRIPOUS_TEST_" + type.name().toUpperCase(Locale.ROOT) + "_MODULE_CONNECTION_STRING";
            String source = System.getenv(key);
            assumeTrue(source != null && !source.isBlank(), key + " is not configured.");
            info.setDbServerType(type);
            info.setConnectionString(source);
        }
        Db.connections().add(info);
        var store = new SqlStore(info);
        String name = "TPF" + UUID.randomUUID().toString().replace("-", "").substring(0, 12).toUpperCase(Locale.ROOT);
        String text = type == DbServerType.Oracle ? "varchar2(24 char)" : "varchar(24)";
        definition.table().setName(name);
        declare(name);
        store.execSql("create table " + name + "(Id " + text + " primary key, Name " + text + ", IsActive integer, Amount integer)");
        try {
            populate(store, name);
            try (var module = definition.create()) {
                var initial = module.jsonSelectList(null);
                assertEquals("ByName", initial.selectedName());
                assertEquals("Alice", customer(initial));
                var projected = initial.table().columns().get(1);
                assertEquals("Customer name", projected.title());
                assertEquals(DataColumnType.Memo.value(), projected.columnType());
                var active = filter("Active", null, true);
                var amount = filter("Amount", "Between", 10);
                amount.setValue2("20");
                var selected = module.jsonSelectList("byname", filters(active, amount));
                assertEquals("ByName", selected.selectedName());
                assertEquals("Bob", customer(selected));
                amount.setValue(11);
                assertEquals("Zoe", customer(module.jsonSelectList("ByName", filters(active, amount))));
                var second = filter("Search", "Equal", "Bob");
                second.setBoolOp("Or");
                assertEquals("Bob", customer(module.jsonSelectList(null, filters(filter("Search", null, "oe"), second))));
                assertTrue(module.jsonSelectList(null, filters(filter("Search", "Equal", "O'Reilly"))).table().rows().isEmpty());
                assertEquals("Alice", customer(module.jsonSelectList(null, filters(filter("Amount", "Between", 1)))));
                assertNull(module.moduleDef().selectList().getFirst().filterDefs().get("Amount").value());
                assertEquals(TableSetResultStatus.Success, module.lastTableSetResult().status());
            }
        } finally {
            store.execSql("drop table " + name);
        }
    }
}
