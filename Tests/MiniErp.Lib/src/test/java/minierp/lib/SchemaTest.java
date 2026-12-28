/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package minierp.lib;

import java.nio.file.Path;
import java.sql.SQLException;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import tripous.TypeStore;
import tripous.data.*;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises fresh installation, preserved data and provider-specific upgrade statements. */
class SchemaTest {
    @TempDir Path directory;

    //  ● Fixture
    /** Builds a separate database for each installation. */
    private DbConnectionInfo connection() {
        var info = new DbConnectionInfo();
        info.setName("ERP" + UUID.randomUUID().toString().substring(0, 8));
        info.setDbServerType(DbServerType.Sqlite);
        info.setConnectionString("Database=" + directory.resolve("erp.db"));
        return info;
    }
    /** Inserts distinct defaults, a competing link and two ineligible alternatives. */
    private static void populate(SqlStore store) throws SQLException {
        store.execSql("insert into Country (Id, Code, Iso2, Name) values ('gr', 'GR', 'GR', 'Greece')");
        for (String unit : List.of("base", "pack", "case", "inactive", "zero")) {
            store.execSql("insert into UnitOfMeasure (Id, Code, Name) values ('%1$s', '%1$s', '%1$s')".formatted(unit));
        }
        for (String product : List.of("first", "second")) {
            store.execSql("""
                    insert into Product (Id, Code, Name, ProductTypeId, PrimaryUnitOfMeasureId)
                    values ('%1$s', '%1$s', '%1$s', 1, 'base')
                    """.formatted(product));
        }
        String insert = """
                insert into ProductUnitOfMeasure (Id, ProductId, UnitId, Ratio, IsSalesDefault, IsPurchaseDefault, IsActive)
                values
                """;
        store.execSql(insert + "('a', 'first', 'inactive', 1, 1, 1, 0)");
        store.execSql(insert + "('b', 'first', 'zero', 0, 1, 1, 1)");
        store.execSql(insert + "('e', 'first', 'base', 1, 1, 1, 1)");
        store.execSql(insert + "('c', 'first', 'pack', 6, 2, 0, 1)");
        store.execSql(insert + "('d', 'first', 'case', 12, 0, -1, 2)");
    }
    /** Checks the original records and independent sales and purchase defaults. */
    private static void checkUpgrade(SqlStore store) throws SQLException {
        assertEquals("Greece", store.stringResult("select Name from Country where Code = 'GR'"));
        assertEquals("pack", store.stringResult("select SalesUnitOfMeasureId from Product where Id = 'first'"));
        assertEquals("case", store.stringResult("select PurchaseUnitOfMeasureId from Product where Id = 'first'"));
        assertEquals(1, store.integerResult("""
                select count(*) from Product where Id = 'second'
                and SalesUnitOfMeasureId is null and PurchaseUnitOfMeasureId is null
                """, -1));
        assertEquals(5, store.integerResult("select count(*) from ProductUnitOfMeasure", -1));
    }
    /** Runs the same assertions for a clean installation and an existing version one. */
    static void install(DbConnectionInfo info, boolean upgrade) throws SQLException {
        String name = info.name();
        Db.connections().add(info);
        try {
            var store = new SqlStore(info);
            SystemSchema.register(name).execute();
            if (upgrade) {
                var original = Schemas.findOrAdd(Registry.SchemaDomain, name);
                new SchemaVersion1().register(original);
                original.execute();
                assertFalse(store.tableExists("Trade"));
                assertFalse(store.tableExists("AppUserSession"));
                populate(store);
            }
            var schema = Registry.registerSchemas(name);
            schema.execute();
            Registry.registerSchemas(name).execute();
            assertEquals(2, schema.versions().size());
            assertEquals(2, new DbIni(info).readInteger("Database.Version." + name + ".MiniErp", -1));
            assertEquals(64, schema.find(1).tables().size());
            assertEquals(23, schema.find(2).tables().size());
            assertTrue(store.tableExists("TradeLine"));
            assertTrue(store.tableExists("DataProtectionKey"));
            assertTrue(store.tableExists("AppUserSession"));
            assertEquals(18, store.integerResult("select count(*) from DocumentType", -1));
            assertEquals(46, store.integerResult("select count(*) from " + DbConfig.sysNumberSeriesTableName(), -1));
            assertEquals(1, store.integerResult("""
                    select count(*) from DocumentType D join %s S on S.Id = D.NumberSeriesId
                    where D.Code = 'SAL-ORD' and S.Code = 'SalesOrder'
                    """.formatted(DbConfig.sysNumberSeriesTableName()), -1));
            try (var tbl = store.select("select * from ProductUnitOfMeasure where 1 = 0")) {
                assertNotNull(tbl.findColumn("Ratio"));
                assertNull(tbl.findColumn("IsSalesDefault"));
                assertNull(tbl.findColumn("IsPurchaseDefault"));
            }
            if (upgrade)
                checkUpgrade(store);
        } finally {
            Db.connections().remove(name);
            DbSchemas.remove(name);
            Schemas.list().removeIf(schema -> name.equals(schema.connectionName()));
        }
    }

