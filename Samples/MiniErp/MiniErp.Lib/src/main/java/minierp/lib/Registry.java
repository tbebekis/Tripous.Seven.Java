/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package minierp.lib;

import tripous.TypeStore;
import tripous.data.Db;
import tripous.data.Schema;
import tripous.data.Schemas;

/** Registers the version history shared by Mini ERP hosts. */
public final class Registry {
    public static final String SchemaDomain = "MiniErp";

    //  ● Construction
    /** Prevents construction of this utility class. */
    private Registry() {
    }

    //  ● Registration
    /** Registers both versions in dependency order for the selected provider. */
    public static Schema registerSchemas(String connectionName) {
        TypeStore.register(TaxJurisdictionType.class);
        var schema = Schemas.findOrAdd(SchemaDomain, connectionName);
        var provider = Db.getConnectionInfo(connectionName).getSqlProvider();
        new SchemaVersion1().register(schema);
        new SchemaVersion2(provider).register(schema);
        return schema;
    }
}
