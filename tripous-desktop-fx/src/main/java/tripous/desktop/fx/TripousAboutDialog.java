/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.desktop.fx;

import java.awt.Desktop;
import java.io.IOException;
import java.net.URI;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.TimeUnit;

import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.Window;
import javafx.stage.WindowEvent;
import tripous.Sys;
import tripous.Texts;

/** Displays the host application's identity and the Tripous.Seven Java project link. */
public class TripousAboutDialog extends DialogWindow {
    private static final URI PROJECT = URI.create("https://github.com/tbebekis/Tripous.Seven.Java");

    /** Carries the application's own version and descriptive text for one opening. */
    private record Request(String name, String description, String version) {
    }

    private final Label lblApplication = new Label();
    private final Label lblDescription = new Label();
    private final Button btnClose = new Button(Texts.L("Close"));

    //  ● Project link
    /** Keeps AWT's GTK initialization and browser diagnostics out of the JavaFX process. */
    private static boolean openProjectOnLinux() throws IOException {
        var opener = new ProcessBuilder("xdg-open", PROJECT.toString())
                .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                .redirectError(ProcessBuilder.Redirect.DISCARD).start();
        try {
            return opener.waitFor(15, TimeUnit.SECONDS) && opener.exitValue() == 0;
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            return false;
        } finally {
            if (opener.isAlive()) {
                opener.destroy();
            }
        }
    }
    /** Shows a selectable address if the desktop cannot launch a browser. */
    private void openProject() {
        CompletableFuture.supplyAsync(() -> {
            try {
                if ("Linux".equalsIgnoreCase(System.getProperty("os.name"))) {
                    return openProjectOnLinux();
                }
                if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.BROWSE)) {
                    Desktop.getDesktop().browse(PROJECT);
                    return true;
                }
            } catch (IOException | UnsupportedOperationException | SecurityException unavailable) {
                return false;
            }
            return false;
        }).thenAcceptAsync(opened -> {
            if (!opened && isShowing()) {
                MessageBox.info(PROJECT.toString(), this);
            }
        }, Platform::runLater);
    }

    //  ● Construction
    /** Builds a fixed-width dialog that grows vertically with the description. */
    public TripousAboutDialog() {
        setResizable(false);
        var logo = Objects.requireNonNull(TripousAboutDialog.class.getResource("Tripous.jpg"), "Tripous.jpg");
        var image = new ImageView(new Image(logo.toExternalForm(), 104, 104, true, true));
        image.setAccessibleText("Tripous.Seven");
        lblApplication.setWrapText(true);
        lblApplication.setStyle("-fx-font-size: 1.35em; -fx-font-weight: bold;");
        lblDescription.setWrapText(true);
        lblDescription.setMinHeight(Region.USE_PREF_SIZE);
        var link = new Hyperlink(Texts.L("Tripous.Seven on GitHub"));
        link.setPadding(Insets.EMPTY);
        link.setTooltip(new Tooltip(PROJECT.toString()));
        link.setOnAction(event -> openProject());
        var details = new VBox(6, lblApplication, lblDescription, new Label(Texts.L("Built with Tripous.Seven")), link);
        details.setMinWidth(0);
        HBox.setHgrow(details, Priority.ALWAYS);
        var row = new HBox(16, image, details);
        btnClose.setMinWidth(90);
        btnClose.setDefaultButton(true);
        btnClose.setCancelButton(true);
        btnClose.setOnAction(event -> close());
        var buttons = new HBox(btnClose);
        buttons.setAlignment(Pos.CENTER_RIGHT);
        var content = new VBox(16, row, buttons);
        content.setPadding(new Insets(24));
        content.setPrefWidth(480);
        setScene(new Scene(content));
        addEventHandler(WindowEvent.WINDOW_SHOWING, event -> {
            if (inputData() instanceof Request request) {
                setApplication(request);
            }
        });
    }

    //  ● Initialization
    /** Supply the text before JavaFX measures the window for the first time. */
    private void setApplication(Request request) {
        setTitle(Texts.L("About") + " " + request.name());
        String version = request.version();
        lblApplication.setText(version == null || version.isEmpty() ? request.name() : request.name() + " v" + version);
        lblDescription.setText(request.description());
    }
    /** Account for the active theme before centering the dialog. */
    @Override
    protected CompletionStage<Void> windowInitialize() {
        // Measure the wrapped text at the available width before resizing the window.
        var root = getScene().getRoot();
        root.applyCss();
        root.layout();
        sizeToScene();
        Ui.center(this);
        btnClose.requestFocus();
        return CompletableFuture.completedStage(null);
    }

    //  ● Modal display
    /** Uses a class from the host application to resolve its package or module release version. */
    public static CompletionStage<Void> showAsync(Window owner, String applicationName, String description,
                                                  Class<?> applicationClass) {
        var input = new Request(applicationName, description, Sys.getReleaseVersion(applicationClass));
        return DialogWindow.showModal(TripousAboutDialog.class, input, owner).thenAccept(info -> { });
    }
}
