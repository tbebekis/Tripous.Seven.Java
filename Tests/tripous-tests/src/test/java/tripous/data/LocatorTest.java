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
import tripous.TypeStore;

import java.nio.file.Path;
import java.sql.SQLException;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/** Exercises locator registration, custom engines, searches and ownership of results. */
public class LocatorTest {
    private final String suffix = UUID.randomUUID().toString().replace("-", "").substring(0, 12).toUpperCase(Locale.ROOT);
    private final String name = "Products" + suffix;
    private final String table = "TPX" + suffix;
    private final String previous = DbConfig.defaultConnectionName();
    private final DbConnectionInfo info = new DbConnectionInfo();

    /** A custom engine can use application objects without sending them to JDBC. */
    public static class ObjectLocator extends Locator {
        //  ● Construction
        /** Allows creation by TypeStore. */
        public ObjectLocator() {
        }

        //  ● Execution
        /** Provides a preselected list to the caller. */
        @Override
        public LocatorResult execute(LocatorDef definition, LocatorRequest request) {
            var result = new LocatorResult();
            result.setObjectList((List<?>) request.context().params().get("Items"));
            result.setStatus(LocatorResultStatus.MultipleResults);
            return result;
        }
    }

    /** Enforces a business prerequisite before delegating to the standard SQL engine. */
    public static class CompanyLocator extends Locator {
        //  ● Construction
        /** Allows creation by TypeStore. */
        public CompanyLocator() {
        }

        //  ● Execution
        /** Requires a company for this application-specific source. */
        @Override
        public LocatorResult execute(LocatorDef definition, LocatorRequest request) throws SQLException {
            if (request.context().params().get("Company") == null) {
                var result = new LocatorResult();
                result.setStatus(LocatorResultStatus.InvalidRequest);
                result.setMessage("Select a company first.");
                return result;
            }
            return super.execute(definition, request);
        }
    }

    //  ● Fixture
    /** Defines separate search modes and deliberately omits the key from the projection. */
    private LocatorDef register() {
        var definition = DataRegistry.addLocator(name);
        definition.setSource(table).setOrderBy("Id desc").setMinimumSearchLength(2).setMaximumResultCount(3);
        definition.add("Id", DataFieldType.Integer);
        definition.addFields("Code", "Caption");
        definition.addSingleRowSearchFields("Caption", "Id");
        definition.addMultiRowSearchFields("Code", "Caption");
        definition.addResultFields("Caption");
        definition.addListVisibleFields("Caption");
        return definition;
    }
    /** Removes the registrations owned by this test. */
    @AfterEach
    void cleanup() {
        DbConfig.setDefaultConnectionName(previous);
        var definition = DataRegistry.locators().find(name);
        if (definition != null) {
            DataRegistry.locators().remove(definition);
        }
        if (info.name() != null && !info.name().isBlank()) {
            Db.connections().remove(info.name());
        }
    }
    /** Registers an isolated database for SQLite or the selected external provider. */
    private SqlStore connect(DbServerType type, Path directory) {
        info.setName("Locator" + suffix);
        info.setDbServerType(type);
        if (type == DbServerType.Sqlite) {
            info.setConnectionString("Database=" + directory.resolve("locator.db"));
        } else {
            String key = "TRIPOUS_TEST_" + type.name().toUpperCase(Locale.ROOT) + "_MODULE_CONNECTION_STRING";
            String source = System.getenv(key);
            assumeTrue(source != null && !source.isBlank(), key + " is not configured.");
            info.setConnectionString(source);
        }
        Db.connections().add(info);
        return new SqlStore(info);
    }
    /** Confirms row order, table lifetime and consistency of the result helpers. */
    private void checkRows(LocatorRequest request, Integer... keys) throws SQLException {
        MemTable tbl;
        try (var result = Locators.execute(request)) {
            assertEquals(LocatorResultListKind.MemTable, result.listKind());
            tbl = result.table();
            assertEquals(name, tbl.name());
            assertSame(tbl.dataView(), result.view());
            assertEquals(keys.length, result.count());
            assertEquals(keys.length == 1, result.hasSingleResult());
            assertEquals(keys.length > 1, result.hasMultipleResults());
            if (keys.length == 0) {
                assertEquals(LocatorResultStatus.NoResult, result.status());
            }
            assertEquals(2, tbl.columns().size());
            assertTrue(tbl.containsColumn("Caption"));
            assertEquals(List.of(keys), tbl.rows().stream().map(row -> ((Number) row.get(0)).intValue()).toList());
        }
        assertTrue(tbl.isClosed());
    }

