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
import java.util.UUID;
import java.util.stream.Collectors;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tripous.TypeStore;
import tripous.data.*;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises both descriptor versions with real number series and sample lookup data. */
class RegistryLookupTest {
    private final RegistryVersion first = new RegistryVersion1();
    private final RegistryVersion second = new RegistryVersion2();

    //  ● Fixture
    /** Releases definitions created by this test. */
    @AfterEach
    void clearRegistry() {
        DataRegistry.codeProviders().clear();
        DataRegistry.lookups().clear();
    }
    /** Installs the application schema in an isolated database. */
    private static DbConnectionInfo install(Path directory) throws SQLException {
        var info = new DbConnectionInfo();
        info.setName("Lookup" + UUID.randomUUID().toString().substring(0, 8));
        info.setDbServerType(DbServerType.Sqlite);
        info.setConnectionString("Database=" + directory.resolve("lookup.db"));
        SchemaTest.install(info, false);
        return info;
    }

    //  ● Number series
    /** Matches every schema series and preserves provider instances on repeated registration. */
    @Test
    void codeProviders(@TempDir Path directory) throws SQLException {
        var store = new SqlStore(install(directory));
        var providers = DataRegistry.codeProviders();
        first.registerCodeProviders();
        assertEquals(List.of("FixedAsset", "SalesPerson", "CashAccount", "Product", "Company", "Warehouse", "Project"),
                providers.stream().map(CodeProviderDef::name).toList());
        second.registerCodeProviders();
        assertEquals(46, providers.size());
        for (int i = 7; i < 45; i += 2) {
            assertEquals("DRAFT-" + providers.get(i + 1).name(), providers.get(i).name());
        }
        assertEquals("Asset", providers.getLast().name());
        try (var tbl = store.select("select Code from " + DbConfig.sysNumberSeriesTableName())) {
            assertEquals(tbl.rows().stream().map(row -> row.get("Code")).collect(Collectors.toSet()),
                    providers.stream().map(CodeProviderDef::name).collect(Collectors.toSet()));
        }
        var original = List.copyOf(providers);
        first.registerCodeProviders();
        second.registerCodeProviders();
        assertEquals(original.size(), providers.size());
        for (var provider : original) {
            assertSame(provider, providers.get(provider.name()));
        }
    }

    //  ● Lookups
    /** Resolves every enum by its registered Java name and checks the special display fields and forms. */
    @Test
    void definitions() throws SQLException {
        var lookups = DataRegistry.lookups();
        first.registerLookups();
        assertEquals(46, lookups.size());
        second.registerLookups();
        second.registerLookupSources();
        assertEquals(62, lookups.size());
        assertEquals(lookups.indexOf(lookups.get("ModuleName")) + 1, lookups.indexOf(lookups.get("AssetStatus")));
        assertEquals("SysLang", lookups.get(DbConfig.sysLangTableName()).form());
        assertEquals("SysNumberSeries", lookups.get(DbConfig.sysNumberSeriesTableName()).form());
        assertEquals("Account", lookups.get("AccountParent").form());
        assertEquals("Code", lookups.get("JournalEntry").displayField());
        assertEquals("UserName", lookups.get(DbConfig.sysAppUserTableName()).displayField());
        assertEquals("DisplayName", lookups.get("AssetProductSupplier").displayField());
        int enums = 0;
        for (var def : lookups) {
            def.checkDescriptor();
            if (def.enumTypeName() != null) {
                enums++;
                var type = TypeStore.get(def.enumTypeName());
                assertEquals(type.getSimpleName(), def.name());
                var items = def.create().getList();
                var constants = type.getEnumConstants();
                assertEquals(constants.length, items.size());
                for (int i = 0; i < items.size(); i++) {
                    assertEquals(i, items.get(i).value());
                    assertEquals(((Enum<?>) constants[i]).name(), items.get(i).displayText());
                }
            }
        }
        assertEquals(15, enums);
    }
    /** Loads all sources and distinguishes posting accounts from the unrestricted parent list. */
    @Test
    void sampleChoices(@TempDir Path directory) throws SQLException {
        var info = install(directory);
        var user = new AppUserAccounts(info).createFirstAdministrator("tester", "First User", UUID.randomUUID() + "Aa1!");
        SampleData.load(info, user.id());
        var store = new SqlStore(info);
        Db.connections().add(info);
        try {
            first.registerLookups();
            second.registerLookups();
            second.registerLookupSources();
            var lookups = DataRegistry.lookups();
            for (var def : lookups) {
                def.setConnectionName(info.name());
                var items = def.create().getList();
                if (def.name().equals("ModuleName")) {
                    assertTrue(items.isEmpty());
                } else if (!def.name().equals("JournalEntry")) {
                    assertFalse(items.isEmpty(), def.name());
                }
            }
            assertEquals("tester", lookups.get(DbConfig.sysAppUserTableName()).create().findItem(user.id()).displayText());
            assertEquals(46, lookups.get(DbConfig.sysNumberSeriesTableName()).create().getList().size());
            assertEquals(19, lookups.get("DocumentType").create().getList().size());
            var accounts = lookups.get("Account").create();
            var parents = lookups.get("AccountParent").create();
            assertTrue(accounts.getList().size() < parents.getList().size());
            Object id = accounts.getList().getFirst().value();
            var params = new SqlParams().add("Id", id);
            store.execSql("update Account set IsActive=-1, IsPosting=2 where Id=:Id", params);
            accounts.reload();
            assertNotNull(accounts.findItem(id));
            store.execSql("update Account set IsActive=0 where Id=:Id", params);
            accounts.reload();
            parents.reload();
            assertNull(accounts.findItem(id));
            assertNotNull(parents.findItem(id));
        } finally {
            Db.connections().remove(info.name());
        }
    }
}
