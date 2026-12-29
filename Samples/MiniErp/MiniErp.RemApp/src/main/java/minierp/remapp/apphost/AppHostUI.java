/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package minierp.remapp.apphost;

import java.net.URI;

import javafx.scene.control.ComboBox;
import minierp.desktop.common.MainWindow;
import tripous.Sys;
import tripous.desktop.fx.CommandTreeViewForm;
import tripous.desktop.fx.Ui;

/** Connects the shared window to the current session's command tree and forms. */
final class AppHostUI {
    //  ● Appearance
    /** Applies the selected theme for this session. */
    private static void initializeTheme(ComboBox<String> cboTheme) {
        cboTheme.getItems().setAll(Ui.supportedThemes());
        cboTheme.setValue(Ui.DARK_THEME);
        cboTheme.setOnAction(event -> Ui.applyTheme(cboTheme.getValue()));
    }

    //  ● Construction
    /** Prevents instantiation. */
    private AppHostUI() {
    }

    //  ● Workspace
    /** Builds navigation from the same user context displayed in the status bar. */
    static void configure(MainWindow main, URI address, AppHostCommands commands) {
        var user = commands.context().currentUser();
        main.updateSessionStatus(Sys.getReleaseVersion(AppHost.class), address.getAuthority(),
                user.userName(), user.userLevel().name(), user.cultureCode());
        var forms = commands.bind(main);
        main.configureUi(commands.toolBarCommands(), commands::canExecute, commands::executeAsync,
                AppHostUI::initializeTheme, (sidebar, content) -> {
                    AppHost.contentPager = content;
                    forms.setContent(content);
                    sidebar.showAppForm(CommandTreeViewForm.createFormContext(commands.menuCommands(),
                            commands::canExecute, commands::executeAsync));
                });
    }
}
