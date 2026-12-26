/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package hellotripous;

import java.io.IOException;

import javafx.application.Application;
import javafx.stage.Stage;
import tripous.SysConfig;
import tripous.desktop.fx.DesktopExceptionHandler;
import tripous.desktop.fx.LogBox;
import tripous.desktop.fx.Ui;

/** Connects the JavaFX application lifecycle to Tripous. */
public class App extends Application {
    //  ● Application lifecycle
    /** Gives the demo its own preferences and registers the owner of Tripous dialogs. */
    @Override
    public void start(Stage primaryStage) throws IOException {
        SysConfig.setAppName("HelloTripous");
        DesktopExceptionHandler.initialize();
        new MainWindow(primaryStage);
        Ui.setMainWindow(primaryStage);
        primaryStage.show();
    }
    /** Releases the global callbacks and window reference. */
    @Override
    public void stop() {
        Ui.setMainWindow(null);
        LogBox.shutdown();
        DesktopExceptionHandler.shutdown();
    }
}
