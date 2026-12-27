/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package minicrm.lib;

import java.util.List;

import tripous.data.DataRegistry;
import tripous.TypeStore;
import tripous.data.Schema;
import tripous.data.SchemaVersionDef;
import tripous.data.Schemas;

/** Registers the application's schema and data descriptors in version order. */
public final class Registry {
    public static final String SchemaDomain = "MiniCrm.Data";
    private static final List<SchemaVersionDef> schemas = List.of(new SchemaVersion1(), new SchemaVersion2());
    private static final List<RegistryVersion> versions = List.of(new RegistryVersion1());

    //  ● Construction
    /** Prevents instantiation. */
    private Registry() {
    }

    //  ● Registration
    /** Registers the application schema for execution after the system schema. */
    public static Schema registerSchemas(String connectionName) {
        var schema = Schemas.findOrAdd(SchemaDomain, connectionName);
        for (var version : schemas) {
            version.register(schema);
        }
        return schema;
    }
    /** Resolves references after registering all descriptors. */
    public static void registerDescriptors() {
        TypeStore.register(AppDataModule.class);
        for (var version : versions) {
            version.registerCodeProviders();
            version.registerLookups();
            version.registerLookupSources();
            version.registerLocators();
            version.registerModules();
            version.registerConfigProperties();
        }
        DataRegistry.locators().updateReferences();
        DataRegistry.modules().updateReferences();
    }
}
