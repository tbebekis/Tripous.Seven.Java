/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import tripous.AppUser;
import tripous.Json;
import tripous.TypeStore;
import tripous.UserContext;
import tripous.UserLevel;

import java.nio.file.Path;
import java.sql.SQLException;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/** Checks independent SELECT execution, registration and ownership of query results. */
public class SelectViewTest {
    private final String suffix = UUID.randomUUID().toString().replace("-", "").substring(0, 12).toUpperCase(Locale.ROOT);
    private final String name = "Orders" + suffix;
    private final String table = "TPV" + suffix;
    private final DbConnectionInfo info = new DbConnectionInfo();

    /** Demonstrates application control of the result while retaining the source for lifetime checks. */
    public static class CustomSelectView extends SelectView {
        private DataTable tblSource;
        private DataTable tblReplacement;
        private boolean fail;

        //  ● Construction
        /** Allows creation through TypeStore. */
        public CustomSelectView() {
        }

        //  ● Preparation
        /** Exercises replacement, null return and failure after a successful query. */
        @Override
        protected DataTable prepareResult(DataTable tblSource) {
            this.tblSource = tblSource;
            if (fail) {
                throw new IllegalArgumentException("Preparation failed.");
            }
            return tblReplacement;
        }
    }

    //  ● Fixture
    /** Registers a temporary database or the configured external test connection. */
    private SqlStore connect(DbServerType type, Path directory) {
        info.setName("View" + suffix);
        info.setDbServerType(type);
        if (type == DbServerType.Sqlite) {
            info.setConnectionString("Database=" + directory.resolve("view.db"));
        } else {
            String key = "TRIPOUS_TEST_" + type.name().toUpperCase(Locale.ROOT) + "_MODULE_CONNECTION_STRING";
            String source = System.getenv(key);
            assumeTrue(source != null && !source.isBlank(), key + " is not configured.");
            info.setConnectionString(source);
        }
        Db.connections().add(info);
        return new SqlStore(info);
    }
    /** Removes only registrations created by this test. */
    @AfterEach
    void cleanup() {
        var definition = DataRegistry.selectViews().find(name);
        if (definition != null) {
            DataRegistry.selectViews().remove(definition);
        }
        if (info.name() != null && !info.name().isBlank()) {
            Db.connections().remove(info.name());
            DbSchemas.remove(info.name());
        }
    }
    /** Creates an input value independently of the server definition. */
    private static JsonSelectFilter input(String name, Object value) {
        var filter = new JsonSelectFilter();
        filter.setName(name);
        filter.setValue(value);
        return filter;
    }
    /** Collects inputs in client order. */
    private static JsonSelectFilters filters(JsonSelectFilter... values) {
        var result = new JsonSelectFilters();
        result.addAll(List.of(values));
        return result;
    }
    /** Checks numeric results independently of the JDBC column type. */
    private void checkRows(DataTable tbl, Integer... expected) {
        try (tbl) {
            assertEquals(name, tbl.name());
            assertFalse(tbl.isClosed());
            assertEquals(List.of(expected), tbl.rows().stream()
                    .map(row -> ((Number) row.get("OrderId")).intValue()).toList());
        }
    }

