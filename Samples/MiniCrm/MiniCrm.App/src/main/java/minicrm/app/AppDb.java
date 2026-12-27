/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package minicrm.app;

import java.io.IOException;
import java.sql.SQLException;

import minicrm.lib.AppDbBase;
import tripous.data.DbConnectionInfo;

/** Prepares the local sample database with its initial CRM records. */
public final class AppDb extends AppDbBase {
    //  ● Construction
    /** Enables sample data for the local application. */
    public AppDb() {
        super(true);
    }

    //  ● Startup
    /** Applies the system and application schemas before sign-in. */
    public void initialize(DbConnectionInfo info) throws IOException, SQLException {
        initializeConnection(info);
    }
}
