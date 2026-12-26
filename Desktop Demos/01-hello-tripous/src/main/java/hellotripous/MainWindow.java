/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package hellotripous;

import java.io.IOException;
import java.util.concurrent.CompletionStage;

import javafx.fxml.FXML;
import javafx.fxml.FXMLLoader;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.MenuItem;
import javafx.scene.control.TextArea;
import javafx.scene.image.ImageView;
import javafx.stage.Stage;
import tripous.desktop.fx.DesktopExceptionHandler;
import tripous.desktop.fx.DialogWindow;
import tripous.desktop.fx.LogBox;
import tripous.desktop.fx.MessageBox;
import tripous.desktop.fx.ToolBar;
import tripous.desktop.fx.Ui;

/** Controls the primary stage and shares commands between the menu and toolbar. */
public class MainWindow {
    private final Stage window;
    @FXML private MenuItem mnuSayHello;
    @FXML private MenuItem mnuOpenDialog;
    @FXML private MenuItem mnuClearLog;
    @FXML private MenuItem mnuAbout;
    @FXML private MenuItem mnuExit;
    @FXML private javafx.scene.control.ToolBar pnlToolBar;
    @FXML private ComboBox<String> cboTheme;
    @FXML private TextArea edtLog;
    @FXML private Label lblStatus;
    @FXML private Label lblDetails;

    //  ● Initialization
    /** Links the menu items to the same actions used by the toolbar. */
    private void initializeMenu() {
        mnuSayHello.setOnAction(event -> DesktopExceptionHandler.observe(sayHello()));
        mnuOpenDialog.setOnAction(event -> DesktopExceptionHandler.observe(openAboutDialog()));
        mnuClearLog.setOnAction(event -> clearLog());
        mnuAbout.setOnAction(event -> DesktopExceptionHandler.observe(openAboutDialog()));
        mnuExit.setOnAction(event -> window.close());
    }
    /** Adds the Tripous buttons to the panel declared in FXML. */
    private void createToolBar() {
        var toolBar = new ToolBar(pnlToolBar);
        toolBar.addButton("information.png", "Say Hello", this::sayHello);
        toolBar.addButton("application_go.png", "Open Dialog", this::openAboutDialog);
        toolBar.addButton("draw_eraser.png", "Clear Log", this::clearLog);
        toolBar.addSeparator();
        toolBar.addButton("emotion_question.png", "About", this::openAboutDialog);
        toolBar.addButton("door_out.png", "Exit", window::close);
        for (var item : pnlToolBar.getItems()) {
            if (item instanceof Button btn && btn.getGraphic() instanceof ImageView icon) {
                icon.setFitWidth(24);
                icon.setFitHeight(24);
            }
        }
    }
    /** Restores the theme before listening for changes so startup never rewrites the file. */
    private void initializeThemeSelector() {
        var settings = new AppSettings();
        try {
            settings.load();
        } catch (IOException | RuntimeException error) {
            LogBox.appendLine("Could not load AppSettings.json. " + error.getMessage());
        }

        Ui.setSupportedThemes(Ui.standardThemes());
        cboTheme.getItems().setAll(Ui.supportedThemes());
        String theme = Ui.supportedThemes().stream().filter(item -> item.equalsIgnoreCase(settings.theme()))
                .findFirst().orElse(Ui.DARK_THEME);
        cboTheme.setValue(theme);
        Ui.applyTheme(theme);
        cboTheme.setOnAction(event -> {
            String selected = cboTheme.getValue();
            if (selected == null) {
                return;
            }
            Ui.applyTheme(selected);
            settings.setTheme(selected);
            try {
                settings.save();
            } catch (IOException | SecurityException error) {
                LogBox.appendLine("Could not save AppSettings.json. " + error.getMessage());
            }
        });
    }

    //  ● Commands
    /** Logs immediately and updates the status after the message box closes. */
    private CompletionStage<Void> sayHello() {
        String message = "Hello from Tripous Desktop for JavaFX.";
        LogBox.appendLine(message);
        return MessageBox.info(message, window).thenRun(() -> lblStatus.setText("Hello command executed."));
    }
    /** Opens the owned About dialog and reports its closure. */
    private CompletionStage<Void> openAboutDialog() {
        return DialogWindow.showModal(AboutDialog.class, window).thenRun(() -> {
            LogBox.appendLine("The About dialog was closed.");
            lblStatus.setText("About dialog closed.");
        });
    }
    /** Clears the visible log. */
    private void clearLog() {
        LogBox.clear();
        lblStatus.setText("Log cleared.");
    }

    //  ● Construction
    /** Loads the layout into the primary stage before wiring its controls. */
    public MainWindow(Stage window) throws IOException {
        this.window = window;
        var loader = new FXMLLoader(MainWindow.class.getResource("MainWindow.fxml"));
        loader.setController(this);
        window.setScene(new Scene(loader.load()));
        window.setTitle("Hello Tripous");
        window.setMinWidth(560);
        window.setMinHeight(360);

        LogBox.initialize(edtLog);
        initializeMenu();
        initializeThemeSelector();
        createToolBar();
        lblStatus.setText("Ready");
        lblDetails.setText("Hello Tripous v1.0");
        LogBox.appendLine("Application Started.");
    }
}
