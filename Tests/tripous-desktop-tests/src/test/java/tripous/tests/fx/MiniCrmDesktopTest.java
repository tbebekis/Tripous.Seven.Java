/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.tests.fx;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;

import javafx.scene.control.ButtonBase;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.SplitPane;
import javafx.scene.control.TextArea;
import javafx.scene.control.ToolBar;
import minicrm.desktop.MainWindow;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import tripous.CommandDef;
import tripous.desktop.fx.AppForm;
import tripous.desktop.fx.CommandTreeViewForm;
import tripous.desktop.fx.FormContext;
import tripous.desktop.fx.FormDisplayMode;
import tripous.desktop.fx.LogBox;
import tripous.desktop.fx.Ui;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises the shared workspace without a database or network connection. */
class MiniCrmDesktopTest extends FxTest {
    private MainWindow window;
    private AppForm sidebar;
    private AppForm content;
    private final List<String> events = new ArrayList<>();
    private final AtomicBoolean allowed = new AtomicBoolean();
    private final List<String> themes = Ui.supportedThemes();

    //  ● Fixture
    /** Shows a non-maximized workspace with both pager callbacks and two commands. */
    private void open() throws Exception {
        onFx(() -> {
            window = new MainWindow();
            assertTrue(window.isMaximized());
            window.setMaximized(false);
            var open = new CommandDef();
            open.setName("Open");
            var toggle = new CommandDef();
            toggle.setName("Logging");
            toggle.setToggle(true);
            window.configureUi(List.of(open, toggle), name -> allowed.get(), name -> {
                events.add(name);
                return CompletableFuture.completedStage(null);
            }, selector -> {
                events.add("Theme");
                Ui.setSupportedThemes(Ui.standardThemes());
                selector.getItems().setAll(Ui.standardThemes());
            }, (side, main) -> {
                events.add("Navigation");
                sidebar = side.showAppForm(CommandTreeViewForm.createFormContext(List.of(open),
                        name -> true, name -> CompletableFuture.completedStage(null)));
                content = main.showAppForm(FormContext.create(AppForm.class, FormDisplayMode.TabItem));
            });
            window.updateSessionStatus("1.2", "Local", "Theo", "Admin", "el-GR");
            window.show();
            assertTrue(events.isEmpty());
            return null;
        });
        awaitFx(() -> content != null && content.isSetupDone(), "Mini CRM navigation");
    }
    /** Reads one label from the loaded layout. */
    private String label(String id) {
        return ((Label) window.getScene().lookup("#" + id)).getText();
    }
    /** Releases the stage even when an assertion fails. */
    @AfterEach
    void cleanup() throws Exception {
        onFx(() -> {
            if (window != null) {
                window.close();
            }
            Ui.setSupportedThemes(themes);
            Ui.applyTheme(Ui.DEFAULT_THEME);
            return null;
        });
    }

    //  ● Workspace
    /** Checks callback order, command availability, session labels, theme and cleanup. */
    @Test
    void connectsHost() throws Exception {
        open();
        onFx(() -> {
            assertEquals(List.of("Theme", "Navigation"), events);
            assertEquals("Mini CRM v1.2", label("lblApplication"));
            assertEquals("Local", label("lblConnection"));
            assertEquals("User: Theo", label("lblUser"));
            assertEquals("User Role: Admin", label("lblUserRole"));
            assertEquals("Language: el-GR", label("lblLanguage"));
            assertEquals("Ready", label("lblStatus"));
            window.updateSessionStatus("1.2", "Remote", "Guest", " ", "en-US");
            assertEquals("", label("lblUserRole"));
            window.setThemeSelection("Forest");
            assertEquals("Forest", ((ComboBox<?>) window.getScene().lookup("#cboTheme")).getValue());
            assertTrue(window.getScene().getStylesheets().stream().anyMatch(url -> url.endsWith("/forest.css")));
            var bar = (ToolBar) window.getScene().lookup("#pnlToolBar");
            var btnOpen = (ButtonBase) bar.getItems().getFirst();
            var btnToggle = (ButtonBase) bar.getItems().getLast();
            btnOpen.fire();
            allowed.set(true);
            btnOpen.fire();
            btnToggle.fire();
            assertEquals(List.of("Theme", "Navigation", "Open", "Logging"), events);
            window.close();
            assertTrue(sidebar.isDisposed());
            assertTrue(content.isDisposed());
            assertFalse(LogBox.isInitialized());
            assertTrue(bar.getItems().isEmpty());
            btnOpen.fire();
            btnToggle.fire();
            assertEquals(4, events.size());
            return null;
        });
    }
    /** Restores the actual pane sizes and log contents after a resize while hidden. */
    @Test
    void restoresPanes() throws Exception {
        open();
        var sizes = onFx(() -> {
            var body = (SplitPane) window.getScene().lookup("#pnlBody");
            var right = (SplitPane) window.getScene().lookup("#pnlRight");
            body.setDividerPosition(0, 0.30);
            right.setDividerPosition(0, 0.73);
            window.getScene().getRoot().layout();
            var log = (TextArea) right.getItems().getLast();
            assertFalse(log.isEditable());
            assertTrue(log.getText().contains("Application Started."));
            double width = sidebar.parentTabControl().getWidth();
            double height = log.getHeight();
            window.toggleLog();
            window.toggleLeftSidebar();
            assertEquals(1, body.getItems().size());
            assertEquals(1, right.getItems().size());
            LogBox.appendLine("While hidden");
            var scene = window.getScene();
            double oldWidth = scene.getWidth();
            double oldHeight = scene.getHeight();
            window.setWidth(window.getWidth() + 110);
            window.setHeight(window.getHeight() + 70);
            return new double[]{width, height, oldWidth, oldHeight};
        });
        awaitFx(() -> window.getScene().getWidth() > sizes[2] && window.getScene().getHeight() > sizes[3], "Stage resize");
        onFx(() -> {
            window.toggleLeftSidebar();
            window.toggleLog();
            window.getScene().getRoot().layout();
            return null;
        });
        onFx(() -> {
            var log = (TextArea) window.getScene().lookup("#edtLog");
            assertTrue(log.getText().contains("While hidden"));
            assertFalse(sidebar.isDisposed());
            assertEquals(sizes[0], sidebar.parentTabControl().getWidth(), 3);
            assertEquals(sizes[1], log.getHeight(), 3);
            window.toggleLeftSidebar();
            window.close();
            assertTrue(sidebar.isDisposed());
            return null;
        });
    }
    /** Closing before the queued startup runs must leave an existing log owner intact. */
    @Test
    void cancelsPendingStartup() throws Exception {
        try {
            onFx(() -> {
                LogBox.initialize(new TextArea());
                window = new MainWindow();
                window.configureUi(List.of(), name -> true, name -> CompletableFuture.completedStage(null),
                        selector -> events.add("Theme"), (side, main) -> events.add("Navigation"));
                window.show();
                window.close();
                return null;
            });
            onFx(() -> {
                assertTrue(events.isEmpty());
                assertTrue(LogBox.isInitialized());
                return null;
            });
        } finally {
            onFx(() -> {
                LogBox.shutdown();
                return null;
            });
        }
    }
}
