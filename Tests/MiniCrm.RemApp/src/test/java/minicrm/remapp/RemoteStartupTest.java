/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package minicrm.remapp;

import java.io.IOException;
import java.lang.reflect.Type;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.file.Files;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;
import javax.net.ssl.SSLContext;

import jakarta.servlet.Filter;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletRequest;
import jakarta.servlet.ServletResponse;
import jakarta.servlet.http.HttpServletRequest;
import javafx.application.Platform;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.TabPane;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableView;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.TreeView;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.stage.Stage;
import javafx.stage.Window;
import javafx.stage.WindowEvent;
import minicrm.desktop.MainWindow;
import minicrm.remapp.apphost.AppHost;
import minicrm.remclient.WebApiClient;
import minicrm.webapi.ApiTestHost;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.core.MethodParameter;
import org.springframework.http.HttpInputMessage;
import org.springframework.http.HttpStatus;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.method.annotation.RequestBodyAdviceAdapter;
import tripous.CommandDef;
import tripous.Json;
import tripous.Texts;
import tripous.StartupStep;
import tripous.SysConfig;
import tripous.data.DataRegistry;
import tripous.data.DataRow;
import tripous.data.Db;
import tripous.data.DbConfig;
import tripous.data.SqlStore;
import tripous.desktop.fx.*;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises the remote startup dialogs on a private HTTPS host with disposable settings. */
class RemoteStartupTest extends ApiTestHost {
    /** Counts revocation requests without changing the server response. */
    static final class LogoutCounter implements Filter {
        final AtomicInteger count = new AtomicInteger();

        //  ● Requests
        /** Passes every request through to the real endpoint. */
        @Override
        public void doFilter(ServletRequest request, ServletResponse response, FilterChain chain)
                throws IOException, ServletException {
            if (((HttpServletRequest) request).getRequestURI().equals("/api/logout"))
                count.incrementAndGet();
            chain.doFilter(request, response);
        }
    }

    /** Delays or rejects selected reads on the isolated test server. */
    @ControllerAdvice
    static class ReadFailure extends RequestBodyAdviceAdapter {
        volatile boolean reject;
        volatile String delayed;
        volatile CompletableFuture<Void> entered = new CompletableFuture<>();
        volatile CompletableFuture<Void> release = new CompletableFuture<>();

