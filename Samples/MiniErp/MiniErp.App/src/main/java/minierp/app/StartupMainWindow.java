/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package minierp.app;

import java.io.IOException;

import javafx.fxml.FXML;
import javafx.fxml.FXMLLoader;
import javafx.scene.control.Label;
import javafx.scene.Scene;
import javafx.stage.Stage;

/** Owns early dialogs while the database and application registry are prepared. */
public class StartupMainWindow extends Stage {
    @FXML private Label lblMessage;

    //  ● Construction
    /** Loads the startup message before the first database operation. */
    public StartupMainWindow() throws IOException {
        var loader = new FXMLLoader(StartupMainWindow.class.getResource("StartupMainWindow.fxml"));
        loader.setController(this);
        setScene(new Scene(loader.load()));
        setTitle("Mini ERP");
        setMaximized(true);
    }

    //  ● Startup status
    /** Displays the latest startup status. */
    public void setMessage(String message) {
        lblMessage.setText(message);
    }
}