    //  ● Installation
    /** Installs both versions and the three session indexes once. */
    @Test
    void freshDatabase() throws SQLException {
        var info = connection();
        install(info, false);
        var store = new SqlStore(info);
        for (var type : List.of(AddressType.class, ProductAttributeType.class, ProductType.class,
                ProjectStatus.class, TaxJurisdictionType.class, WarehouseType.class)) {
            assertSame(type, TypeStore.find(type.getName()));
            assertSame(type, TypeStore.find(type.getSimpleName().toLowerCase(Locale.ROOT)));
        }
        for (String field : List.of("AppUserId", "ExpiresAt", "RevokedAt")) {
            assertEquals(field, store.stringResult("select name from pragma_index_info('IX_AppUserSession_" + field + "')"));
        }
        assertEquals(0, store.integerResult("select count(*) from pragma_foreign_key_check", -1));
    }
    /** Upgrades a populated database without replacing existing rows. */
    @Test
    void upgradeDatabase() throws SQLException {
        install(connection(), true);
    }
    /** Reads and writes both portable identifiers without provider-specific quoting. */
    @Test
    void portableColumnNames() throws SQLException {
        var info = connection();
        install(info, false);
        var store = new SqlStore(info);
        store.execSql("insert into AssetCategory (Id, Name) values ('cat', 'Hardware')");
        store.execSql("insert into AssetLocation (Id, Name) values ('loc', 'Office')");
        store.execSql("""
                insert into FixedAsset (Id, Code, Name, AssetCategoryId, AssetLocationId)
                values ('asset', 'PC', 'Computer', 'cat', 'loc')
                """);
        store.execSql("""
                insert into AssetMaintenance (Id, FixedAssetId, MaintenanceDate, Description)
                values ('service', 'asset', '2026-12-28', 'Inspection')
                """);
        store.execSql("insert into TaxRate (Id, Code, Name, TaxPercent) values ('rate', 'VAT', 'Standard', 24)");
        assertEquals(1, store.integerResult("select count(*) from AssetMaintenance where MaintenanceDate = '2026-12-28'", -1));
        assertEquals(24, store.integerResult("select TaxPercent from TaxRate where Id = 'rate'", -1));
        try (var tbl = store.select("select * from AssetMaintenance")) {
            assertNull(tbl.findColumn("Date"));
        }
        try (var tbl = store.select("select * from TaxRate")) {
            assertNull(tbl.findColumn("Percent"));
        }
    }
    /** Checks identifier folding and SQL Server default constraints for every dialect. */
    @ParameterizedTest
    @EnumSource(DbServerType.class)
    void migrationSql(DbServerType type) {
        var schema = new Schema();
        var provider = SqlProviders.getSqlProvider(type);
        new SchemaVersion1(provider).register(schema);
        var tables = schema.find(1).tables();
        assertTrue(tables.stream().anyMatch(tbl -> tbl.name().equals("AssetMaintenance")
                && tbl.sqlText().contains("MaintenanceDate ")));
        assertTrue(tables.stream().anyMatch(tbl -> tbl.name().equals("TaxRate")
                && tbl.sqlText().contains("TaxPercent @DECIMAL_(9,4) @NOT_NULL")));
        new SchemaVersion2(provider).register(schema);
        var sql = new java.util.ArrayList<>(schema.find(2).statements());
        assertEquals(type == DbServerType.Firebird ? 2 : 0, sql.size());
        sql.addAll(schema.find(2).statementsAfter());
        String field = "SalesUnitOfMeasureId";
        String stored = switch (type) {
            case Oracle, Firebird -> field.toUpperCase(Locale.ROOT);
            case PostgreSql -> field.toLowerCase(Locale.ROOT);
            default -> field;
        };
        assertTrue(sql.stream().anyMatch(text -> text.contains(provider.quoteName(stored))));
        assertEquals(type == DbServerType.MsSql ? 2 : 0,
                sql.stream().filter(text -> text.contains("sys.default_constraints")).count());
    }
}
