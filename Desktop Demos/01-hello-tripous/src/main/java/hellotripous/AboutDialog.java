/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package hellotripous;

import java.io.IOException;

import javafx.fxml.FXML;
import javafx.fxml.FXMLLoader;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.image.ImageView;
import tripous.desktop.fx.DialogWindow;
import tripous.desktop.fx.JavaFxAssets;
import tripous.desktop.fx.ModalResult;

/** Displays information about this demo in an owned modal window. */
public class AboutDialog extends DialogWindow {
    @FXML private ImageView logo;
    @FXML private Button btnClose;

    //  ● Construction
    /** Connects the Close button to the Tripous modal result. */
    public AboutDialog() throws IOException {
        var loader = new FXMLLoader(AboutDialog.class.getResource("AboutDialog.fxml"));
        loader.setController(this);
        setScene(new Scene(loader.load()));
        setTitle("About Hello Tripous");
        setResizable(false);
        JavaFxAssets.setImage(logo, JavaFxAssets.findUrlByPath("/tripous/desktop/fx/Tripous.jpg"));
        btnClose.setOnAction(event -> setModalResult(ModalResult.Ok));
        setOnShown(event -> btnClose.requestFocus());
    }
}