    //  ● Resolution
    /** Invalid requests fail before attempting to open a store. */
    @Test
    void checksContextAndFields() throws SQLException {
        var request = new LocatorRequest();
        assertSame(request.context(), request.context());
        assertEquals(LocatorResultStatus.InvalidContext, Locators.execute(request).status());
        request.context().setLocatorName(name);
        assertEquals(LocatorResultStatus.InvalidContext, Locators.execute(request).status());
        var definition = register();
        request.setSearchTerm(" A ");
        assertEquals(LocatorResultStatus.InvalidRequest, Locators.execute(request).status());
        request.setSearchTerm("AB");
        for (String field : List.of("Id", "Code", "unknown")) {
            request.setSearchField(field);
            assertEquals(LocatorResultStatus.InvalidRequest, Locators.execute(request).status());
        }
        definition.addResultFields("Missing");
        assertThrows(IllegalStateException.class, () -> Locators.execute(request));
    }
    /** Custom engines can return lists and report explicit errors without a table. */
    @Test
    void resolvesCustomClass() throws SQLException {
        TypeStore.register(ObjectLocator.class);
        var definition = register().setClassName(ObjectLocator.class.getName());
        var request = new LocatorRequest();
        var values = List.of("Alpha", "Beta");
        request.context().params().put("items", values);
        try (var result = Locators.execute(definition, request)) {
            assertEquals(LocatorResultListKind.ObjectList, result.listKind());
            assertSame(values, result.objectList());
            assertTrue(result.hasMultipleResults());
            assertNull(result.view());
            result.setStatus(LocatorResultStatus.SingleResult);
            assertFalse(result.hasSingleResult());
            result.setStatus(LocatorResultStatus.Error);
            assertTrue(result.hasError());
        }
        definition.setClassName("Unknown" + suffix);
        assertThrows(IllegalStateException.class, () -> Locators.execute(definition, request));
    }
    /** Checks collision handling and SQL Server ordering without requiring a connection. */
    @Test
    void checksSqlConstruction() {
        info.setDbServerType(DbServerType.MsSql);
        info.setName(name);
        info.setConnectionString("Server=localhost;Database=Test");
        var store = new SqlStore(info);
        var engine = new Locator();
        var definition = register().setOrderBy(null);
        definition.setSource("select Id, Caption from Products order by Id desc;");
        String sql = engine.getSql(definition, store, List.of("Caption"), "TripousLocatorValue", false);
        assertTrue(sql.contains("TOP (4)"));
        assertTrue(sql.strip().endsWith("order by Id desc"));
        definition.setSource("select Id, Caption from Products where Id = :tripouslocatorvalue");
        assertThrows(IllegalArgumentException.class, () -> engine.getSql(definition, store, List.of(), "Key", true));
        definition.setSource("WithStock");
        assertTrue(engine.getSql(definition, store, List.of(), "Key", true).contains("FROM WithStock WHERE Id = :Key"));
        definition.setMaximumResultCount(Integer.MAX_VALUE);
        assertThrows(ArithmeticException.class, () -> engine.getSql(definition, store, List.of(), "Key", true));
    }