    //  ● Definitions
    /** Validates access before construction and preserves filters when updating a registration. */
    @Test
    void registersAndCreates() {
        var definition = new SelectViewDef();
        definition.setName(name);
        definition.setSecurityLevel(UserLevel.Guest);
        assertThrows(SecurityException.class, definition::create);
        assertThrows(IllegalStateException.class, definition::checkDescriptor);
        assertThrows(IllegalStateException.class, new SelectView()::execute);
        assertThrows(IllegalArgumentException.class, () -> DataRegistry.addOrUpdateSelectView(name));
        TypeStore.register(CustomSelectView.class);
        var view = DataRegistry.addOrUpdateSelectView(name, "select 1", "Orders", CustomSelectView.class.getName(),
                "Primary", EnumSet.of(UserLevel.Guest, UserLevel.User));
        var filter = view.select().addFilter("Amount");
        String lower = name.toLowerCase(Locale.ROOT);
        assertSame(view, DataRegistry.addOrUpdateSelectView(lower, "select 2"));
        assertSame(filter, view.select().filterDefs().get("amount"));
        assertEquals(name, view.select().name());
        assertEquals("Primary", view.connectionName());
        assertThrows(IllegalArgumentException.class, () -> DataRegistry.addOrUpdateSelectView(name, " "));
        assertEquals("select 2", view.select().sqlText());
        assertThrows(IllegalStateException.class, () -> DataRegistry.addSelectView(lower, "select 3"));
        assertThrows(SecurityException.class, () -> DataRegistry.createSelectView(name));
        var admin = AppUser.builder().userLevel(EnumSet.of(UserLevel.Admin)).build();
        var result = DataRegistry.createSelectView(lower, new UserContext(admin));
        assertInstanceOf(CustomSelectView.class, result);
        assertSame(view, result.definition());
        assertTrue(view.canAccess(AppUser.builder().userLevel(EnumSet.of(UserLevel.God)).build()));
        for (var copy : List.of(view.clone(), Json.deserialize(Json.serialize(view), SelectViewDef.class))) {
            assertNotSame(view.select(), copy.select());
            assertEquals(view.securityLevel(), copy.securityLevel());
            assertEquals("Amount", copy.select().filterDefs().get("amount").name());
        }
        view.setSecurityLevel(UserLevel.None);
        assertSame(view, DataRegistry.createSelectView(name).definition());
    }
    /** Closes the source on failure or replacement and leaves the returned table open. */
    @Test
    void preparesResults(@TempDir Path directory) throws SQLException {
        connect(DbServerType.Sqlite, directory);
        TypeStore.register(CustomSelectView.class);
        var definition = DataRegistry.addSelectView(name, "select 1", null, CustomSelectView.class.getName(), info.name());
        var view = (CustomSelectView) definition.create();
        assertThrows(IllegalStateException.class, view::execute);
        assertTrue(view.tblSource.isClosed());
        view.fail = true;
        assertThrows(IllegalArgumentException.class, view::execute);
        assertTrue(view.tblSource.isClosed());
        view.fail = false;
        view.tblReplacement = new DataTable();
        try (var tbl = view.execute()) {
            assertSame(view.tblReplacement, tbl);
            assertEquals(name, tbl.name());
            assertFalse(tbl.isClosed());
            assertTrue(view.tblSource.isClosed());
        }
    }

