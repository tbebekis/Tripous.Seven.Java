/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package passwordmanager;

import java.io.IOException;
import java.sql.SQLException;

import javafx.application.Platform;
import javafx.fxml.FXML;
import javafx.fxml.FXMLLoader;
import javafx.scene.Scene;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.MenuItem;
import javafx.scene.control.SplitPane;
import javafx.scene.control.TabPane;
import javafx.scene.control.TextArea;
import javafx.stage.Stage;
import passwordmanager.apphost.AppHost;
import tripous.data.Db;
import tripous.desktop.fx.AppFormPagerHandler;
import tripous.desktop.fx.DesktopExceptionHandler;
import tripous.desktop.fx.LogBox;
import tripous.desktop.fx.ToolBar;
import tripous.desktop.fx.Ui;

/** Hosts the command tree, data forms and application log. */
public class MainWindow extends Stage {
    @FXML private MenuItem mnuCredentials;
    @FXML private MenuItem mnuAppFolder;
    @FXML private MenuItem mnuToggleLog;
    @FXML private MenuItem mnuClearLog;
    @FXML private MenuItem mnuExit;
    @FXML private javafx.scene.control.ToolBar pnlToolBar;
    @FXML private ComboBox<String> cboTheme;
    @FXML private TabPane pagerSideBar;
    @FXML private TabPane pagerContent;
    @FXML private SplitPane pnlRight;
    @FXML private TextArea edtLog;
    @FXML private Label lblStatus;
    private double divider;

    //  ● Commands
    /** Displays the menu status only after successful command completion. */
    private void execute(String command, String status) {
        DesktopExceptionHandler.observe(AppHost.executeAsync(command)
                .thenRunAsync(() -> lblStatus.setText(status), Platform::runLater));
    }
    /** Shares command implementations with the toolbar and sidebar. */
    private void initializeMenu() {
        mnuCredentials.setOnAction(event -> execute("Credentials", "Credentials form opened."));
        mnuAppFolder.setOnAction(event -> execute("ShowAppFolder", "Application folder opened."));
        mnuToggleLog.setOnAction(event -> DesktopExceptionHandler.observe(AppHost.executeAsync("ToggleLog")));
        mnuClearLog.setOnAction(event -> DesktopExceptionHandler.observe(AppHost.executeAsync("ClearLog")));
        mnuExit.setOnAction(event -> close());
    }

    //  ● Construction
    /** Creates the main stage independently of the startup window. */
    public MainWindow() throws IOException {
        var loader = new FXMLLoader(MainWindow.class.getResource("MainWindow.fxml"));
        loader.setController(this);
        setScene(new Scene(loader.load()));
        setTitle("Password Manager");
        setMinWidth(760);
        setMinHeight(480);
        setMaximized(true);
    }

    //  ● Workspace
    /** Initializes both pagers after the window becomes visible. */
    public void initializeUi() throws SQLException {
        LogBox.initialize(edtLog);
        initializeMenu();
        Ui.initializeConfiguredThemeSelector(cboTheme);
        var toolbar = new ToolBar(pnlToolBar);
        toolbar.addRange(AppHost.toolBarCommands(), AppHost::canExecute, AppHost::executeAsync);
        AppHost.initializeUi(new AppFormPagerHandler(pagerSideBar), new AppFormPagerHandler(pagerContent));
        lblStatus.setText("Vault unlocked.");
        LogBox.appendLine("Application Started.");
    }
    /** Preserves the log and its splitter position while the log is hidden. */
    public void toggleLog() {
        if (pnlRight.getItems().contains(edtLog)) {
            divider = pnlRight.getDividerPositions()[0];
            pnlRight.getItems().remove(edtLog);
        } else {
            pnlRight.getItems().add(edtLog);
            pnlRight.setDividerPosition(0, divider);
        }
    }
    /** Toggles SQL logging without exposing parameter values. */
    public void toggleLogSqlStatements() {
        boolean enabled = !Db.settings().logSqlStatements();
        Db.settings().setLogSqlStatements(enabled);
        LogBox.appendLine("SQL Statements Logging is now: " + (enabled ? "ON" : "OFF") + ".");
    }
}
