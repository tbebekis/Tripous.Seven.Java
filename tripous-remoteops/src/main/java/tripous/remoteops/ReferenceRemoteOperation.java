/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.remoteops;

import tripous.data.DataRegistry;
import tripous.data.FieldDef;
import tripous.data.ModuleDef;
import tripous.data.TableDef;

/** Resolves a lookup or locator through a field in an accessible module. */
public abstract class ReferenceRemoteOperation extends RemoteOperation {
    /** The registered descriptors that own the requested reference. */
    protected record Reference(ModuleDef module, TableDef table, FieldDef field) {
    }

    //  ● Construction
    /** Creates a handler without retaining any request descriptors. */
    protected ReferenceRemoteOperation() {
    }

    //  ● Reference resolution
    /** Checks access before resolving a local field by name, then by alias. */
    protected Reference getReference(RemoteRequest request) {
        var module = DataRegistry.modules().find(getStringParam(request, "ModuleName"));
        if (module == null) {
            throw new IllegalArgumentException("A registered data module name is required.");
        }
        if (!module.canAccess(userContext() == null ? null : userContext().currentUser())) {
            throw new SecurityException("Access denied to data module '" + module.name() + "'.");
        }
        String tableName = getStringParam(request, "TableName");
        var table = tableName.isBlank() ? module.table() : module.getTables().stream()
                .filter(item -> tableName.equalsIgnoreCase(item.name())).findFirst().orElse(null);
        if (table == null) {
            throw new IllegalArgumentException("The reference table was not found in the module.");
        }
        String name = getStringParam(request, "ReferenceField");
        if (!name.isBlank()) {
            var field = table.findField(name);
            if (field == null) {
                field = table.fields().stream().filter(item -> name.equalsIgnoreCase(item.alias()))
                        .findFirst().orElse(null);
            }
            if (field != null) {
                return new Reference(module, table, field);
            }
        }
        throw new IllegalArgumentException("A reference field in the selected table is required.");
    }
}
