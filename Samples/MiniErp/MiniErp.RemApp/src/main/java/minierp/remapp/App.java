/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package minierp.remapp;

import java.io.IOException;

import javafx.application.Application;
import javafx.stage.Stage;
import minierp.remapp.apphost.AppHost;
import tripous.Sys;
import tripous.desktop.fx.DesktopExceptionHandler;
import tripous.desktop.fx.LogBox;
import tripous.desktop.fx.Ui;

/** Starts Mini ERP Remote and releases its application-wide services on exit. */
public class App extends Application {
    //  ● Construction
    /** Creates the JavaFX application launched by Program. */
    public App() {
    }

    //  ● Application lifecycle
    /** Registers the exception handler before opening the startup window. */
    @Override
    public void start(Stage primaryStage) throws IOException {
        DesktopExceptionHandler.initialize();
        AppHost.start();
    }
    /** Detaches callbacks from the closing application. */
    @Override
    public void stop() {
        AppHost.stop();
        Sys.setUiLogProc(null);
        Ui.setMainWindow(null);
        LogBox.shutdown();
        DesktopExceptionHandler.shutdown();
    }
}
