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
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.io.TempDir;
import tripous.UserContext;
import tripous.data.*;

/** Provides a populated, isolated SQLite database for version-one module tests. */
abstract class RegistryVersion1Fixture {
    private final DbConnectionInfo info = new DbConnectionInfo();
    UserContext context;

    //  ● Fixture
    /** Registers descriptors against a populated private SQLite database. */
    @BeforeEach
    void prepare(@TempDir Path directory) throws SQLException {
        info.setName("V1" + UUID.randomUUID().toString().substring(0, 8));
        info.setDbServerType(DbServerType.Sqlite);
        info.setConnectionString("Database=" + directory.resolve("version1.db"));
        SchemaTest.install(info, false);
        var user = new AppUserAccounts(info).createFirstAdministrator("tester", "First User", UUID.randomUUID() + "Aa1!");
        context = new UserContext(user);
        SampleData.load(info, user.id());
        Db.connections().add(info);
        registerDescriptors();
        DataRegistry.locators().updateReferences();
        DataRegistry.modules().forEach(module -> module.setConnectionName(info.name()));
        DataRegistry.modules().updateReferences();
    }
    /** Registers the descriptors needed by this fixture before resolving references. */
    void registerDescriptors() {
        registerVersion(new RegistryVersion1());
    }
    /** Runs the descriptor hooks in application order. */
    void registerVersion(RegistryVersion version) {
        version.registerCodeProviders();
        version.registerLookups();
        version.registerLookupSources();
        version.registerLocators();
        version.registerModules();
    }
    /** Removes the registrations made by this fixture. */
    @AfterEach
    void release() {
        DataRegistry.modules().clear();
        DataRegistry.locators().clear();
        DataRegistry.lookups().clear();
        DataRegistry.codeProviders().clear();
        Db.connections().remove(info.name());
    }

    /** Returns the store for this test's named connection. */
    SqlStore store() {
        return new SqlStore(info);
    }
}
