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
import java.time.LocalDateTime;
import java.util.concurrent.TimeUnit;

import javafx.application.Platform;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.SplitPane;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.stage.Stage;
import javafx.stage.Window;
import notes.App;
import notes.apphost.AppHost;
import notes.data.NotesDataModule;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tripous.SysConfig;
import tripous.data.DataRegistry;
import tripous.desktop.fx.AppFormDialog;
import tripous.desktop.fx.DataForm;
import tripous.desktop.fx.DataFormAction;
import tripous.desktop.fx.MessageBox;
import tripous.desktop.fx.Ui;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises real Notes launches without sharing application registries with other tests. */
class NotesDemoTest {
    //  ● Process isolation
    /** Runs the demo in a fresh JVM with an isolated application folder. */
    private void launch(Path folder, String scenario) throws Exception {
        var process = new ProcessBuilder(Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                "--enable-native-access=ALL-UNNAMED", "-cp", System.getProperty("java.class.path"),
                Session.class.getName(), folder.toString(), scenario).inheritIO().start();
        try {
            assertTrue(process.waitFor(40, TimeUnit.SECONDS), scenario);
            assertEquals(0, process.exitValue(), scenario);
        } finally {
            process.destroyForcibly();
        }
    }

    //  ● Scenarios
    /** Creates the database, saves a note and verifies it in a second application session. */
    @Test
    void notes(@TempDir Path folder) throws Exception {
        launch(folder, "first");
        assertTrue(Files.exists(folder.resolve("DbConnections.json")));
        assertTrue(Files.size(folder.resolve("notes.db3")) > 0);
        String saved = StartupConnections.addReport(folder);
        launch(folder, "restart");
        assertEquals(saved, Files.readString(folder.resolve("DbConnections.json")));
    }
    /** A configuration error must leave no empty workspace behind. */
    @Test
    void startupError(@TempDir Path folder) throws Exception {
        Files.writeString(folder.resolve("DbConnections.json"), "{");
        launch(folder, "error");
        assertFalse(Files.exists(folder.resolve("notes.db3")));
    }