        //  ● Request interception
        /** Limits inspection to the operations endpoint. */
        @Override
        public boolean supports(MethodParameter parameter, Type type, Class<? extends HttpMessageConverter<?>> converter) {
            return parameter.getMethod() != null && "operations".equals(parameter.getMethod().getName());
        }
        /** Leaves all write requests and their responses untouched. */
        @Override
        public Object afterBodyRead(Object body, HttpInputMessage input, MethodParameter parameter, Type type,
                                    Class<? extends HttpMessageConverter<?>> converter) {
            if (body instanceof byte[] bytes && Json.deserialize(
                    new String(bytes, java.nio.charset.StandardCharsets.UTF_8), Object.class) instanceof java.util.Map<?, ?> map) {
                Object operation = map.get("OperationName");
                if (operation instanceof String name && name.equals(delayed)) {
                    entered.complete(null);
                    release.orTimeout(10, TimeUnit.SECONDS).join();
                    throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE);
                }
                if (reject && "App.GetStringResources".equals(operation))
                    throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE);
            }
            return body;
        }
    }

    //  ● JavaFX fixture
    /** Makes assertions and control changes on the JavaFX thread. */
    private static <T> T fx(Callable<T> action) throws Exception {
        var task = new FutureTask<>(action);
        Platform.runLater(task);
        return task.get(10, TimeUnit.SECONDS);
    }
    /** Waits for the next dialog without blocking JavaFX. */
    private static <T> T until(Supplier<T> check) throws Exception {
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
    private static <T extends Stage> T window(Class<T> type) throws Exception {
        return until(() -> Window.getWindows().stream().filter(type::isInstance).map(type::cast)
                .filter(Stage::isShowing)
                .filter(stage -> !(stage instanceof DialogWindow) || stage.getScene().getRoot().lookupAll(".button")
                        .stream().anyMatch(node -> node instanceof Button button && button.isDefaultButton()
                                && !button.isDisabled()))
                .findFirst().orElse(null));
    }
    /** Fires the requested built-in dialog action. */
    private static void press(Stage stage, String text) {
        stage.getScene().getRoot().lookupAll(".button").stream().filter(Button.class::isInstance)
                .map(Button.class::cast).filter(button -> text.equals(button.getText())).findFirst().orElseThrow().fire();
    }
    /** Locates an account editor by the label associated with it. */
    private static TextField editor(Stage stage, String caption) {
        return stage.getScene().getRoot().lookupAll(".label").stream().map(Label.class::cast)
                .filter(label -> caption.equals(label.getText())).map(Label::getLabelFor)
                .map(TextField.class::cast).findFirst().orElseThrow();
    }
    /** Opens the startup owner without launching a second JavaFX runtime. */
    private static void start(App app) throws Exception {
        fx(() -> {
            app.start(new Stage());
            assertInstanceOf(StartupMainWindow.class, Ui.mainWindow());
            return null;
        });
    }
    /** Requests normal close and checks that logout reached the server first. */
    private static void close(App app, String user, boolean discard) throws Exception {
        var main = window(MainWindow.class);
        fx(() -> {
            assertSame(main, Ui.mainWindow());
            assertTrue(main.getTitle().contains(user));
            main.fireEvent(new WindowEvent(main, WindowEvent.WINDOW_CLOSE_REQUEST));
            return null;
        });
        if (discard) {
            var confirm = window(MessageBox.class);
            fx(() -> {
                press(confirm, "Yes");
                return null;
            });
        }
        until(() -> main.isShowing() ? null : Boolean.TRUE);
        var store = new SqlStore(Db.getDefaultConnectionInfo());
        assertEquals(0, store.integerResult("select count(*) from AppUserSession where RevokedAt is null", -1));
        fx(() -> {
            app.stop();
            return null;
        });
    }

    //  ● Workspace
    /** Executes a leaf using the real sidebar toolbar. */
    @SuppressWarnings("unchecked")
    private static void select(MainWindow main, String name) {
        var tree = (TreeView<CommandDef>) main.getScene().lookup(".tree-view");
        var groups = tree.getRoot().getChildren();
        assertEquals("CRM", groups.getLast().getValue().name());
        var item = groups.stream().flatMap(group -> group.getChildren().stream())
                .filter(row -> name.equals(row.getValue().name())).findFirst().orElseThrow();
        item.getParent().setExpanded(true);
        tree.getSelectionModel().select(item);
        main.getScene().lookup("#pagerSideBar").lookupAll(".button").stream()
                .filter(node -> node instanceof Button button && button.getTooltip() != null
                        && "Execute".equals(button.getTooltip().getText()))
                .map(Button.class::cast).findFirst().orElseThrow().fire();
    }
    /** Waits for the toolbar selection and the applied JavaFX palette to agree. */
    private static ComboBox<?> theme(MainWindow main, String name) throws Exception {
        return until(() -> main.getScene().lookup("#cboTheme") instanceof ComboBox<?> selector
                && name.equals(selector.getValue()) && !selector.isDisabled()
                && main.getScene().getStylesheets().getFirst().endsWith("/" + name.toLowerCase(java.util.Locale.ROOT) + ".css")
                ? selector : null);
    }
    /** Changes the next address independently of the current HTTP session. */
    private void nextServer(ConfigDialog dialog, String address) throws Exception {
        fx(() -> {
            press(dialog, "Web API Address");
            return null;
        });
        var prompt = window(InputBox.class);
        fx(() -> {
            ((TextField) prompt.getScene().lookup(".text-field")).setText(address);
            press(prompt, "OK");
            return null;
        });
        var message = window(MessageBox.class);
        assertTrue(Files.readString(folder.resolve("connection.json")).contains(address));
        fx(() -> {
            press(message, "Close");
            return null;
        });
        window(ConfigDialog.class);
    }
    /** Waits for the editor to be attached and matches the literal setting ID, including its dot. */
    @SuppressWarnings("unchecked")
    private static ComboBox<String> themeEditor(ConfigDialog dialog) throws Exception {
        return until(() -> (ComboBox<String>) dialog.getScene().getRoot().lookupAll(".combo-box").stream()
                .filter(node -> Ui.THEME.equals(node.getId())).findFirst().orElse(null));
    }
    /** Verifies toolbar persistence, rejection, the JSON dialog and separate connection preferences. */
    @SuppressWarnings("unchecked")
    private void settings(String address, ReadFailure failure) throws Exception {
        var main = window(MainWindow.class);
        var selector = (ComboBox<String>) theme(main, "Dark");
        fx(() -> {
            selector.setValue("Forest");
            assertTrue(selector.isDisabled());
            return null;
        });
        theme(main, "Forest");
        fx(() -> {
            selector.setValue("Unknown");
            return null;
        });
        var error = window(MessageBox.class);
        fx(() -> {
            assertEquals("Forest", selector.getValue());
            press(error, "Close");
            return null;
        });
        theme(main, "Forest");
        fx(() -> {
            select(main, "ApplicationSettings");
            return null;
        });
        var dialog = window(ConfigDialog.class);
        var editor = themeEditor(dialog);
        fx(() -> {
            assertEquals("Forest", editor.getValue());
            editor.setValue("Invalid");
            press(dialog, "OK");
            return null;
        });
        until(() -> dialog.getScene().getRoot().lookupAll(".label").stream()
                .anyMatch(node -> node instanceof Label label && "Invalid theme.".equals(label.getText()))
                ? Boolean.TRUE : null);
        fx(() -> {
            assertTrue(dialog.isShowing());
            assertEquals("Forest", selector.getValue());
            editor.setValue("Coffee");
            return null;
        });
        nextServer(dialog, address + "next/");
        fx(() -> {
            press(dialog, "OK");
            return null;
        });
        until(() -> dialog.isShowing() ? null : Boolean.TRUE);
        theme(main, "Coffee");
        fx(() -> {
            select(main, "ApplicationSettings");
            return null;
        });
        var reopened = window(ConfigDialog.class);
        nextServer(reopened, address);
        var preference = themeEditor(reopened);
        failure.delayed = "Settings.Load";
        try {
            fx(() -> {
                preference.setValue("Forest");
                press(reopened, "OK");
                return null;
            });
            failure.entered.get(10, TimeUnit.SECONDS);
            assertFalse(fx(reopened::isShowing));
        } finally {
            failure.delayed = null;
            failure.release.complete(null);
        }
        var notice = window(MessageBox.class);
        fx(() -> {
            assertTrue(((TextArea) notice.getScene().lookup(".text-area")).getText().contains("Settings saved"));
            press(notice, "Close");
            return null;
        });
        theme(main, "Coffee");
        fx(() -> {
            select(main, "ApplicationSettings");
            return null;
        });
        var saved = window(ConfigDialog.class);
        var choice = themeEditor(saved);
        fx(() -> {
            assertEquals("Forest", choice.getValue());
            choice.setValue("Coffee");
            press(saved, "OK");
            return null;
        });
        theme(main, "Coffee");
    }
    /** Declines exit with a pending numeric edit that has not reached the remote source. */
    private static void declineExit(MainWindow main, TabPane pager) throws Exception {
        var form = fx(() -> {
            select(main, "ActivityType");
            return (DataForm) pager.getSelectionModel().getSelectedItem().getContent();
        });
        fx(() -> form.execute(DataFormAction.Edit)).toCompletableFuture().get(10, TimeUnit.SECONDS);
        var edt = fx(() -> (TextField) form.itemPage().itemBinder().fieldBindings().stream()
                .filter(binding -> binding.fieldName().equals("DisplayOrder")).findFirst().orElseThrow().control());
        for (String draft : new String[] {"invalid", "987"}) {
            fx(() -> {
                edt.requestFocus();
                edt.setText(draft);
                assertFalse(form.dataFormContext().dataSource().hasChanges());
                if (draft.equals("invalid"))
                    select(main, "Logout");
                else
                    main.fireEvent(new WindowEvent(main, WindowEvent.WINDOW_CLOSE_REQUEST));
                return null;
            });
            var question = window(MessageBox.class);
            fx(() -> {
                assertEquals(1, Window.getWindows().stream().filter(MessageBox.class::isInstance).count());
                press(question, "No");
                return null;
            });
            until(() -> edt.isFocused() ? Boolean.TRUE : null);
            assertEquals(draft, fx(edt::getText));
            assertFalse(fx(() -> form.dataFormContext().dataSource().hasChanges()));
            assertEquals(1, new SqlStore(Db.getDefaultConnectionInfo()).integerResult(
                    "select count(*) from AppUserSession where RevokedAt is null", -1));
        }
    }
    /** Checks duplicate suppression, session bindings, references and server diagnostics. */
    private static void workspace() throws Exception {
        var main = window(MainWindow.class);
        until(() -> main.getScene().lookup(".tree-view") instanceof TreeView<?> tree
                && !tree.getRoot().getChildren().isEmpty() ? tree : null);
        var pager = fx(() -> {
            select(main, "Customer");
            select(main, "Customer");
            return (TabPane) main.getScene().lookup("#pagerContent");
        });
        var form = until(() -> !pager.getTabs().isEmpty() && pager.getTabs().getFirst().getContent()
                instanceof DataForm data && data.isInListState() ? data : null);
        var reference = fx(() -> {
            assertEquals(1, pager.getTabs().size());
            var context = form.dataFormContext();
            assertInstanceOf(RemoteFormDataModule.class, context.dataSource());
            var registry = assertInstanceOf(DesktopSessionRegistry.class, context.registryFinder());
            assertSame(registry.findModule("Customer"), form.moduleDef());
            assertEquals(ItemStructureFactBoxControl.class.getName(),
                    form.moduleDef().factBoxes().get("Structure").desktopControlClassName());
            return context.referenceDataSourceFactory().apply("Contact");
        });
        assertInstanceOf(RemoteFormDataModule.class, reference.toCompletableFuture().get(10, TimeUnit.SECONDS));
        for (String name : new String[] {"Activity", "Contact", "ActivityType", "SysNumberSeries", "SysLang", "SysLog"}) {
            fx(() -> {
                select(main, name);
                return null;
            });
            until(() -> pager.getSelectionModel().getSelectedItem().getContent() instanceof DataForm selected
                    && selected.formDef().name().equals(name) && selected.isInListState() ? selected : null);
        }
        declineExit(main, pager);
        fx(() -> {
            assertEquals(7, pager.getTabs().size());
            select(main, "Customer");
            assertSame(form, pager.getSelectionModel().getSelectedItem().getContent());
            return null;
        });
        fx(() -> form.execute(DataFormAction.Insert)).toCompletableFuture().get(10, TimeUnit.SECONDS);
        fx(() -> {
            assertEquals(DataFormState.Insert, form.formState());
            assertTrue(form.itemPage().hasFactBoxPane());
            select(main, "ConnectionInfo");
            return null;
        });
        var info = until(() -> Window.getWindows().stream().filter(DbConnectionEditDialog.class::isInstance)
                .map(DbConnectionEditDialog.class::cast).findFirst().orElse(null));
        fx(() -> {
            press(info, "Close");
            return null;
        });
        for (boolean enabled : new boolean[] {true, false}) {
            fx(() -> {
                main.getScene().lookup("#pnlToolBar").lookupAll(".toggle-button").stream()
                        .filter(node -> node.getUserData() instanceof CommandDef command && "LogSql".equals(command.name()))
                        .map(ToggleButton.class::cast).findFirst().orElseThrow().fire();
                return null;
            });
            until(() -> AppHost.api().includeSqlLog() == enabled ? Boolean.TRUE : null);
        }
    }

    //  ● Translations
    /** Invokes a visible translation toolbar action. */
    private static void translationAction(ResourceTranslationsForm form, String name) {
        form.lookupAll(".button").stream().filter(Button.class::isInstance).map(Button.class::cast)
                .filter(button -> button.getTooltip() != null && name.equals(button.getTooltip().getText()))
                .findFirst().orElseThrow().fire();
    }
    /** Commits through the inline editor rather than mutating the bound row. */
    private static void editCell(TableView<DataRow> grid, String text) {
        grid.applyCss();
        grid.layout();
        var column = grid.getVisibleLeafColumn(2);
        int index = grid.getSelectionModel().getSelectedIndex();
        grid.getSelectionModel().clearAndSelect(index, column);
        grid.edit(index, column);
        var cell = grid.lookupAll(".table-cell").stream().filter(node -> node instanceof TableCell<?, ?> item
                && item.isEditing() && item.getTableColumn() == column).findFirst().orElseThrow();
        var editor = (TextField) cell.lookup(".text-field");
        editor.setText(text);
        editor.fireEvent(new KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.ENTER, false, false, false, false));
    }
    /** Checks the separate reload notice after the form accepted the write. */
    private static void notice(Runnable check) throws Exception {
        var message = window(MessageBox.class);
        fx(() -> {
            assertTrue(((TextArea) message.getScene().lookup(".text-area")).getText().contains("change was saved"));
            check.run();
            press(message, "Close");
            return null;
        });
        until(() -> message.isShowing() ? null : Boolean.TRUE);
    }
    /** Confirms the toolbar command to delete a resource in every language. */
    private static void deleteTranslation(ResourceTranslationsForm form) throws Exception {
        fx(() -> {
            translationAction(form, "Delete Resource");
            return null;
        });
        var confirm = window(MessageBox.class);
        fx(() -> {
            press(confirm, "Yes");
            return null;
        });
        until(() -> confirm.isShowing() ? null : Boolean.TRUE);
    }
    /** Verifies genuine rejected writes keep both the stored and displayed translation. */
    private static void rejectedWrites(ResourceTranslationsForm form, TableView<DataRow> grid, DataRow row,
                                       String column, SqlStore store, String table, String query) throws Exception {
        var localizer = Texts.current();
        for (String action : new String[] {"UPDATE", "DELETE"}) {
            store.execSql("create trigger RejectTranslation before " + action + " on " + table
                    + " begin select raise(abort, 'Rejected test write'); end");
            try {
                if (action.equals("UPDATE")) {
                    fx(() -> {
                        editCell(grid, "Draft");
                        return null;
                    });
                } else {
                    deleteTranslation(form);
                }
                var message = window(MessageBox.class);
                fx(() -> {
                    assertEquals("Error", message.getTitle());
                    assertTrue(grid.getItems().contains(row));
                    assertEquals("Κατάλογος", row.get(column));
                    press(message, "Close");
                    return null;
                });
                if (action.equals("UPDATE")) {
                    var editor = until(() -> Window.getWindows().stream().filter(Stage.class::isInstance)
                            .map(Stage.class::cast).filter(stage -> "Edit Translation".equals(stage.getTitle()))
                            .findFirst().orElse(null));
                    fx(() -> {
                        assertTrue(editor.getScene().getRoot().lookupAll(".text-area").stream()
                                .anyMatch(node -> node instanceof TextArea area && "Draft".equals(area.getText())));
                        press(editor, "Cancel");
                        return null;
                    });
                }
                until(() -> grid.isDisabled() ? null : Boolean.TRUE);
                assertEquals("Κατάλογος", store.stringResult(query));
                assertSame(localizer, Texts.current());
            } finally {
                store.execSql("drop trigger RejectTranslation");
            }
        }
    }
    /** Exercises the Greek dictionary, a normal refresh and isolated HTTP failures after committed changes. */
    @SuppressWarnings("unchecked")
    private static void translations(ReadFailure failure) throws Exception {
        var main = window(MainWindow.class);
        assertEquals("Πελάτες", Texts.L("CUSTOMERS"));
        assertEquals("Fallback", Texts.L("CRM-EN", "Customers", "Fallback"));
        var form = fx(() -> {
            select(main, "StringResources");
            var pager = (TabPane) main.getScene().lookup("#pagerContent");
            return assertInstanceOf(ResourceTranslationsForm.class, pager.getSelectionModel().getSelectedItem().getContent());
        });
        var grid = fx(() -> (TableView<DataRow>) form.getCenter());
        var row = until(() -> grid.isDisabled() || grid.getItems() == null ? null : grid.getItems().stream()
                .filter(item -> "Customers".equals(item.get("ResKey"))).findFirst().orElse(null));
        String column = fx(() -> {
            grid.getSelectionModel().select(row);
            assertFalse(grid.getVisibleLeafColumn(0).isEditable());
            assertFalse(grid.getVisibleLeafColumn(1).isEditable());
            assertTrue(grid.getVisibleLeafColumn(2).isEditable());
            String name = grid.getVisibleLeafColumn(2).getId();
            assertEquals("CRM-EL", row.table().findColumn(name).extendedProperties().get("LanguageId"));
            assertEquals("Greek", row.table().findColumn(name).caption());
            editCell(grid, "Κατάλογος");
            return name;
        });
        until(() -> !grid.isDisabled() && "Κατάλογος".equals(row.get(column)) ? Boolean.TRUE : null);
        assertEquals("Κατάλογος", Texts.L("Customers"));
        var previous = Texts.current();
        var store = new SqlStore(Db.getDefaultConnectionInfo());
        String table = DbConfig.sysStrResTableName();
        String query = "select ResValue from " + table + " where LanguageId = 'CRM-EL' and ResKey = 'Customers'";
        rejectedWrites(form, grid, row, column, store, table, query);
        failure.reject = true;
        try {
            fx(() -> {
                editCell(grid, "Αλλαγή");
                return null;
            });
            notice(() -> assertEquals("Αλλαγή", row.get(column)));
            assertEquals("Αλλαγή", store.stringResult(query));
            assertSame(previous, Texts.current());
            fx(() -> {
                translationAction(form, "Edit Translation");
                return null;
            });
            var editor = until(() -> Window.getWindows().stream().filter(Stage.class::isInstance).map(Stage.class::cast)
                    .filter(stage -> "Edit Translation".equals(stage.getTitle())).findFirst().orElse(null));
            fx(() -> {
                editor.getScene().getRoot().lookupAll(".text-area").stream().map(TextArea.class::cast)
                        .filter(TextArea::isEditable).findFirst().orElseThrow().setText("Νέα\nτιμή");
                press(editor, "Save");
                return null;
            });
            notice(() -> {
                assertFalse(editor.isShowing());
                assertEquals("Νέα\nτιμή", row.get(column));
            });
            assertEquals("Νέα\nτιμή", store.stringResult(query));
            assertSame(previous, Texts.current());
            deleteTranslation(form);
            notice(() -> assertFalse(grid.getItems().contains(row)));
            assertEquals(0, store.integerResult("select count(*) from " + table + " where ResKey = 'Customers'", -1));
            assertSame(previous, Texts.current());
        } finally {
            failure.reject = false;
        }
    }

    //  ● Account administration
    /** Opens the real Home menu so the form rechecks the selected page and user. */
    private static void home(RemoteAppUsersForm form, String caption) {
        var button = form.lookupAll(".button").stream().filter(Button.class::isInstance).map(Button.class::cast)
                .filter(item -> item.getContextMenu() != null && item.getContextMenu().getItems().stream()
                        .anyMatch(command -> caption.equals(command.getText()))).findFirst().orElseThrow();
        button.fire();
        var menu = button.getContextMenu();
        var item = menu.getItems().stream().filter(command -> caption.equals(command.getText()))
                .findFirst().orElseThrow();
        assertFalse(item.isDisable());
        menu.hide();
        item.fire();
    }
    /** Submits an administrative reset or a personal password change. */
    private static void passwordDialog(String current, String replacement, boolean success) throws Exception {
        var prompt = window(ChangePasswordDialog.class);
        fx(() -> {
            if (current != null)
                editor(prompt, "Current Password").setText(current);
            editor(prompt, "New Password").setText(replacement);
            editor(prompt, "Confirm Password").setText(replacement);
            press(prompt, "OK");
            return null;
        });
        var result = window(MessageBox.class);
        fx(() -> {
            var text = ((TextArea) result.getScene().lookup(".text-area")).getText();
            assertEquals(success, "Password changed.".equals(text));
            assertFalse(text.contains(replacement));
            press(result, "Close");
            return null;
        });
        until(() -> result.isShowing() ? null : Boolean.TRUE);
    }
    /** Confirms server-side revocation while the other client still holds its access token. */
    private static void assertRevoked(WebApiClient probe) {
        var rejection = assertThrows(ExecutionException.class,
                () -> probe.getStartupInfo(true).toCompletableFuture().get(10, TimeUnit.SECONDS));
        assertTrue(rejection.getCause().getMessage().contains("HTTP 401"));
    }
    /** Creates and resets a profile through a remote form with no local DataModule. */
    private static String createAndReset(WebApiClient probe) throws Exception {
        var main = window(MainWindow.class);
        var pager = fx(() -> {
            select(main, "SysAppUsers");
            return (TabPane) main.getScene().lookup("#pagerContent");
        });
        var users = until(() -> pager.getSelectionModel().getSelectedItem().getContent() instanceof RemoteAppUsersForm form
                && form.isInListState() && form.canExecute(DataFormAction.Home) ? form : null);
        fx(() -> {
            assertNull(users.module());
            assertFalse(users.canExecute(DataFormAction.Insert));
            assertFalse(users.canExecute(DataFormAction.Delete));
            home(users, "Create User");
            return null;
        });
        String original = UUID.randomUUID().toString();
        var create = window(FirstRunDialog.class);
        fx(() -> {
            editor(create, "Full Name").setText("Regular User");
            editor(create, "User Name").setText("regular");
            editor(create, "Password").setText(original);
            editor(create, "Confirm Password").setText(original);
            press(create, "OK");
            return null;
        });
        var row = until(() -> users.canExecute(DataFormAction.Home)
                ? users.dataFormContext().dataSource().listTable().findRow("UserName", "regular") : null);
        assertTrue(probe.signInAsync("regular", original).toCompletableFuture().get(10, TimeUnit.SECONDS));
        fx(() -> {
            users.dataFormContext().dataSource().listTable().setCurrentRow(row);
            return users.execute(DataFormAction.Edit);
        }).toCompletableFuture().get(10, TimeUnit.SECONDS);
        fx(() -> {
            assertEquals("regular", users.currentRow().get("UserName"));
            home(users, "Change Password");
            return null;
        });
        String password = " " + UUID.randomUUID() + " ";
        passwordDialog(null, password, true);
        assertRevoked(probe);
        assertFalse(probe.signInAsync("regular", original).toCompletableFuture().get(10, TimeUnit.SECONDS));
        return password;
    }
    /** Confirms that a new session cannot inherit administrative commands or forms. */
    private static void regularWorkspace(App app, WebApiClient probe, LogoutCounter logouts) throws Exception {
        String password = createAndReset(probe);
        assertEquals(0, logouts.count.get());
        close(app, "tester", true);
        assertEquals(1, logouts.count.get());
        start(app);
        var login = window(LoginDialog.class);
        fx(() -> {
            editor(login, "User Name").setText("regular");
            editor(login, "Password").setText(password);
            press(login, "OK");
            return null;
        });
        var main = window(MainWindow.class);
        theme(main, "Dark");
        until(() -> main.getScene().lookup(".tree-view") instanceof TreeView<?> tree
                && !tree.getRoot().getChildren().isEmpty() ? tree : null);
        fx(() -> {
            var tree = (TreeView<?>) main.getScene().lookup(".tree-view");
            var names = tree.getRoot().getChildren().stream().flatMap(group -> group.getChildren().stream())
                    .map(item -> ((CommandDef) item.getValue()).name()).toList();
            assertTrue(names.contains("Customer"));
            assertFalse(names.contains("ConnectionInfo"));
            assertFalse(names.contains("SysLog"));
            assertFalse(names.contains("SysAppUsers"));
            assertFalse(names.contains("StringResources"));
            assertTrue(main.getScene().lookup("#pnlToolBar").lookupAll(".toggle-button").stream()
                    .noneMatch(node -> node.getUserData() instanceof CommandDef command && "LogSql".equals(command.name())));
            return null;
        });
        assertTrue(probe.signInAsync("regular", password).toCompletableFuture().get(10, TimeUnit.SECONDS));
        String replacement = UUID.randomUUID().toString();
        for (boolean valid : new boolean[] {false, true}) {
            fx(() -> {
                select(main, "ChangePassword");
                return null;
            });
            passwordDialog(valid ? password : password.trim(), replacement, valid);
            if (!valid)
                assertEquals(StartupStep.Ready, probe.getStartupInfo(true).toCompletableFuture().get(10, TimeUnit.SECONDS).step());
        }
        assertRevoked(probe);
        assertEquals(StartupStep.Ready,
                fx(AppHost::api).getStartupInfo(true).toCompletableFuture().get(10, TimeUnit.SECONDS).step());
        close(app, "regular", false);
        assertFalse(probe.signInAsync("regular", password).toCompletableFuture().get(10, TimeUnit.SECONDS));
        assertTrue(probe.signInAsync("regular", replacement).toCompletableFuture().get(10, TimeUnit.SECONDS));
        probe.signOutAsync().toCompletableFuture().get(10, TimeUnit.SECONDS);
    }
    /** Requires a complete signed-in session and checks revocation on initialization failure. */
    private static void failedStartup(App app, String password, String expected) throws Exception {
        start(app);
        var login = window(LoginDialog.class);
        fx(() -> {
            editor(login, "User Name").setText("tester");
            editor(login, "Password").setText(password);
            press(login, "OK");
            return null;
        });
        var error = window(MessageBox.class);
        fx(() -> {
            assertInstanceOf(StartupMainWindow.class, Ui.mainWindow());
            assertTrue(((TextArea) error.getScene().lookup(".text-area")).getText().contains(expected));
            press(error, "Close");
            return null;
        });
        until(() -> Window.getWindows().isEmpty() ? Boolean.TRUE : null);
        var store = new SqlStore(Db.getDefaultConnectionInfo());
        assertEquals(0, store.integerResult("select count(*) from AppUserSession where RevokedAt is null", -1));
        fx(() -> {
            app.stop();
            return null;
        });
        assertNull(Texts.current());
    }
    /** Cancels an authenticated startup while the registry request is still in flight. */
    private static void cancelStartup(App app, String password, ReadFailure failure) throws Exception {
        failure.entered = new CompletableFuture<>();
        failure.release = new CompletableFuture<>();
        failure.delayed = "App.GetDesktopRegistry";
        try {
            start(app);
            var login = window(LoginDialog.class);
            fx(() -> {
                editor(login, "User Name").setText("tester");
                editor(login, "Password").setText(password);
                press(login, "OK");
                return null;
            });
            failure.entered.get(10, TimeUnit.SECONDS);
            var store = new SqlStore(Db.getDefaultConnectionInfo());
            String sql = "select count(*) from AppUserSession where RevokedAt is null";
            assertEquals(1, store.integerResult(sql, -1));
            fx(() -> {
                assertInstanceOf(StartupMainWindow.class, Ui.mainWindow()).close();
                return null;
            });
            until(() -> AppHost.api() == null ? Boolean.TRUE : null);
            assertEquals(0, store.integerResult(sql, -1));
            assertTrue(fx(() -> Window.getWindows().isEmpty()));
            assertNull(Texts.current());
        } finally {
            failure.delayed = null;
            failure.release.complete(null);
            fx(() -> {
                app.stop();
                return null;
            });
        }
    }
    /** Breaks only the test server registry after its profile request succeeds. */
    private static void failedRegistry(App app, String password) throws Exception {
        var modules = DataRegistry.modules();
        int index = modules.indexOfName("Activity");
        var activity = modules.remove(index);
        try {
            failedStartup(app, password, "desktop registry");
        } finally {
            modules.add(index, activity);
        }
    }

    /** Blocks the suggested SQLite file once and retries with the same startup owner. */
    private void retryDatabaseSetup() throws Exception {
        var owner = window(StartupMainWindow.class);
        var database = window(DbConnectionEditDialog.class);
        var blocked = Files.createDirectory(folder.resolve("mini-crm.db3"));
        fx(() -> {
            press(database, "OK");
            return null;
        });
        var error = window(MessageBox.class);
        assertFalse(Files.exists(folder.resolve("mini-crm.db3.connections.json")));
        Files.delete(blocked);
        fx(() -> {
            assertEquals("Could not prepare the Mini CRM database on the API host.",
                    ((TextArea) error.getScene().lookup(".text-area")).getText());
            press(error, "Close");
            return null;
        });
        until(() -> !owner.isShowing() || Window.getWindows().stream().anyMatch(DbConnectionEditDialog.class::isInstance)
                ? Boolean.TRUE : null);
        assertTrue(fx(owner::isShowing), "Failed database setup closed the startup window");
        assertSame(owner, fx(Ui::mainWindow));
        assertNotSame(database, window(DbConnectionEditDialog.class));
    }

    //  ● Startup
    /** Drives installation, first sign-in, server selection, rejection, retry and normal logout. */
    @Test
    @Timeout(90)
    void startup() throws Exception {
        var path = folder.resolve("test.p12");
        var previous = SSLContext.getDefault();
        SSLContext.setDefault(tls(path));
        SysConfig.setAppFolderPath(folder);
        Platform.startup(() -> Platform.setImplicitExit(false));
        var application = host(path);
        application.addPrimarySources(Set.of(ReadFailure.class, LogoutCounter.class));
        try (var server = application.run()) {
            var address = "https://127.0.0.1:" + server.getEnvironment().getRequiredProperty("local.server.port") + "/";
            var app = new App();
            start(app);
            var prompt = window(InputBox.class);
            fx(() -> {
                ((TextField) prompt.getScene().lookup(".text-field")).setText(address + "missing/");
                press(prompt, "OK");
                return null;
            });
            var unavailable = window(MessageBox.class);
            fx(() -> {
                press(unavailable, "Close");
                return null;
            });
            var corrected = window(InputBox.class);
            fx(() -> {
                ((TextField) corrected.getScene().lookup(".text-field")).setText(address);
                press(corrected, "OK");
                return null;
            });
            retryDatabaseSetup();
            var database = window(DbConnectionEditDialog.class);
            fx(() -> {
                assertTrue(database.getScene().getRoot().lookupAll(".button").stream()
                        .noneMatch(node -> node instanceof Button button && "Test Connection".equals(button.getText())));
                press(database, "OK");
                return null;
            });
            String password = UUID.randomUUID().toString();
            var first = window(FirstRunDialog.class);
            assertFalse(Files.exists(folder.resolve("connection.json")));
            fx(() -> {
                editor(first, "Full Name").setText("First User");
                editor(first, "User Name").setText("tester");
                editor(first, "Password").setText(password);
                editor(first, "Confirm Password").setText(password);
                press(first, "OK");
                return null;
            });
            settings(address, server.getBean(ReadFailure.class));
            var store = new SqlStore(Db.getDefaultConnectionInfo());
            if (store.integerResult("select count(*) from ActivityType", -1) == 0)
                store.execSql("insert into ActivityType (Id, Name, DisplayOrder) values (1, 'Call', 10)");
            workspace();
            try (var http = HttpClient.newHttpClient()) {
                regularWorkspace(app, new WebApiClient(http, URI.create(address)), server.getBean(LogoutCounter.class));
            }
            assertTrue(Files.readString(folder.resolve("connection.json")).contains(address));

            start(app);
            var login = window(LoginDialog.class);
            fx(() -> {
                press(login, "Change Server");
                return null;
            });
            var change = window(InputBox.class);
            fx(() -> {
                assertEquals(address, ((TextField) change.getScene().lookup(".text-field")).getText());
                press(change, "OK");
                return null;
            });
            var attempt = window(LoginDialog.class);
            fx(() -> {
                editor(attempt, "User Name").setText("tester");
                editor(attempt, "Password").setText("wrong");
                press(attempt, "OK");
                return null;
            });
            until(() -> attempt.isShowing() ? null : Boolean.TRUE);
            var retry = window(LoginDialog.class);
            fx(() -> {
                assertNotSame(attempt, retry);
                assertEquals("tester", editor(retry, "User Name").getText());
                assertTrue(editor(retry, "Password").getText().isEmpty());
                editor(retry, "Password").setText(password);
                var languages = (ComboBox<?>) retry.getScene().lookup(".combo-box");
                languages.getSelectionModel().select(languages.getItems().indexOf("el-GR"));
                press(retry, "OK");
                return null;
            });
            theme(window(MainWindow.class), "Coffee");
            translations(server.getBean(ReadFailure.class));
            close(app, "tester", false);
            assertNull(Texts.current());
            assertEquals("el-GR", Files.readString(folder.resolve("LoginCulture.txt")));

            failedRegistry(app, password);
            var failure = server.getBean(ReadFailure.class);
            cancelStartup(app, password, failure);
            failure.reject = true;
            try {
                failedStartup(app, password, "session profile");
            } finally {
                failure.reject = false;
            }
            start(app);
            var restored = window(LoginDialog.class);
            fx(() -> {
                assertEquals("el-GR", ((ComboBox<?>) restored.getScene().lookup(".combo-box")).getValue());
                press(restored, "Cancel");
                return null;
            });
            until(() -> Window.getWindows().isEmpty() ? Boolean.TRUE : null);
            fx(() -> {
                app.stop();
                return null;
            });
        } finally {
            Platform.exit();
            SSLContext.setDefault(previous);
            SysConfig.setAppFolderPath(null);
        }
    }
}
