/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package notes.data;

import java.sql.SQLException;
import java.time.LocalDateTime;
import java.time.ZoneOffset;

import tripous.data.DataModule;
import tripous.data.DataRowState;

/** Supplies note defaults and maintains UTC timestamps. */
public class NotesDataModule extends DataModule {
    //  ● Item lifecycle
    /** Starts a new note unpinned unless a value was supplied. */
    @Override
    protected void setDefaultValues() throws SQLException {
        super.setDefaultValues();
        if (currentRow().isNull("IsPinned")) {
            currentRow().set("IsPinned", 0);
        }
    }
    /** Reuses the creation time assigned by the standard audit hook. */
    @Override
    protected void setAuditValues() throws SQLException {
        super.setAuditValues();
        var row = currentRow();
        if (row != null && row.state() == DataRowState.Added) {
            row.set("UpdatedAt", row.get("CreatedAt"));
        }
    }
    /** Records when an existing note was opened for editing. */
    @Override
    protected void edited(Object rowId) throws SQLException {
        super.edited(rowId);
        currentRow().set("UpdatedAt", LocalDateTime.now(ZoneOffset.UTC));
    }
}
