/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package passwordmanager.data;

import java.util.List;

import tripous.TypeStore;
import tripous.data.DataRegistry;
import tripous.data.DbConfig;
import tripous.data.Schema;
import tripous.data.SchemaVersionDef;
import tripous.data.Schemas;
import tripous.desktop.fx.DesktopRegistry;

/** Registers the application's schema and desktop descriptors in version order. */
public final class Registry {
    private static final List<SchemaVersionDef> schemas = List.of(new SchemaVersion1());
    private static final List<RegistryVersion> versions = List.of(new RegistryVersion1());

    //  ● Construction
    /** Prevents instantiation. */
    private Registry() {
    }

    //  ● Registration
    /** Registers the application schema for execution after the system schema. */
    public static Schema registerSchemas() {
        var schema = Schemas.findOrAdd(Registry.class.getPackageName(), DbConfig.defaultConnectionName());
        for (var version : schemas) {
            version.register(schema);
        }
        return schema;
    }
    /** Resolves references after registering all descriptors. */
    public static void registerDescriptors() {
        TypeStore.register(CredentialDataModule.class);
        for (var version : versions) {
            version.registerLookupSources();
            version.registerLocators();
            version.registerModules();
            version.registerForms();
            version.registerConfigProperties();
        }
        DataRegistry.modules().updateReferences();
        DesktopRegistry.forms().updateReferences();
    }
}
