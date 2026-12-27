/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

import tripous.TypeStore;

import java.sql.SQLException;
import java.util.Objects;

/** Resolves and executes locator definitions. */
public final class Locators {
    //  ● Construction
    /** Prevents instantiation. */
    private Locators() {
    }

    //  ● Execution
    /** Resolves the locator named in the request context. The caller closes the result. */
    public static LocatorResult execute(LocatorRequest request) throws SQLException {
        Objects.requireNonNull(request, "request");
        String name = request.context().locatorName();
        return execute(name == null || name.isBlank() ? null : DataRegistry.locators().find(name), request);
    }
    /** Validates the definition and creates a fresh engine for this request. */
    public static LocatorResult execute(LocatorDef definition, LocatorRequest request) throws SQLException {
        Objects.requireNonNull(request, "request");
        if (definition == null) {
            return new LocatorResult(LocatorResultStatus.InvalidContext, "A registered locator name is required.");
        }
        definition.checkDescriptor();
        var bound = request.bind(definition);
        if (bound == null) {
            return new LocatorResult(LocatorResultStatus.NoResult, null);
        }
        return TypeStore.createInstance(definition.className(), Locator.class).execute(definition, bound);
    }
}
