/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

import java.util.Objects;

/** Defines one schema version and registers its changes without executing them. */
public abstract class SchemaVersionDef {
    //  ● Construction
    /** Creates a version definition for a concrete upgrade. */
    protected SchemaVersionDef() {
    }

    //  ● Registration
    /** Populates a new version before it becomes visible in the schema. */
    protected abstract void registerInternal(SchemaVersion version);
    /** Validates the definition independently of registration. */
    public void checkDescriptor() {
        if (versionNumber() <= 0) {
            throw new IllegalStateException("A schema version number must be positive.");
        }
    }
    /**
     * Registers this definition once per schema and version number.
     * Rejects a number already used directly or by another definition class.
     */
    public final void register(Schema schema) {
        Objects.requireNonNull(schema, "schema");
        checkDescriptor();
        int number = versionNumber();
        var versions = schema.versions();
        synchronized (versions) {
            var existing = schema.find(number);
            if (existing != null) {
                if (existing.definitionType() == getClass()) {
                    return;
                }
                throw new IllegalStateException("Schema version " + number + " is already registered by another definition.");
            }
            var version = new SchemaVersion();
            version.setVersion(number);
            version.setDefinitionType(getClass());
            registerInternal(version);
            version.checkDescriptor();
            versions.add(version);
        }
    }

    //  ● Properties
    /** Returns the positive version number owned by this definition. */
    public abstract int versionNumber();
}
