/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package notes;

import java.io.IOException;

import javafx.application.Application;
import javafx.stage.Stage;
import notes.apphost.AppHost;
import tripous.Sys;
import tripous.desktop.fx.DesktopExceptionHandler;
import tripous.desktop.fx.LogBox;
import tripous.desktop.fx.Ui;

/** Starts Notes and releases its application-wide services on exit. */
public class App extends Application {
    //  ● Application lifecycle
    /** Delegates the transition between the two independent stages to the host. */
    @Override
    public void start(Stage primaryStage) throws IOException {
        DesktopExceptionHandler.initialize();
        AppHost.start();
    }
    /** Detaches callbacks from the closing application. */
    @Override
    public void stop() {
        Sys.setUiLogProc(null);
        Ui.setMainWindow(null);
        LogBox.shutdown();
        DesktopExceptionHandler.shutdown();
    }
}
