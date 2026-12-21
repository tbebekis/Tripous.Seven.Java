/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

/** Registers the versioned system tables. DbIni creates the settings table separately. */
public final class SystemSchema {
    /** Stable identifier of the initial company shared with Tripous for C#. */
    public static final String DEFAULT_COMPANY_ID = "CC0A4BB8-B948-42F2-ABF2-D6C8C61EA8DD";

    //  ● Construction
    /** Prevents construction of this utility class. */
    private SystemSchema() {
    }

    //  ● Registration
    /** Registers the system versions without database access. Call Schema.execute() to apply them. */
    public static Schema register(String connectionName) {
        var schema = Schemas.findOrAdd("System", connectionName);
        new SystemSchemaVersion1().register(schema);
        return schema;
    }
}
