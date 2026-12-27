/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package minicrm.app.apphost;

import java.sql.SQLException;

import javafx.scene.control.ComboBox;
import tripous.desktop.fx.CommandTreeViewForm;
import tripous.desktop.fx.TripousDesktopException;
import tripous.desktop.fx.Ui;

/** Connects the shared window to the local session. */
final class AppHostUI {
    //  ● Construction
    /** Prevents instantiation. */
    private AppHostUI() {
    }

    //  ● Navigation
    /** Displays the commands available to the signed-in user. */
    static void showSideBarPages() {
        var context = CommandTreeViewForm.createFormContext(AppHost.commands.menuCommands(),
                AppHost::canExecute, AppHost::executeAsync);
        AppHost.sideBarHandler().showAppForm(context);
    }
    /** Uses the user's stored preference for the shared theme selector. */
    static void initializeThemeSelector(ComboBox<String> selector) {
        try {
            Ui.initializeConfiguredThemeSelector(selector, AppHost.commandContext());
        } catch (SQLException failure) {
            throw new TripousDesktopException(failure);
        }
    }
}
