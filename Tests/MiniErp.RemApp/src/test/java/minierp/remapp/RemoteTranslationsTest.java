/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package minierp.remapp;

import java.net.URI;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import javax.net.ssl.SSLContext;

import javafx.application.Platform;
import javafx.scene.control.Button;
import javafx.scene.control.TabPane;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableView;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.stage.Stage;
import javafx.stage.Window;
import minierp.desktop.common.MainWindow;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import tripous.SysConfig;
import tripous.Texts;
import tripous.data.DataRow;
import tripous.data.Db;
import tripous.data.DbConfig;
import tripous.data.SqlStore;
import tripous.desktop.fx.*;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises remote translations against a disposable Mini ERP database. */
class RemoteTranslationsTest extends StartupFixture {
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
        var edtValue = (TextField) cell.lookup(".text-field");
        edtValue.setText(text);
        edtValue.fireEvent(new KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.ENTER, false, false, false, false));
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
        click(confirm, "Yes");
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
                        press(editor, Texts.L("Cancel"));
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
    private static void translations(MainWindow main, RemoteStartupTest.StartupOperations operations) throws Exception {
        var store = new SqlStore(Db.getDefaultConnectionInfo());
        String greek = store.stringResult("select Id from " + DbConfig.sysLangTableName() + " where Code='EL'");
        assertEquals("Ρυθμίσεις Εφαρμογής", Texts.L("APPLICATIONSETTINGS"));
        assertEquals("Fallback", Texts.L("en-US", "ApplicationSettings", "Fallback"));
        var form = fx(() -> {
            select(main, "StringResources");
            select(main, "StringResources");
            var pager = (TabPane) main.getScene().lookup("#pagerContent");
            assertEquals(1, pager.getTabs().size());
            return assertInstanceOf(ResourceTranslationsForm.class, pager.getSelectionModel().getSelectedItem().getContent());
        });
        var grid = fx(() -> (TableView<DataRow>) form.getCenter());
        var row = until(() -> grid.isDisabled() || grid.getItems() == null ? null : grid.getItems().stream()
                .filter(item -> "ApplicationSettings".equals(item.get("ResKey"))).findFirst().orElse(null));
        assertEquals(1, operations.names.stream().filter("App.ResourceTranslations.Load"::equals).count());
        fx(() -> {
            grid.getSelectionModel().select(row);
            grid.scrollTo(row);
            return null;
        });
        String column = fx(() -> {
            assertFalse(grid.getVisibleLeafColumn(0).isEditable());
            assertFalse(grid.getVisibleLeafColumn(1).isEditable());
            var colEnglish = row.table().findColumn(grid.getVisibleLeafColumn(1).getId());
            assertEquals("English", colEnglish.caption());
            assertTrue(colEnglish.readOnly());
            assertTrue(grid.getVisibleLeafColumn(2).isEditable());
            String name = grid.getVisibleLeafColumn(2).getId();
            assertEquals(greek, row.table().findColumn(name).extendedProperties().get("LanguageId"));
            assertEquals("Greek", row.table().findColumn(name).caption());
            editCell(grid, "Κατάλογος");
            return name;
        });
        until(() -> !grid.isDisabled() && "Κατάλογος".equals(row.get(column)) ? Boolean.TRUE : null);
        assertEquals("Κατάλογος", Texts.L("ApplicationSettings"));
        var previous = Texts.current();
        String table = DbConfig.sysStrResTableName();
        String query = "select ResValue from " + table + " where LanguageId = '" + greek + "' and ResKey = 'ApplicationSettings'";
        operations.names.clear();
        rejectedWrites(form, grid, row, column, store, table, query);
        assertEquals(List.of("App.ResourceTranslations.Save", "App.ResourceTranslations.Delete"),
                operations.names);
        operations.reject = "App.GetStringResources";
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
                press(editor, Texts.L("Save"));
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
            assertEquals(0, store.integerResult("select count(*) from " + table + " where ResKey = 'ApplicationSettings'", -1));
            assertSame(previous, Texts.current());
        } finally {
            operations.reject = null;
        }
        var second = fx(() -> grid.getItems().stream()
                .filter(item -> "ApplicationSettingsFailed".equals(item.get("ResKey"))).findFirst().orElseThrow());
        fx(() -> {
            grid.getSelectionModel().select(second);
            return null;
        });
        deleteTranslation(form);
        until(() -> !grid.isDisabled() && !grid.getItems().contains(second) ? Boolean.TRUE : null);
        assertEquals("Missing", Texts.L("ApplicationSettingsFailed", "Missing"));
        assertEquals("Missing", Texts.L("ApplicationSettings", "Missing"));
    }

    //  ● Session
    /** Runs the translation editor from the actual Greek desktop session. */
    @Test
    @Timeout(90)
    void workspace() throws Exception {
        var path = folder.resolve("test.p12");
        var previous = SSLContext.getDefault();
        SSLContext.setDefault(tls(path));
        SysConfig.setAppFolderPath(folder);
        Platform.startup(() -> Platform.setImplicitExit(false));
        String password = UUID.randomUUID().toString();
        var application = host(path);
        application.addPrimarySources(Set.of(RemoteStartupTest.StartupOperations.class));
        try (var server = application.run("--minierp.load-sample-data=true",
                "--minierp.connection-string=Data Source=" + folder.resolve("translations.db3"),
                "--minierp.bootstrap.user-name=tester", "--minierp.bootstrap.full-name=Test User",
                "--minierp.bootstrap.password=" + password)) {
            var root = URI.create("https://127.0.0.1:" + server.getEnvironment().getRequiredProperty("local.server.port") + "/");
            new RemoteConnectionSettings(root.toString()).save(root);
            var app = new App();
            var owner = start(app);
            login(window(LoginDialog.class), password, true);
            translations(ready(owner), server.getBean(RemoteStartupTest.StartupOperations.class));
            stop(app, owner);
        } finally {
            Platform.exit();
            SSLContext.setDefault(previous);
            SysConfig.setAppFolderPath(null);
        }
    }
}
