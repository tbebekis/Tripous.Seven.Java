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
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.concurrent.TimeUnit;

import javafx.application.Platform;
import javafx.scene.control.ComboBox;
import javafx.scene.control.DatePicker;
import javafx.scene.control.SplitPane;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.stage.Stage;
import javafx.stage.Window;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import todo.App;
import todo.apphost.AppHost;
import todo.data.ToDoDataModule;
import tripous.SysConfig;
import tripous.data.Config;
import tripous.data.DataRegistry;
import tripous.data.Db;
import tripous.data.SqlFilterDef;
import tripous.data.SqlFilterDefs;
import tripous.data.TripousBusinessException;
import tripous.desktop.fx.AppFormDialog;
import tripous.desktop.fx.ConfigDialog;
import tripous.desktop.fx.DataForm;
import tripous.desktop.fx.DataFormAction;
import tripous.desktop.fx.DbConnectionEditDialog;
import tripous.desktop.fx.MessageBox;
import tripous.desktop.fx.Ui;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises real ToDo launches without sharing application registries with other tests. */
class ToDoDemoTest {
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
    /** Creates the database, saves a task and verifies it in a second application session. */
    @Test
    void todo(@TempDir Path folder) throws Exception {
        launch(folder, "first");
        assertTrue(Files.exists(folder.resolve("DbConnections.json")));
        assertTrue(Files.size(folder.resolve("todo.db3")) > 0);
        String saved = StartupConnections.addReport(folder);
        launch(folder, "restart");
        assertEquals(saved, Files.readString(folder.resolve("DbConnections.json")));
    }
    /** A configuration error must leave no empty workspace behind. */
    @Test
    void startupError(@TempDir Path folder) throws Exception {
        Files.writeString(folder.resolve("DbConnections.json"), "{");
        launch(folder, "error");
        assertFalse(Files.exists(folder.resolve("todo.db3")));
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
        /** Uses the generated item controls, including the memo and status lookup. */
        private static void insert(DataForm form) {
            form.execute(DataFormAction.Insert).toCompletableFuture().join();
            var fields = form.itemPage().context().topTableUiInfo().fieldList();
            for (var field : fields) {
                switch (field.fieldName()) {
                    case "Title" -> ((TextField) field.control()).setText("First task");
                    case "Description" -> ((TextArea) field.control()).setText("Line one\nLine two");
                    case "DueDate" -> ((DatePicker) field.control()).setValue(LocalDate.of(2026, 12, 17));
                    case "TodoStatusId" -> assertInstanceOf(ComboBox.class, field.control());
                }
            }
            form.execute(DataFormAction.Save).toCompletableFuture().join();
            assertFalse(form.module().hasChanges());
            assertEquals(form.currentRow().get("CreatedAt"), form.currentRow().get("UpdatedAt"));
            form.execute(DataFormAction.List).toCompletableFuture().join();
            assertEquals(LocalDate.of(2026, 12, 17).atStartOfDay(), form.listCurrentRow().get("DueDate"));
        }
        /** Exercises completion, reopening and the protection of referenced status rows. */
        private static void checkData() throws Exception {
            try (var module = DataRegistry.createModule("TodoTask");
                 var statuses = DataRegistry.createModule("TodoStatus")) {
                var select = module.moduleDef().selectList().getFirst();
                assertEquals(1, module.listSelect(select));
                var id = module.listTable().rows().getFirst().get("Id");
                assertTrue(module.edit(id));
                var row = module.currentRow();
                assertEquals("First task", row.get("Title"));
                assertEquals(LocalDate.of(2026, 12, 17), row.get("DueDate"));
                assertEquals("Line one\nLine two", row.get("Description"));
                assertEquals(1, row.get("Priority"));
                assertEquals(1, row.get("TodoStatusId"));
                assertTrue(row.isNull("CompletedAt"));
                row.set("TodoStatusId", 4);
                module.commit(true);
                var completed = (LocalDateTime) module.currentRow().get("CompletedAt");
                assertNotNull(completed);
                assertEquals(module.currentRow().get("UpdatedAt"), completed);
                assertTrue(statuses.edit(4));
                statuses.currentRow().set("IsDone", 0);
                var error = assertThrows(TripousBusinessException.class, () -> statuses.commit(false));
                assertTrue(error.getMessage().contains("Is Done"));
                statuses.cancel();
                assertTrue(statuses.edit(4));
                statuses.currentRow().set("Name", "Finished");
                statuses.commit(false);
                statuses.insert();
                statuses.currentRow().set("Name", "Deferred");
                statuses.currentRow().set("DisplayOrder", 50);
                assertTrue(((Number) statuses.commit(false)).intValue() > 4);
                assertTrue(statuses.edit(3));
                statuses.currentRow().set("IsDone", 1);
                statuses.currentRow().set("Name", "Cancelled");
                statuses.commit(false);
                module.currentRow().set("TodoStatusId", 3);
                module.commit(true);
                assertEquals(completed, module.currentRow().get("CompletedAt"));
                var definitions = module.getListFilterDefinitions(select);
                assertNull(definitions.get("IsDone").value());
                var filters = new SqlFilterDefs();
                filters.add((SqlFilterDef) definitions.get("Status").clone());
                filters.add((SqlFilterDef) definitions.get("IsDone").clone());
                filters.get("Status").setValue("ancell");
                filters.get("IsDone").setValue(true);
                assertEquals(1, module.listSelect(select, filters));
                filters.get("IsDone").setValue(false);
                assertEquals(0, module.listSelect(select, filters));
                assertTrue(module.edit(id));
                module.currentRow().set("TodoStatusId", 1);
                module.commit(true);
                assertTrue(module.currentRow().isNull("CompletedAt"));
                module.insert();
                assertEquals(7, module.currentRow().get("Priority"));
                module.currentRow().set("Title", "Second task");
                module.currentRow().set("TodoStatusId", 4);
                module.commit(true);
                assertEquals(module.currentRow().get("CreatedAt"), module.currentRow().get("CompletedAt"));
            }
        }
        /** Opens a command dialog and cancels it through the window manager. */
        private static void checkDialog(String name, Class<? extends Stage> type) throws Exception {
            var action = FxTest.onFx(() -> AppHost.executeAsync(name));
            var dialog = window(type);
            FxTest.onFx(() -> {
                assertSame(AppHost.mainWindow(), dialog.getOwner());
                dialog.close();
                return null;
            });
            action.toCompletableFuture().get(10, TimeUnit.SECONDS);
        }
        /** Verifies the configured filter on each newly opened modal form. */
        private static void checkModal(int expected) throws Exception {
            var modal = FxTest.onFx(() -> AppHost.executeAsync("ToDo Modal"));
            var dialog = window(AppFormDialog.class);
            FxTest.onFx(() -> {
                assertSame(AppHost.mainWindow(), dialog.getOwner());
                assertEquals("TodoTask", dialog.context().formId());
                var form = assertInstanceOf(todo.ToDoForm.class, dialog.context().form());
                assertEquals(expected, form.module().listTable().rows().size());
                assertEquals("First task", form.module().listTable().rows().getFirst().get("Title"));
                dialog.close();
                return null;
            });
            modal.toCompletableFuture().get(10, TimeUnit.SECONDS);
        }
        /** Checks page reuse and the independently owned modal form. */
        private static void workspace(boolean first) throws Exception {
            FxTest.awaitFx(() -> Window.getWindows().stream().anyMatch(stage -> stage instanceof todo.MainWindow
                    || stage instanceof MessageBox), "ToDo startup");
            FxTest.onFx(() -> {
                for (var stage : Window.getWindows()) {
                    if (stage instanceof MessageBox) {
                        fail(((TextArea) stage.getScene().lookup(".text-area")).getText());
                    }
                }
                return null;
            });
            var main = window(todo.MainWindow.class);
            if (!first) {
                FxTest.onFx(() -> {
                    assertNull(AppHost.contentHandler().findAppForm("TodoTask"));
                    AppHost.executeAsync("ToDo").toCompletableFuture().join();
                    return null;
                });
            }
            FxTest.awaitFx(() -> AppHost.contentHandler() != null
                    && AppHost.contentHandler().findAppForm("TodoTask") instanceof DataForm form
                    && form.isFormInitialized(), "ToDo tab");
            FxTest.onFx(() -> {
                assertFalse(AppHost.startupMainWindow().isShowing());
                assertNull(main.getOwner());
                assertSame(main, Ui.mainWindow());
                assertEquals(1, AppHost.sideBarHandler().pager().getTabs().size());
                var form = (DataForm) AppHost.contentHandler().findAppForm("TodoTask");
                assertInstanceOf(ToDoDataModule.class, form.module());
                assertEquals("ToDo", form.formDef().titleKey());
                AppHost.executeAsync("ToDo").toCompletableFuture().join();
                assertSame(form, AppHost.contentHandler().findAppForm("TodoTask"));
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
                    Config.setApplicationValue("ToDo.AutoOpenTaskList", "false");
                    Config.setApplicationValue("ToDo.DefaultPriority", "7");
                    Config.setApplicationValue("ToDo.ShowCompletedTasks", "false");
                    AppHost.executeAsync("Log Sql").toCompletableFuture().join();
                    assertTrue(Db.settings().logSqlStatements());
                    AppHost.executeAsync("Log Sql").toCompletableFuture().join();
                } else {
                    assertEquals("Forest", theme.getValue());
                    checkData();
                }
                return null;
            });
            checkModal(1);
            if (!first) {
                Config.setApplicationValue("ToDo.ShowCompletedTasks", "true");
                checkModal(2);
                checkDialog("Application Settings", ConfigDialog.class);
                checkDialog("ConnectionInfo", DbConnectionEditDialog.class);
            }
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
