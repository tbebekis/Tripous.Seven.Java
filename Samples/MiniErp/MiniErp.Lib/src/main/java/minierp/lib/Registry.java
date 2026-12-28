/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package minierp.lib;

import java.util.List;

import tripous.TypeStore;
import tripous.data.DataModuleStructureFactBoxProvider;
import tripous.data.DataRegistry;
import tripous.data.Db;
import tripous.data.ItemFactBoxDef;
import tripous.data.Schema;
import tripous.data.Schemas;
import tripous.data.SystemDefs;

/** Registers the schema and data descriptors shared by Mini ERP hosts. */
public final class Registry {
    public static final String SchemaDomain = "MiniErp";
    private static final List<RegistryVersion> versions = List.of(new RegistryVersion1(), new RegistryVersion2());

    //  ● Types
    /** Makes the library enums available by name to descriptor lookups. */
    private static void registerEnumTypes() {
        TypeStore.register(AddressType.class);
        TypeStore.register(ProductAttributeType.class);
        TypeStore.register(ProductType.class);
        TypeStore.register(ProjectStatus.class);
        TypeStore.register(TaxJurisdictionType.class);
        TypeStore.register(WarehouseType.class);
    }

    //  ● Construction
    /** Prevents construction of this utility class. */
    private Registry() {
    }

    //  ● Registration
    /** Registers both versions in dependency order for the selected provider. */
    public static Schema registerSchemas(String connectionName) {
        registerEnumTypes();
        var schema = Schemas.findOrAdd(SchemaDomain, connectionName);
        var provider = Db.getConnectionInfo(connectionName).getSqlProvider();
        new SchemaVersion1().register(schema);
        new SchemaVersion2(provider).register(schema);
        return schema;
    }
    /** Registers the application descriptors once at startup and resolves their runtime references. */
    public static void registerDescriptors() {
        TypeStore.register(ProductDataModule.class);
        RegistrySelectViews.registerSelectViews();
        for (var version : versions) {
            version.registerCodeProviders();
            version.registerLookups();
            version.registerLookupSources();
            version.registerLocators();
            version.registerModules();
        }

        // Web clients use the same structure information as the desktop Info tab.
        TypeStore.register(DataModuleStructureFactBoxProvider.class);
        for (var module : DataRegistry.modules()) {
            if (module.factBoxes().find("Structure") == null) {
                var box = new ItemFactBoxDef();
                box.setName("Structure");
                box.setTitleKey("Structure");
                box.setProviderClassName(DataModuleStructureFactBoxProvider.class.getName());
                module.factBoxes().add(box);
            }
        }

        SystemDefs.registerAppUsersModule();
        SystemDefs.registerLanguagesModule();
        SystemDefs.registerSysLogModule();
        SystemDefs.registerNumberSeriesModule();
        AppSettings.registerCommercialSettings();
        DataRegistry.locators().updateReferences();
        DataRegistry.modules().updateReferences();
    }
}