    //  ● Providers
    /** Checks exact keys, literal patterns, mode selection and result limits. */
    private void checkSearch(LocatorDef definition, LocatorRequest request) throws SQLException {
        request.setSearchTerm("  ");
        checkRows(request, 3, 2, 1);
        definition.setMaximumResultCount(2);
        try (var result = Locators.execute(request)) {
            assertTrue(result.hasTooManyResults());
            assertNull(result.table());
            assertEquals(LocatorResultListKind.None, result.listKind());
            assertEquals(0, result.count());
        }
        request.setSearchTerm("  Alpha ");
        checkRows(request, 2, 1);
        request.setSearchTerm("ZX");
        checkRows(request);
        request.setMultiRow(true);
        checkRows(request, 3);
        request.setSearchField("caption");
        checkRows(request);
        request.setSearchField("CODE");
        checkRows(request, 3);
        request.setSearchField(null);
        definition.setMinimumSearchLength(1);
        for (String text : List.of("!", "%", "_", "[a]", "O'Neil")) {
            request.setSearchTerm(text);
            checkRows(request, 1);
        }
        request.setSearchTerm("' OR '1'='1");
        checkRows(request);
        request.setSearchTerm("x");
        definition.setMinimumSearchLength(3);
        request.setSearchField("unknown");
        request.setKeyValue(2);
        checkRows(request, 2);
        request.setKeyValue(100);
        checkRows(request);
        assertEquals(List.of("Caption"), definition.resultFields());
    }
    /** Exercises binding in derived sources and CTEs with trailing comments. */
    private void checkSources(LocatorDef definition, LocatorRequest request) throws SQLException {
        request.setSearchField(null);
        request.setSearchTerm("Alpha");
        request.setKeyValue(null);
        TypeStore.register(CompanyLocator.class);
        definition.setClassName(CompanyLocator.class.getName());
        try (var result = Locators.execute(request)) {
            assertEquals(LocatorResultStatus.InvalidRequest, result.status());
            assertEquals("Select a company first.", result.message());
        }
        request.context().params().put("Company", 10);
        String query = "select Id, Code, Caption from " + table + " where CompanyId = :Company";
        definition.setSource(query + "; -- trailing comment");
        checkRows(request, 1);
        definition.addParameter("Company", DataFieldType.Integer, "CompanyId");
        var unbound = new LocatorRequest();
        try (var result = new Locator().execute(definition, unbound)) {
            assertEquals(LocatorResultStatus.NoResult, result.status());
        }
        request.context().params().put("Company", "10");
        definition.setSource("select Id, Code, Caption from " + table + " /* :Company */");
        assertThrows(IllegalArgumentException.class, () -> Locators.execute(request));
        definition.setSource(query);
        checkRows(request, 1);
        assertEquals("10", request.context().params().get("Company"));
        definition.setSource("WITH Candidates AS (" + query + ") select * from Candidates; -- end");
        checkRows(request, 1);
        request.context().params().put("company", 20);
        checkRows(request, 2);
        request.setKeyValue(1);
        checkRows(request);
        request.context().params().put("TRIPOUSLOCATORVALUE", 99);
        assertThrows(IllegalArgumentException.class, () -> Locators.execute(request));
        assertEquals(3, request.context().params().size());
        request.context().params().remove("TripousLocatorValue");
        definition.setSource("select Id, Code, Caption from Missing" + suffix + " where CompanyId = :Company");
        assertThrows(TripousSqlException.class, () -> Locators.execute(request));
    }
    /** Runs the engine against a uniquely named table on each configured provider. */
    @ParameterizedTest
    @EnumSource(DbServerType.class)
    void executesLocator(DbServerType type, @TempDir Path directory) throws SQLException {
        var store = connect(type, directory);
        var definition = register();
        var request = new LocatorRequest();
        request.setContext(new LocatorContext(name.toLowerCase(Locale.ROOT)));
        store.createTable("create table " + table + " (Id integer primary key, Code @NVARCHAR(24),"
                + " Caption @NVARCHAR(64), CompanyId integer)");
        try {
            store.execSql("insert into " + table + " values (1, 'AB', 'Alpha !%_ [a] O''Neil', 10)");
            store.execSql("insert into " + table + " values (2, 'AC', 'Alpha a', 20)");
            store.execSql("insert into " + table + " values (3, 'ZX', 'Beta', 10)");
            DbConfig.setDefaultConnectionName(info.name());
            checkRows(request, 3, 2, 1);
            DbConfig.setDefaultConnectionName(previous);
            request.context().params().put("connectionname", info.name());
            if (type == DbServerType.MsSql) {
                definition.setSource("select Id, Code, Caption from " + table + " order by Id").setOrderBy(null);
                checkRows(request, 1, 2, 3);
                definition.setSource(table).setOrderBy("Id desc");
            }
            checkSearch(definition, request);
            checkSources(definition, request);
        } finally {
            store.execSql("drop table " + table + (type == DbServerType.Oracle ? " purge" : ""));
        }
    }
}
