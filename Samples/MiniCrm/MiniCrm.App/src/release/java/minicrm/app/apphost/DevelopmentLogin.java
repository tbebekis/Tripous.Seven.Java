/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package minicrm.app.apphost;

import tripous.AppUser;

/** The regular application always requires account credentials after first run. */
final class DevelopmentLogin {
    static final String APP_NAME = "Tripous.MiniCrm.Java";
    static final boolean DEBUG_MODE = false;

    //  ● Construction
    /** Prevents instantiation. */
    private DevelopmentLogin() {
    }

    //  ● Startup
    /** Release has no additional settings. */
    static void registerSettings() {
    }
    /** Always proceeds to the login dialog. */
    static AppUser signIn() {
        return null;
    }
}
