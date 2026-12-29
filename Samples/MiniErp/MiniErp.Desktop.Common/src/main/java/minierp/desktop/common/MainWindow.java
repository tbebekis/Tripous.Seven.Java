/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package minierp.desktop.common;

import java.awt.Desktop;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.TimeUnit;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;

import javafx.fxml.FXML;
import javafx.fxml.FXMLLoader;
import javafx.scene.Scene;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.SplitPane;
import javafx.scene.control.TabPane;
import javafx.scene.control.TextArea;
import javafx.stage.Stage;
import javafx.stage.WindowEvent;
import tripous.CommandDef;
import tripous.SysConfig;
import tripous.desktop.fx.AppFormPagerHandler;
import tripous.desktop.fx.LogBox;
import tripous.desktop.fx.ToolBar;
import tripous.desktop.fx.TripousDesktopException;
import tripous.desktop.fx.Ui;

/** Hosts the command tree, form tabs and session details for one Mini ERP session. */
public class MainWindow extends Stage {
    @FXML private javafx.scene.control.ToolBar pnlToolBar;
    @FXML private ComboBox<String> cboTheme;
    @FXML private SplitPane pnlBody;
    @FXML private SplitPane pnlRight;
    @FXML private TabPane pagerSideBar;
    @FXML private TabPane pagerContent;
    @FXML private TextArea edtLog;
    @FXML private Label lblApplication;
    @FXML private Label lblConnection;
    @FXML private Label lblUser;
    @FXML private Label lblUserRole;
    @FXML private Label lblLanguage;
    @FXML private Label lblStatus;

    private ToolBar toolBar;
    private Runnable initializeUi;
    private Predicate<String> canExecute;
    private Function<String, ? extends CompletionStage<?>> execute;
    private boolean opened;
    private boolean ownsLog;
    private double sidebarWidth = 220;
    private double logHeight = 90;

    //  ● Window lifetime
    /** Defers the host callbacks until the first opening has finished. */
    private void opened() {
        if (opened) {
            return;
        }
        opened = true;
        ownsLog = !LogBox.isInitialized();
        if (ownsLog) {
            LogBox.initialize(edtLog);
            LogBox.appendLine("Application Started.");
        }
        Ui.post(() -> {
            var action = initializeUi;
            initializeUi = null;
            if (action != null && isShowing()) {
                action.run();
            }
        });
    }
    /** Drops pending startup and command callbacks. AppForm observes the window hide directly. */
    private void release() {
        initializeUi = null;
        canExecute = null;
        execute = null;
        cboTheme.setOnAction(null);
        if (toolBar != null) {
            toolBar.removeAll();
            toolBar.setPanel(null);
            toolBar = null;
        }
        if (ownsLog) {
            LogBox.shutdown();
            ownsLog = false;
        }
    }

    //  ● Application folder
    /** Launches the platform file manager from a background thread. */
    private static void openFolder(Path folder) {
        try {
            Files.createDirectories(folder);
            if (System.getProperty("os.name").equalsIgnoreCase("Linux")) {
                // AWT's native GTK launcher can block indefinitely inside a JavaFX application.
                var opener = new ProcessBuilder("xdg-open", folder.toString())
                        .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                        .redirectError(ProcessBuilder.Redirect.DISCARD).start();
                if (!opener.waitFor(15, TimeUnit.SECONDS)) {
                    opener.destroy();
                    throw new IOException("Folder opener timed out.");
                }
                if (opener.exitValue() != 0) {
                    throw new IOException("xdg-open failed with exit code " + opener.exitValue());
                }
            } else {
                Desktop.getDesktop().open(folder.toFile());
            }
        } catch (InterruptedException failure) {
            Thread.currentThread().interrupt();
            throw new TripousDesktopException(failure);
        } catch (IOException | UnsupportedOperationException failure) {
            throw new TripousDesktopException("Could not open " + folder, failure);
        }
    }

