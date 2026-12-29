/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package minierp.app.apphost;

import tripous.AppUser;

/** The regular application always requires account credentials after first run. */
final class DevelopmentLogin {
    static final String APP_NAME = "Tripous.MiniErp.Java";
    static final boolean DEBUG_MODE = false;

    //  ● Construction
    /** Prevents instantiation. */
    private DevelopmentLogin() {
    }

    //  ● Startup
    /** Always proceeds to the login dialog. */
    static AppUser signIn() {
        return null;
    }
}
