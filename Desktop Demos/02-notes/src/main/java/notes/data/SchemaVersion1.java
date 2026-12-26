/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package notes.data;

import tripous.data.SchemaItem;
import tripous.data.SchemaVersion;
import tripous.data.SchemaVersionDef;

/** Registers the first version of the Note table. */
public class SchemaVersion1 extends SchemaVersionDef {
    //  ● Schema registration
    /** Leaves provider-specific SQL types to Tripous. */
    @Override
    protected void registerInternal(SchemaVersion version) {
        var table = new SchemaItem();
        table.setName("Note");
        table.setSqlText("""
                CREATE TABLE Note (
                    Id @NVARCHAR(40) @NOT_NULL primary key,
                    Title @NVARCHAR(128) @NOT_NULL,
                    Body @NVARCHAR(4000),
                    CreatedAt @DATE_TIME @NOT_NULL,
                    UpdatedAt @DATE_TIME @NOT_NULL,
                    IsPinned @BOOL @NOT_NULL
                )
                """);
        version.tables().add(table);
    }
    /** Returns the schema version. */
    @Override
    public int versionNumber() {
        return 1;
    }
}