    /** Drives a single application session on the real JavaFX thread. */
    public static final class Session {
        //  ● Windows
        /** Waits for the requested stage before continuing. */
        private static <T extends Stage> T window(Class<T> type) throws Exception {
            FxTest.awaitFx(() -> Window.getWindows().stream().anyMatch(type::isInstance), type.getName());
            return FxTest.onFx(() -> Window.getWindows().stream().filter(type::isInstance)
                    .map(type::cast).findFirst().orElseThrow());
        }
        /** Checks the owner and contents of an early message. */
        private static void notice(String expected) throws Exception {
            var dialog = window(MessageBox.class);
            FxTest.onFx(() -> {
                assertSame(AppHost.startupMainWindow(), dialog.getOwner());
                var text = ((TextArea) dialog.getScene().lookup(".text-area")).getText();
                assertEquals(expected == null ? "Error" : "Information", dialog.getTitle());
                assertFalse(text.isBlank());
                if (expected != null) {
                    assertTrue(text.contains(expected), text);
                }
                dialog.close();
                return null;
            });
        }
        /** Uses the generated item controls, including the memo and integer-backed flag. */
        private static void insert(DataForm form) {
            form.execute(DataFormAction.Insert).toCompletableFuture().join();
            var fields = form.itemPage().context().topTableUiInfo().fieldList();
            for (var field : fields) {
                switch (field.fieldName()) {
                    case "Title" -> ((TextField) field.control()).setText("First note");
                    case "Body" -> ((TextArea) field.control()).setText("Line one\nLine two");
                    case "IsPinned" -> ((CheckBox) field.control()).fire();
                }
            }
            form.execute(DataFormAction.Save).toCompletableFuture().join();
            assertFalse(form.module().hasChanges());
            assertEquals(form.currentRow().get("CreatedAt"), form.currentRow().get("UpdatedAt"));
            form.execute(DataFormAction.List).toCompletableFuture().join();
        }
        /** Verifies persistent data, both filters, timestamps, pin ordering and deletion. */
        private static void checkData() throws Exception {
            try (var module = DataRegistry.createModule("Note")) {
                var select = module.moduleDef().selectList().get(0);
                assertEquals(1, module.listSelect(select));
                var id = module.listTable().rows().getFirst().get("Id");
                assertTrue(module.edit(id));
                var row = module.currentRow();
                assertEquals("First note", row.get("Title"));
                assertEquals("Line one\nLine two", row.get("Body"));
                assertEquals(1, ((Number) row.get("IsPinned")).intValue());
                var created = (LocalDateTime) row.get("CreatedAt");
                assertTrue(((LocalDateTime) row.get("UpdatedAt")).isAfter(created));
                row.set("Title", "Edited note");
                module.commit(false);
                module.insert();
                module.currentRow().set("Title", "Second");
                var second = module.commit(false);
                AppHost.store().execSql("update Note set IsPinned=-1 where Title='Edited note'");
                assertEquals(2, module.listSelect(select));
                assertEquals(id, module.listTable().rows().getFirst().get("Id"));
                var filters = module.getListFilterDefinitions(select);
                filters.get("Title").setValue("dited");
                filters.get("CreatedAt").setValue(created.minusDays(1)).setValue2(created.plusDays(1));
                assertEquals(1, module.listSelect(select, filters));
                filters.get("CreatedAt").setValue2(created.minusHours(1));
                assertEquals(0, module.listSelect(select, filters));
                module.delete(id);
                module.delete(second);
                assertEquals(0, module.listSelect(select));
            }
        }
        /** Checks page reuse and the independently owned modal form. */
        private static void workspace(boolean first) throws Exception {
            var main = window(notes.MainWindow.class);
            FxTest.awaitFx(() -> AppHost.contentHandler() != null
                    && AppHost.contentHandler().findAppForm("Note") instanceof DataForm form
                    && form.isFormInitialized(), "Notes tab");
            FxTest.onFx(() -> {
                assertFalse(AppHost.startupMainWindow().isShowing());
                assertNull(main.getOwner());
                assertSame(main, Ui.mainWindow());
                assertEquals(1, AppHost.sideBarHandler().pager().getTabs().size());
                var form = (DataForm) AppHost.contentHandler().findAppForm("Note");
                assertInstanceOf(NotesDataModule.class, form.module());
                AppHost.executeAsync("Notes").toCompletableFuture().join();
                assertSame(form, AppHost.contentHandler().findAppForm("Note"));
                var right = (SplitPane) main.getScene().lookup("#pnlRight");
                AppHost.executeAsync("ToggleLog").toCompletableFuture().join();
                assertEquals(1, right.getItems().size());
                AppHost.executeAsync("ToggleLog").toCompletableFuture().join();
                assertEquals(2, right.getItems().size());
                var theme = (ComboBox<?>) main.getScene().lookup("#cboTheme");
                if (first) {
                    assertEquals("Dark", theme.getValue());
                    theme.getSelectionModel().select(theme.getItems().indexOf("Forest"));
                    insert(form);
                } else {
                    assertEquals("Forest", theme.getValue());
                    checkData();
                }
                return null;
            });
            var modal = FxTest.onFx(() -> AppHost.executeAsync("Notes Modal"));
            var dialog = window(AppFormDialog.class);
            FxTest.onFx(() -> {
                assertSame(main, dialog.getOwner());
                assertEquals("Note", dialog.context().formId());
                dialog.close();
                return null;
            });
            modal.toCompletableFuture().get(10, TimeUnit.SECONDS);
            FxTest.onFx(() -> {
                AppHost.executeAsync("Exit").toCompletableFuture().join();
                assertFalse(main.isShowing());
                return null;
            });
        }

        //  ● Entry point
        /** Starts the application with an explicit temporary folder and reports child failures. */
        public static void main(String[] args) {
            try {
                SysConfig.setAppFolderPath(Path.of(args[0]));
                Platform.startup(() -> Platform.setImplicitExit(false));
                var app = new App();
                FxTest.onFx(() -> {
                    app.start(new Stage());
                    return null;
                });
                if (args[1].equals("error")) {
                    notice(null);
                    FxTest.awaitFx(() -> Window.getWindows().isEmpty(), "Startup error closure");
                    assertNull(AppHost.mainWindow());
                } else {
                    boolean first = args[1].equals("first");
                    if (first) {
                        notice("default SQLite connection");
                        notice("An empty database has been created.");
                    }
                    workspace(first);
                }
                FxTest.onFx(() -> {
                    app.stop();
                    return null;
                });
                Platform.exit();
            } catch (Throwable failure) {
                failure.printStackTrace();
                System.exit(1);
            }
        }
    }
}
