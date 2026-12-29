/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package minierp.remapp;

import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

import javafx.application.Platform;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.control.TreeView;
import javafx.stage.Stage;
import javafx.stage.Window;
import javafx.stage.WindowEvent;
import minierp.desktop.common.MainWindow;
import minierp.remapp.apphost.AppHost;
import minierp.webapi.ApiTestHost;
import tripous.CommandDef;
import tripous.Texts;
import tripous.desktop.fx.*;

import static org.junit.jupiter.api.Assertions.*;

/** Shared controls and session checks for isolated startup scenarios. */
abstract class StartupFixture extends ApiTestHost {
    //  ● JavaFX fixture
    /** Makes assertions and control changes on the JavaFX thread. */
    static <T> T fx(Callable<T> action) throws Exception {
        var task = new FutureTask<>(action);
        Platform.runLater(task);
        return task.get(10, TimeUnit.SECONDS);
    }
    /** Waits for the next dialog without blocking JavaFX. */
    static <T> T until(Supplier<T> check) throws Exception {
        long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(15);
        while (System.nanoTime() < end) {
            T value = fx(check::get);
            if (value != null)
                return value;
            Thread.sleep(25);
        }
        throw new AssertionError("Unexpected windows: " + fx(() -> Window.getWindows().stream()
                .map(window -> window.getClass().getSimpleName()).toList()));
    }
    /** Retrieves an open window by its concrete type. */
    static <T extends Stage> T window(Class<T> type) throws Exception {
        return until(() -> Window.getWindows().stream().filter(type::isInstance).map(type::cast)
                .filter(Stage::isShowing)
                .filter(stage -> !(stage instanceof DialogWindow) || stage.getScene().getRoot().lookupAll(".button")
                        .stream().anyMatch(node -> node instanceof Button button && button.isDefaultButton()
                                && !button.isDisabled()))
                .findFirst().orElse(null));
    }
    /** Fires the requested built-in dialog action. */
    static void press(Stage stage, String text) {
        stage.getScene().getRoot().lookupAll(".button").stream().filter(Button.class::isInstance)
                .map(Button.class::cast).filter(button -> text.equals(button.getText())).findFirst().orElseThrow().fire();
    }
    /** Starts with a separate owner and leaves JavaFX's primary stage unused. */
    static StartupMainWindow start(App app) throws Exception {
        return fx(() -> {
            var primary = new Stage();
            app.start(primary);
            assertFalse(primary.isShowing());
            return assertInstanceOf(StartupMainWindow.class, Ui.mainWindow());
        });
    }
    /** Checks the suggested address and submits the edited value. */
    static void submit(String expected, String next) throws Exception {
        var prompt = window(InputBox.class);
        fx(() -> {
            var edtAddress = (TextField) prompt.getScene().lookup(".text-field");
            assertEquals(expected, edtAddress.getText());
            edtAddress.setText(next);
            press(prompt, "OK");
            return null;
        });
    }
    /** Locates an account editor by the label associated with it. */
    static TextField editor(Stage stage, String caption) {
        return stage.getScene().getRoot().lookupAll(".label").stream().map(Label.class::cast)
                .filter(label -> caption.equals(label.getText())).map(Label::getLabelFor)
                .map(TextField.class::cast).findFirst().orElseThrow();
    }
    /** Presses a dialog button on JavaFX. */
    static void click(Stage stage, String text) throws Exception {
        fx(() -> {
            press(stage, text);
            return null;
        });
    }
    /** Supplies credentials and optionally selects the Greek session language. */
    static void login(LoginDialog dialog, String password, boolean greek) throws Exception {
        fx(() -> {
            editor(dialog, "User Name").setText("tester");
            editor(dialog, "Password").setText(password);
            if (greek) {
                var cboLanguage = (ComboBox<?>) dialog.getScene().lookup(".combo-box");
                assertTrue(cboLanguage.getItems().contains("el-GR"));
                cboLanguage.getSelectionModel().select(cboLanguage.getItems().indexOf("el-GR"));
            }
            press(dialog, "OK");
            return null;
        });
    }
    /** Waits for the startup handoff and the first populated command tree. */
    static MainWindow ready(StartupMainWindow owner) throws Exception {
        return until(() -> !owner.isShowing() && Ui.mainWindow() instanceof MainWindow main && main.isShowing()
                && main.getScene().lookup(".tree-view") instanceof TreeView<?> tree
                && tree.getRoot() != null && !tree.getRoot().getChildren().isEmpty() ? main : null);
    }
    /** Dispatches a command through the sidebar's Execute button. */
    @SuppressWarnings("unchecked")
    static void select(MainWindow main, String name) {
        var tree = (TreeView<CommandDef>) main.getScene().lookup(".tree-view");
        var item = tree.getRoot().getChildren().stream().flatMap(group -> group.getChildren().stream())
                .filter(row -> name.equals(row.getValue().name())).findFirst().orElseThrow();
        item.getParent().setExpanded(true);
        tree.getSelectionModel().select(item);
        main.getScene().lookup("#pagerSideBar").lookupAll(".button").stream()
                .filter(node -> node instanceof Button button && button.getTooltip() != null
                        && "Execute".equals(button.getTooltip().getText()))
                .map(Button.class::cast).findFirst().orElseThrow().fire();
    }
    /** Closes the owner and checks that no requests or prompts survive it. */
    static void stop(App app, StartupMainWindow owner) throws Exception {
        fx(() -> {
            if (Ui.mainWindow() instanceof MainWindow main)
                main.fireEvent(new WindowEvent(main, WindowEvent.WINDOW_CLOSE_REQUEST));
            else
                owner.close();
            return null;
        });
        until(() -> AppHost.api() == null ? Boolean.TRUE : null);
        fx(() -> {
            assertNull(Texts.current());
            app.stop();
            assertNull(Ui.mainWindow());
            return null;
        });
        until(() -> Window.getWindows().isEmpty() ? Boolean.TRUE : null);
    }
}
