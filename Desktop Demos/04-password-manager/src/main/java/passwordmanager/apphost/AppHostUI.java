/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package passwordmanager.apphost;

import tripous.desktop.fx.CommandTreeViewForm;

/** Builds the sidebar from the registered command groups. */
final class AppHostUI {
    //  ● Construction
    /** Prevents instantiation. */
    private AppHostUI() {
    }

    //  ● Sidebar
    /** Shares command checks and handlers with the main toolbar. */
    static void showSideBarPages() {
        var context = CommandTreeViewForm.createFormContext(AppHost.menuCommands,
                AppHost::canExecute, AppHost::executeAsync);
        AppHost.sideBarHandler().showAppForm(context);
    }
}
