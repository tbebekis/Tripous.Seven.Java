/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package minierp.remapp;

import java.io.IOException;

import javafx.fxml.FXML;
import javafx.fxml.FXMLLoader;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.Scene;
import javafx.stage.Stage;

/** Owns early dialogs while the remote session is established. */
public class StartupMainWindow extends Stage {
    @FXML private Label lblStatus;
    @FXML private Button btnChangeServer;

    //  ● Construction
    /** Loads the startup message before the first HTTPS request. */
    public StartupMainWindow() throws IOException {
        var loader = new FXMLLoader(StartupMainWindow.class.getResource("StartupMainWindow.fxml"));
        loader.setController(this);
        setScene(new Scene(loader.load()));
        setTitle("Mini ERP Remote");
        setMaximized(true);
    }

    //  ● Startup status
    /** Displays the latest startup status. */
    public void setStatus(String message) {
        lblStatus.setText(message);
    }
    /** Offers a new connection only after the previous attempt has completed. */
    public void setChangeServerAction(Runnable action) {
        btnChangeServer.setOnAction(action == null ? null : event -> action.run());
        btnChangeServer.setVisible(action != null);
    }
}