    //  ● Construction
    /** Loads the shared layout before connecting window events. */
    public MainWindow() throws IOException {
        var loader = new FXMLLoader(MainWindow.class.getResource("MainWindow.fxml"));
        loader.setController(this);
        setScene(new Scene(loader.load()));
        setTitle("Mini ERP");
        setMinWidth(760);
        setMinHeight(480);
        setMaximized(true);
        addEventHandler(WindowEvent.WINDOW_SHOWN, event -> opened());
        addEventHandler(WindowEvent.WINDOW_HIDDEN, event -> release());
    }

    //  ● Workspace
    /** Supplies the host's session callbacks before the first show. */
    public void configureUi(Iterable<? extends CommandDef> commands, Predicate<String> canExecute,
            Function<String, ? extends CompletionStage<?>> execute, Consumer<ComboBox<String>> initializeTheme,
            BiConsumer<AppFormPagerHandler, AppFormPagerHandler> initializeNavigation) {
        if (opened) {
            throw new IllegalStateException("Configure the workspace before showing it.");
        }
        Objects.requireNonNull(commands, "commands");
        Objects.requireNonNull(initializeTheme, "initializeTheme");
        Objects.requireNonNull(initializeNavigation, "initializeNavigation");
        this.canExecute = Objects.requireNonNull(canExecute, "canExecute");
        this.execute = Objects.requireNonNull(execute, "execute");
        initializeUi = () -> {
            toolBar = new ToolBar(pnlToolBar);
            toolBar.addRange(commands, name -> this.canExecute != null && this.canExecute.test(name),
                    name -> this.execute.apply(name));
            initializeTheme.accept(cboTheme);
            if (isShowing()) {
                var content = new AppFormPagerHandler(pagerContent);
                content.setCanUserReorderTabs(true);
                content.setTabHeaderContextMenuVisible(true);
                initializeNavigation.accept(new AppFormPagerHandler(pagerSideBar), content);
            }
        };
    }
    /** Selects and applies the theme supplied by the session. */
    public void setThemeSelection(String theme) {
        cboTheme.setValue(theme);
        Ui.applyTheme(theme);
    }
    /** Displays the connection and signed-in user's details. */
    public void updateSessionStatus(String version, String connection, String userName, String role, String language) {
        lblApplication.setText("Mini ERP v" + Objects.toString(version, ""));
        lblConnection.setText(connection);
        lblUser.setText("User: " + Objects.toString(userName, ""));
        lblUserRole.setText(role == null || role.isBlank() ? "" : "User Role: " + role);
        lblLanguage.setText("Language: " + Objects.toString(language, ""));
    }
    /** Opens the application folder without blocking JavaFX. */
    public CompletionStage<Void> showAppFolder() {
        var folder = SysConfig.appFolderPath().toAbsolutePath();
        return CompletableFuture.runAsync(() -> openFolder(folder));
    }
    /** Keeps log text and restores its height even after the window has been resized. */
    public void toggleLog() {
        if (pnlRight.getItems().contains(edtLog)) {
            if (pnlRight.getHeight() > 0) {
                logHeight = (1 - pnlRight.getDividerPositions()[0]) * pnlRight.getHeight();
            }
            pnlRight.getItems().remove(edtLog);
        } else {
            pnlRight.getItems().add(edtLog);
            double height = pnlRight.getHeight();
            pnlRight.setDividerPosition(0, height > 0 ? Math.max(0, 1 - logHeight / height) : 0.84);
        }
    }
    /** Preserves the command tabs and their width while the sidebar is hidden. */
    public void toggleLeftSidebar() {
        if (pnlBody.getItems().contains(pagerSideBar)) {
            if (pnlBody.getWidth() > 0) {
                sidebarWidth = pnlBody.getDividerPositions()[0] * pnlBody.getWidth();
            }
            pnlBody.getItems().remove(pagerSideBar);
        } else {
            pnlBody.getItems().addFirst(pagerSideBar);
            double width = pnlBody.getWidth();
            pnlBody.setDividerPosition(0, width > 0 ? Math.min(1, sidebarWidth / width) : 0.23);
        }
    }
}
