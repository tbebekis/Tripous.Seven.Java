/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package minierp.lib;

import java.sql.SQLException;
import java.time.LocalDateTime;
import java.time.ZoneOffset;

import tripous.data.DataModule;
import tripous.data.DataRowState;

/** Maintains assets and records the creator of each depreciation line. */
public final class AssetDataModule extends DataModule {
    //  ● Construction
    /** Creates an asset module for the registry. */
    public AssetDataModule() {
    }

    //  ● Audit
    /** Stamps new depreciation lines with the same UTC time and current user. */
    @Override
    protected void setAuditValues() throws SQLException {
        super.setAuditValues();
        var now = LocalDateTime.now(ZoneOffset.UTC);
        for (var line : getTable("AssetDepreciationLine").rows()) {
            if (line.state() == DataRowState.Added) {
                line.set("CreatedAt", now);
                line.set("CreatedBy", currentUserId());
            }
        }
    }
}
