/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.tests.fx;

import java.nio.file.Files;
import java.nio.file.Path;

import hellotripous.AboutDialog;
import hellotripous.App;
import hellotripous.MainWindow;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.MenuBar;
import javafx.scene.control.TextArea;
import javafx.scene.control.ToolBar;
import javafx.scene.image.ImageView;
import javafx.scene.paint.Color;
import javafx.stage.Stage;
import javafx.stage.Window;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tripous.SysConfig;
import tripous.desktop.fx.MessageBox;
import tripous.desktop.fx.ModalResult;
import tripous.desktop.fx.Ui;

import static org.junit.jupiter.api.Assertions.*;

/** Drives the demo through its FXML controls with isolated preferences. */
class HelloTripousTest extends FxTest {
    private final Path previous = SysConfig.appFolderPath();
    private final String appName = SysConfig.appName();
    private final App app = new App();
    private MainWindow window;
    @TempDir Path folder;

    //  ● Controls
    /** Finds the theme selector in the loaded layout. */
    private ComboBox<?> theme() {
        return (ComboBox<?>) window.getScene().lookup("#cboTheme");
    }
    /** Returns the current log contents. */
    private String log() {
        return ((TextArea) window.getScene().lookup("#edtLog")).getText();
    }
    /** Returns the visible status. */
    private String status() {
        return ((Label) window.getScene().lookup("#lblStatus")).getText();
    }
    /** Finds the modal stage owned by the demo. */
    private <T extends Stage> T dialog(Class<T> type) {
        return Window.getWindows().stream().filter(type::isInstance).map(type::cast)
                .filter(stage -> stage.getOwner() == window).findFirst().orElseThrow();
    }
    /** Verifies that the demo displays its own stage and leaves the supplied one hidden. */
    private void openWindow() throws Exception {
        var primaryStage = new Stage();
        app.start(primaryStage);
        window = assertInstanceOf(MainWindow.class, Ui.mainWindow());
        assertTrue(window.isShowing());
        assertFalse(primaryStage.isShowing());
    }

    //  ● Lifecycle
    /** Opens the actual demo with a fresh folder. */
    @BeforeEach
    void start() throws Exception {
        SysConfig.setAppFolderPath(folder);
        onFx(() -> {
            openWindow();
            return null;
        });
    }
    /** Releases the demo's global services. */
    @AfterEach
    void stop() throws Exception {
        onFx(() -> {
            window.close();
            app.stop();
            Ui.applyTheme(Ui.DEFAULT_THEME);
            Ui.setSupportedThemes(null);
            SysConfig.setAppName(appName);
            SysConfig.setAppFolderPath(previous);
            return null;
        });
    }

    //  ● Demo scenarios
    /** Checks the default, persistence across launches and recovery from invalid JSON. */
    @Test
    void preferences() throws Exception {
        Path file = folder.resolve("AppSettings.json");
        onFx(() -> {
            assertEquals("Dark", theme().getValue());
            assertFalse(Files.exists(file));
            theme().getSelectionModel().select(theme().getItems().indexOf("Light"));
            assertTrue(Files.readString(file).contains("Light"));
            window.close();
            app.stop();
            openWindow();
            assertEquals("Light", theme().getValue());
            window.close();
            app.stop();
            Files.writeString(file, "{");
            openWindow();
            assertEquals("Dark", theme().getValue());
            assertEquals("{", Files.readString(file));
            return null;
        });
        awaitFx(() -> log().contains("Could not load AppSettings.json"), "Settings warning");
    }
    /** Exercises both command surfaces, modal ownership, status and log updates. */
    @Test
    void commands() throws Exception {
        onFx(() -> {
            assertSame(window, Ui.mainWindow());
            assertEquals("Ready", status());
            assertTrue(log().contains("Application Started."));
            var menu = (MenuBar) window.getScene().lookup("#MainMenu");
            menu.getMenus().getFirst().getItems().getFirst().fire();
            dialog(MessageBox.class).close();
            return null;
        });
        awaitFx(() -> status().equals("Hello command executed."), "Hello status");
        onFx(() -> {
            assertTrue(log().contains("Hello from Tripous"));
            var items = ((ToolBar) window.getScene().lookup("#pnlToolBar")).getItems();
            var buttons = items.stream().filter(Button.class::isInstance).map(Button.class::cast).toList();
            assertEquals(5, buttons.size());
            for (var btn : buttons) {
                assertEquals(32, btn.getWidth());
                assertEquals(32, btn.getHeight());
                var icon = assertInstanceOf(ImageView.class, btn.getGraphic());
                assertEquals(24, icon.getFitWidth());
                assertEquals(24, icon.getFitHeight());
                if (!btn.isHover() && !btn.isFocused()) {
                    assertEquals(1, btn.getBackground().getFills().size());
                    assertEquals(Color.TRANSPARENT, btn.getBackground().getFills().getFirst().getFill());
                }
            }
            ((Button) items.get(1)).fire();
            var about = dialog(AboutDialog.class);
            assertNotNull(((ImageView) about.getScene().lookup("#logo")).getImage());
            ((Button) about.getScene().lookup("#btnClose")).fire();
            assertEquals(ModalResult.Ok, about.modalResult());
            return null;
        });
        awaitFx(() -> log().contains("About dialog was closed.") && status().equals("About dialog closed."),
                "About completion");
        onFx(() -> {
            var items = ((ToolBar) window.getScene().lookup("#pnlToolBar")).getItems();
            ((Button) items.get(2)).fire();
            return null;
        });
        awaitFx(() -> log().isEmpty() && status().equals("Log cleared."), "Clear log");
        onFx(() -> {
            var menu = (MenuBar) window.getScene().lookup("#MainMenu");
            menu.getMenus().getFirst().getItems().getLast().fire();
            assertFalse(window.isShowing());
            return null;
        });
    }
}
