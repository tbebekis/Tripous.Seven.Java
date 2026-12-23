/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.remoteops;

import tripous.data.DataRegistry;
import tripous.data.JsonLocatorMapPlan;
import tripous.data.LocatorDef;
import tripous.data.LocatorMapper;
import tripous.data.ModuleDef;

/** Resolves a locator and its assignments from the selected reference field. */
public abstract class LocatorRemoteOperation extends ReferenceRemoteOperation {
    /** The owning module, registered locator and field-specific mapping. */
    protected record LocatorReference(ModuleDef module, LocatorDef definition, JsonLocatorMapPlan plan) {
    }

    //  ● Construction
    /** Creates a handler for a locator operation. */
    protected LocatorRemoteOperation() {
    }

    //  ● Locator resolution
    /** Validates the server definition and builds the mapping for this particular field. */
    protected LocatorReference getLocator(RemoteRequest request) {
        var reference = getReference(request);
        var definition = DataRegistry.locators().find(reference.field().locator());
        if (definition == null) {
            throw new IllegalArgumentException("The reference field has no registered locator.");
        }
        definition.checkDescriptor();
        var plan = new LocatorMapper().createPlan(definition, reference.table(), reference.field());
        return new LocatorReference(reference.module(), definition, new JsonLocatorMapPlan(plan));
    }
}