    //  ● Filters
    /** Checks exact numeric conversion, Boolean flags and validation before execution. */
    @Test
    void checksInputs(@TempDir Path directory) throws SQLException {
        connect(DbServerType.Sqlite, directory);
        var definition = DataRegistry.addSelectView(name,
                "select 1 as OrderId, 9007199254740993 as BigId, 1 as ActiveFlag, cast(12.5 as numeric) as Price").setConnectionName(info.name());
        var select = definition.select();
        select.addFilter("BigId", null, DataFieldType.Int64);
        select.addFilter("ActiveFlag", null, DataFieldType.Boolean);
        select.addFilter("Price", null, DataFieldType.Decimal);
        var view = definition.create();
        checkRows(view.execute(Map.of("BigId", "9007199254740993", "ActiveFlag", "true", "Price", "12.5")), 1);
        checkRows(view.execute(Map.of("BigId", "9007199254740992")));
        checkRows(view.execute(Map.of("Price", " ")), 1);
        assertThrows(ArithmeticException.class, () -> view.execute(Map.of("BigId", "9223372036854775808")));
        assertThrows(NoSuchElementException.class, () -> view.execute(Map.of("unknown", "1")));
        assertThrows(IllegalArgumentException.class, () -> view.execute(Map.of("Price", "1", "PRICE", "2")));
        var value = input("Price", 10);
        value.setSelectName("Another");
        assertThrows(IllegalArgumentException.class, () -> view.executeFiltered(filters(value)));
        value.setSelectName(name);
        value.setConditionOp("In");
        assertThrows(IllegalArgumentException.class, () -> view.executeFiltered(filters(value)));
        value.setConditionOp("Between");
        assertThrows(IllegalStateException.class, () -> view.executeFiltered(filters(value)));
        value.setValue2("13");
        value.setBoolOp("AndNot");
        assertThrows(IllegalArgumentException.class, () -> view.executeFiltered(filters(value)));
        value.setBoolOp("1");
        checkRows(view.executeFiltered(filters(value)), 1);
        select.setUseFilters(false);
        checkRows(view.execute(Map.of("unknown", "1")), 1);
    }
    /** Date conversion strips the time only for dates and the general list limit does not apply. */
    @Test
    void filtersDatesWithoutListLimit(@TempDir Path directory) throws SQLException {
        connect(DbServerType.Sqlite, directory);
        String sql = "select 1 as OrderId, '2026-12-22' as DayKey, '2026-12-22T13:14:15' as Stamp"
                + " union all select 2, '2026-12-22', '2026-12-22T13:14:16' order by OrderId";
        var definition = DataRegistry.addSelectView(name, sql).setConnectionName(info.name());
        definition.select().addFilter("DayKey", null, DataFieldType.Date);
        definition.select().addFilter("Stamp", null, DataFieldType.DateTime);
        var view = definition.create();
        int limit = Db.settings().defaultRowLimit();
        try {
            Db.settings().setDefaultRowLimit(1);
            checkRows(view.execute(Map.of("DayKey", "2026-12-22T13:14:15")), 1, 2);
            checkRows(view.execute(Map.of("Stamp", "2026-12-22 13:14:16")), 2);
        } finally {
            Db.settings().setDefaultRowLimit(limit);
        }
    }
    /** Distinguishes an omitted filter from a false filter over nullable integer flags. */
    @ParameterizedTest
    @EnumSource(DbServerType.class)
    void filtersIntegerBooleans(DbServerType type, @TempDir Path directory) throws SQLException {
        var store = connect(type, directory);
        store.createTable("create table " + table + " (Id integer primary key, ActiveFlag integer)");
        try {
            int id = 0;
            for (String value : List.of("null", "0", "1", "2", "-1")) {
                store.execSql("insert into " + table + " values (" + ++id + ", " + value + ")");
            }
            String sql = "select Id as OrderId, ActiveFlag from " + table + " order by Id";
            var definition = DataRegistry.addSelectView(name, sql).setConnectionName(info.name());
            definition.select().addFilter("Flag", "ActiveFlag", DataFieldType.Boolean);
            definition.select().addFilter("Number", "ActiveFlag", DataFieldType.Integer);
            var view = definition.create();
            checkRows(view.execute(), 1, 2, 3, 4, 5);
            checkRows(view.executeFiltered(filters(input("Flag", null))), 1, 2, 3, 4, 5);
            for (var flag : List.of(1, 2, -1, true, Long.MIN_VALUE)) {
                checkRows(view.executeFiltered(filters(input("Flag", flag))), 3, 4, 5);
            }
            checkRows(view.execute(Map.of("Flag", "0")), 1, 2);
            checkRows(view.executeFiltered(filters(input("Flag", false))), 1, 2);
            checkRows(view.execute(Map.of("Number", "2")), 4);
        } finally {
            store.execSql("drop table " + table + (type == DbServerType.Oracle ? " purge" : ""));
        }
    }
    /** Checks projected aliases, declared conditions and sorting inside and outside a row limit. */
    @ParameterizedTest
    @EnumSource(DbServerType.class)
    void executesView(DbServerType type, @TempDir Path directory) throws SQLException {
        var store = connect(type, directory);
        store.createTable("create table " + table + " (Id integer primary key, Caption @NVARCHAR(40))");
        try {
            store.execSql("insert into " + table + " values (1, 'Alpha')");
            store.execSql("insert into " + table + " values (2, null)");
            store.execSql("insert into " + table + " values (3, 'Gamma')");
            String sql = "select Id as OrderId, Caption from " + table + " order by Id desc";
            var definition = DataRegistry.addSelectView(name, sql).setConnectionName(info.name());
            var select = definition.select();
            select.addFilter("Keys", "OrderId", DataFieldType.Integer).setConditionOp(ConditionOp.In);
            select.addFilter("Missing", "Caption").setConditionOp(ConditionOp.Null).setBoolOp(BoolOp.Or);
            select.addFilter("Text", "Caption");
            select.addFilter("Number", "OrderId", DataFieldType.Integer);
            var view = DataRegistry.createSelectView(name);
            checkRows(view.execute(), 3, 2, 1);
            checkRows(view.execute(Map.of("text", "Alpha")), 1);
            checkRows(view.execute(Map.of("Text", "Alpha' or '1'='1")));
            var keys = input("KEYS", new int[]{1, 3});
            checkRows(view.executeFiltered(filters(keys)), 3, 1);
            var missing = input("Missing", null);
            var packet = Json.serialize(filters(missing, keys));
            checkRows(view.executeFiltered(Json.deserialize(packet, JsonSelectFilters.class)), 3, 2, 1);
            missing.setBoolOp("And");
            checkRows(view.executeFiltered(filters(missing, keys)));
            assertNull(select.filterDefs().get("Keys").value());
            assertEquals(BoolOp.Or, select.filterDefs().get("Missing").boolOp());
            assertThrows(IllegalArgumentException.class, () -> view.execute(Map.of("Keys", "1,3")));
            select.setSqlText(store.applyRowLimit(sql, 2));
            checkRows(view.execute(Map.of("Number", "1")));
            checkRows(view.execute(Map.of("Number", "2")), 2);
        } finally {
            store.execSql("drop table " + table);
        }
    }
}
