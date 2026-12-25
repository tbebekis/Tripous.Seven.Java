/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.tests.fx;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;

import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Tab;
import javafx.scene.control.TabPane;
import javafx.scene.control.ComboBox;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.ToolBar;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.stage.WindowEvent;
import javafx.stage.Stage;
import javafx.stage.Window;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tripous.AppUser;
import tripous.Broadcaster;
import tripous.UserContext;
import tripous.UserLevel;
import tripous.data.DataColumn;
import tripous.data.DataRow;
import tripous.data.DataTable;
import tripous.data.Db;
import tripous.data.DbConfig;
import tripous.data.DbConnectionInfo;
import tripous.data.DbSchemas;
import tripous.data.ResourceTranslationService;
import tripous.data.Schemas;
import tripous.data.SqlStore;
import tripous.data.SystemSchema;
import tripous.desktop.fx.FormContext;
import tripous.desktop.fx.FormDisplayMode;
import tripous.desktop.fx.MessageBox;
import tripous.desktop.fx.ResourceTranslationSource;
import tripous.desktop.fx.ResourceTranslationsForm;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises translation loading with SQLite and deferred session callbacks. */
class ResourceTranslationsFormTest extends FxTest {
    private Stage host;
    private ResourceTranslationsForm form;
    private TableView<DataRow> grid;
    private Button btnEdit;
    private Button btnDelete;
    private final List<String> writes = new ArrayList<>();
    private CompletableFuture<Void> write;
    private ComboBox<?> cboLanguage;
    private Button btnRefresh;
    private final List<CompletableFuture<DataTable>> loads = new ArrayList<>();

    //  ● Fixture
    /** Builds a table whose generated column names depend on language order. */
    private static DataTable translations(String... languages) {
        var tbl = new DataTable();
        var colKey = new DataColumn<>("ResKey", String.class, "Resource Key");
        tbl.addColumn(colKey);
        for (String id : languages) {
            var col = new DataColumn<>("Lang_" + tbl.columns().size(), String.class, id);
            col.extendedProperties().put("LanguageId", id);
            tbl.addColumn(col);
        }
        var row = tbl.addEmptyRow();
        row.set(colKey, "Greeting");
        colKey.setReadOnly(true);
        for (var col : tbl.columns()) {
            if ("English".equals(col.caption())) {
                row.set(col.name(), "Hello");
                col.setReadOnly(true);
            }
        }
        tbl.acceptChanges();
        return tbl;
    }
    /** Opens the registered class through the normal application form lifecycle. */
    @SuppressWarnings("unchecked")
    private void open(Object tag, UserContext actor) {
        var tab = new Tab("Translations");
        host = new Stage();
        host.setScene(new Scene(new TabPane(tab), 800, 450));
        host.show();
        var context = FormContext.create(ResourceTranslationsForm.class, FormDisplayMode.TabItem)
                .setTag(tag).setUserContext(actor).setParentControl(tab);
        form = (ResourceTranslationsForm) context.createForm();
        form.setup(context).toCompletableFuture().join();
        form.applyCss();
        grid = (TableView<DataRow>) form.getCenter();
        var controls = ((ToolBar) form.getTop()).getItems();
        cboLanguage = (ComboBox<?>) controls.stream().filter(ComboBox.class::isInstance).findFirst().orElseThrow();
        btnRefresh = (Button) controls.getFirst();
        btnDelete = (Button) controls.get(1);
        btnEdit = (Button) controls.get(2);
    }
    /** Delays each load independently while leaving the session responsible for authorization. */
    private void openSession() throws Exception {
        onFx(() -> {
            open(new ResourceTranslationSource(() -> {
                var stage = new CompletableFuture<DataTable>();
                loads.add(stage);
                return stage;
            }, (language, key, value) -> {
                writes.add(language + "/" + key + "/" + value);
                return write;
            }, key -> {
                writes.add(key);
                return write;
            }), null);
            assertTrue(grid.isDisabled());
            assertTrue(btnRefresh.isDisabled());
            return null;
        });
    }
    /** Lists the displayed column identifiers in visual order. */
    private List<String> visible() {
        return grid.getVisibleLeafColumns().stream().map(TableColumn::getId).toList();
    }
    /** Closes any remaining opening and unregisters its broadcaster listener. */
    @AfterEach
    void cleanup() throws Exception {
        onFx(() -> {
            if (form != null && !form.isDisposed()) {
                form.closeForm();
            }
            if (host != null) {
                host.close();
            }
            return null;
        });
    }

    //  ● Session loads
    /** Uses language IDs across reordering and falls back when a language disappears. */
    @Test
    void selectsLanguage() throws Exception {
        openSession();
        var first = translations("English", "Greek", "German");
        loads.getFirst().complete(first);
        awaitFx(() -> !grid.isDisabled(), "First translation load");
        onFx(() -> {
            assertEquals(List.of("ResKey", "Lang_1", "Lang_2"), visible());
            assertEquals(0, grid.getSelectionModel().getSelectedIndex());
            assertEquals(2, cboLanguage.getItems().size());
            cboLanguage.getSelectionModel().select(1);
            assertEquals(List.of("ResKey", "Lang_1", "Lang_3"), visible());
            btnRefresh.fire();
            btnRefresh.fire();
            assertEquals(2, loads.size());
            return null;
        });
        loads.get(1).complete(translations("German", "English", "Greek"));
        awaitFx(() -> !grid.isDisabled(), "Reordered languages");
        onFx(() -> {
            assertThrows(IllegalStateException.class, first::defaultView);
            assertEquals("German", cboLanguage.getValue().toString());
            assertEquals(List.of("ResKey", "Lang_1", "Lang_2"), visible());
            btnRefresh.fire();
            return null;
        });
        loads.get(2).complete(translations("Greek", "English"));
        awaitFx(() -> !grid.isDisabled(), "Fallback language");
        onFx(() -> {
            assertEquals("Greek", cboLanguage.getValue().toString());
            btnRefresh.fire();
            return null;
        });
        loads.get(3).complete(translations("English"));
        awaitFx(() -> !grid.isDisabled(), "Source language only");
        onFx(() -> {
            assertTrue(cboLanguage.isDisabled());
            assertNull(cboLanguage.getValue());
            assertEquals(List.of("ResKey", "Lang_1"), visible());
            return null;
        });
    }
    /** Combines repeated saves into one reload and disposes a result arriving after closure. */
    @Test
    void reloadsAfterLanguageSave() throws Exception {
        openSession();
        Broadcaster.send("DataModule.Saved", null, Map.of("ModuleName", "Other"));
        loads.getFirst().complete(translations("English"));
        awaitFx(() -> !grid.isDisabled() || loads.size() > 1, "Initial load");
        onFx(() -> {
            assertEquals(1, loads.size());
            for (int i = 0; i < 3; i++) {
                Broadcaster.send("DataModule.Saved", null, Map.of("ModuleName", "syslang"));
            }
            assertEquals(2, loads.size());
            return null;
        });
        var current = translations("English", "Greek");
        loads.get(1).complete(current);
        awaitFx(() -> loads.size() == 3, "Queued refresh");
        onFx(() -> {
            form.closeForm();
            assertThrows(IllegalStateException.class, current::defaultView);
            return null;
        });
        var late = translations("English");
        loads.get(2).complete(late);
        onFx(() -> {
            assertThrows(IllegalStateException.class, late::defaultView);
            Broadcaster.send("DataModule.Saved", null, Map.of("ModuleName", "SysLang"));
            assertEquals(3, loads.size());
            return null;
        });
    }
    /** A failed refresh preserves the displayed data and permits retry. */
    @Test
    void retriesFailure() throws Exception {
        openSession();
        loads.getFirst().complete(translations("English", "Greek"));
        awaitFx(() -> !grid.isDisabled(), "First load");
        onFx(() -> {
            btnRefresh.fire();
            return null;
        });
        loads.get(1).completeExceptionally(new IllegalStateException("Load failed"));
        awaitFx(() -> Window.getWindows().stream().anyMatch(MessageBox.class::isInstance), "Error message");
        onFx(() -> {
            Window.getWindows().stream().filter(MessageBox.class::isInstance).findFirst().orElseThrow().hide();
            return null;
        });
        awaitFx(() -> !grid.isDisabled(), "Retry available");
        onFx(() -> {
            assertEquals(1, grid.getItems().size());
            assertEquals("Greek", cboLanguage.getValue().toString());
            btnRefresh.fire();
            return null;
        });
        loads.get(2).complete(translations("English", "German"));
        awaitFx(() -> !grid.isDisabled(), "Retry completed");
        assertEquals("German", onFx(() -> cboLanguage.getValue().toString()));
    }

    //  ● Editing helpers
    /** Returns the visible editor or message window. */
    private static Stage dialog(String title) {
        return Window.getWindows().stream().filter(Stage.class::isInstance).map(Stage.class::cast)
                .filter(stage -> title.equals(stage.getTitle())).findFirst().orElseThrow();
    }
    /** Clicks one of the visible modal actions. */
    private static void click(Stage stage, String caption) {
        stage.getScene().getRoot().lookupAll(".button").stream().filter(Button.class::isInstance)
                .map(Button.class::cast).filter(btn -> caption.equals(btn.getText())).findFirst().orElseThrow().fire();
    }
    /** Finds the original or translated text on the split pane. */
    private static TextArea area(Stage stage, boolean original) {
        return stage.getScene().getRoot().lookupAll(".text-area").stream().map(TextArea.class::cast)
                .filter(edt -> edt.isEditable() != original).findFirst().orElseThrow();
    }
    /** Submits the active translation cell using a real key event. */
    private void post(String text) {
        var edt = EditableGridTest.editor(grid, 2, TextField.class);
        edt.setText(text);
        edt.fireEvent(new KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.ENTER, false, false, false, false));
    }
    /** Creates a deferred source with a selected translation. */
    private DataTable editable() throws Exception {
        openSession();
        var tbl = translations("English", "Greek", "German");
        write = new CompletableFuture<>();
        loads.getFirst().complete(tbl);
        awaitFx(() -> !grid.isDisabled(), "Ready to edit");
        return tbl;
    }
    /** Acknowledges an asynchronous service failure. */
    private void dismissError() throws Exception {
        awaitFx(() -> Window.getWindows().stream().anyMatch(MessageBox.class::isInstance), "Write failure");
        onFx(() -> {
            click(dialog("Error"), "Close");
            return null;
        });
    }

    //  ● Editing and deletion
    /** Delays the model change until acceptance and queues a language reload during the write. */
    @Test
    void commitsCell() throws Exception {
        var tbl = editable();
        var row = tbl.rows().getFirst();
        onFx(() -> {
            assertFalse(grid.getColumns().get(0).isEditable());
            assertFalse(grid.getColumns().get(1).isEditable());
            cboLanguage.getSelectionModel().select(1);
            post(" Hallo ");
            assertEquals(List.of("German/Greeting/ Hallo "), writes);
            assertNull(row.get("Lang_3"));
            assertTrue(grid.isDisabled());
            Broadcaster.send("DataModule.Saved", null, Map.of("ModuleName", "SysLang"));
            assertEquals(1, loads.size());
            return null;
        });
        write.complete(null);
        awaitFx(() -> loads.size() == 2, "Deferred reload");
        onFx(() -> {
            assertEquals(" Hallo ", row.get("Lang_3"));
            assertNull(row.get("Lang_2"));
            assertFalse(tbl.hasChanges());
            return null;
        });
        loads.get(1).complete(translations("English", "German"));
        awaitFx(() -> !grid.isDisabled(), "Reload finished");
    }
    /** Switching languages removes only the disappearing language's filter. */
    @Test
    void filtersVisibleLanguages() throws Exception {
        var tbl = editable();
        onFx(() -> {
            GridLocatorCellTest.filter(grid, 0, "Greet", KeyCode.ENTER);
            GridLocatorCellTest.filter(grid, 2, "missing", KeyCode.ENTER);
            assertTrue(grid.getItems().isEmpty());
            assertTrue(btnDelete.isDisabled());
            assertTrue(btnEdit.isDisabled());
            cboLanguage.getSelectionModel().select(1);
            assertEquals(1, grid.getItems().size());
            assertEquals(1, loads.size());
            assertFalse(tbl.hasChanges());
            cboLanguage.getSelectionModel().select(0);
            assertEquals(1, grid.getItems().size());
            assertEquals("Greet", GridLocatorCellTest.filter(grid, 0, "cancel", KeyCode.ESCAPE).getText());
            return null;
        });
    }
    /** A saved value can leave the projection without deleting the resource or selecting a different row. */
    @Test
    void filtersAfterSaving() throws Exception {
        var tbl = editable();
        onFx(() -> {
            GridLocatorCellTest.filter(grid, 2, "=", KeyCode.ENTER);
            assertEquals(1, grid.getItems().size());
            post("Translated");
            assertEquals(1, grid.getItems().size());
            return null;
        });
        write.complete(null);
        awaitFx(() -> !grid.isDisabled(), "Filtered translation saved");
        onFx(() -> {
            assertTrue(grid.getItems().isEmpty());
            assertTrue(btnEdit.isDisabled());
            assertTrue(btnDelete.isDisabled());
            assertEquals("Translated", tbl.rows().getFirst().get("Lang_2"));
            GridLocatorCellTest.filter(grid, 2, "", KeyCode.DELETE);
            assertEquals(1, grid.getItems().size());
            assertEquals(1, loads.size());
            return null;
        });
    }
    /** A failed inline write keeps the previous model and offers the exact draft for retry. */
    @Test
    void retriesDraft() throws Exception {
        var tbl = editable();
        onFx(() -> {
            post("draft");
            return null;
        });
        write.completeExceptionally(new IllegalStateException("Rejected"));
        dismissError();
        onFx(() -> {
            var stage = dialog("Edit Translation");
            assertNull(tbl.rows().getFirst().get("Lang_2"));
            assertEquals("draft", area(stage, false).getText());
            assertEquals("Hello", area(stage, true).getText());
            write = new CompletableFuture<>();
            area(stage, false).setText("first\nsecond");
            click(stage, "Save");
            click(stage, "Save");
            stage.fireEvent(new WindowEvent(stage, WindowEvent.WINDOW_CLOSE_REQUEST));
            assertTrue(stage.isShowing());
            assertEquals(2, writes.size());
            return null;
        });
        write.complete(null);
        awaitFx(() -> !grid.isDisabled(), "Retry saved");
        assertEquals("first\nsecond", onFx(() -> tbl.rows().getFirst().get("Lang_2")));
    }
    /** Multiline content survives entering and cancelling a grid edit. */
    @Test
    void preservesLineBreaks() throws Exception {
        var tbl = editable();
        onFx(() -> {
            var row = tbl.rows().getFirst();
            row.set("Lang_2", "first\nsecond");
            row.acceptChanges();
            grid.applyCss();
            grid.layout();
            grid.edit(0, grid.getVisibleLeafColumn(2));
            return null;
        });
        onFx(() -> {
            var stage = dialog("Edit Translation");
            assertEquals("first\nsecond", area(stage, false).getText());
            click(stage, "Cancel");
            assertTrue(writes.isEmpty());
            return null;
        });
    }
    /** Disposal before the response prevents late mutations or error dialogs. */
    @Test
    void closesDuringWrite() throws Exception {
        var tbl = editable();
        onFx(() -> {
            post("pending");
            form.closeForm();
            return null;
        });
        write.complete(null);
        onFx(() -> {
            assertNull(tbl.rows().getFirst().get("Lang_2"));
            assertThrows(IllegalStateException.class, tbl::defaultView);
            return null;
        });
    }
    /** Cancellation and a failed modal save do not change the stored value. */
    @Test
    void cancelsEditor() throws Exception {
        var tbl = editable();
        onFx(() -> {
            btnEdit.fire();
            var stage = dialog("Edit Translation");
            area(stage, false).setText("first\nsecond");
            click(stage, "Save");
            return null;
        });
        write.completeExceptionally(new IllegalStateException("Rejected"));
        dismissError();
        onFx(() -> {
            var stage = dialog("Edit Translation");
            assertEquals("first\nsecond", area(stage, false).getText());
            click(stage, "Cancel");
            return null;
        });
        awaitFx(() -> !grid.isDisabled(), "Editor closed");
        assertFalse(onFx(tbl::hasChanges));
        assertNull(onFx(() -> tbl.rows().getFirst().get("Lang_2")));
    }
    /** A rejected delete leaves the selected resource available for another attempt. */
    @Test
    void confirmsDelete() throws Exception {
        var tbl = editable();
        onFx(() -> {
            btnDelete.fire();
            click(dialog("Question"), "No");
            return null;
        });
        awaitFx(() -> !grid.isDisabled(), "Deletion cancelled");
        onFx(() -> {
            assertTrue(writes.isEmpty());
            btnDelete.fire();
            click(dialog("Question"), "Yes");
            assertEquals(List.of("Greeting"), writes);
            return null;
        });
        write.completeExceptionally(new IllegalStateException("Rejected"));
        dismissError();
        awaitFx(() -> !grid.isDisabled(), "Delete retry");
        onFx(() -> {
            assertEquals(1, grid.getItems().size());
            write = new CompletableFuture<>();
            btnDelete.fire();
            click(dialog("Question"), "Yes");
            assertEquals(1, tbl.rows().size());
            return null;
        });
        write.complete(null);
        awaitFx(() -> !grid.isDisabled(), "Deleted");
        onFx(() -> {
            assertTrue(grid.getItems().isEmpty());
            assertTrue(tbl.deletedRows().isEmpty());
            assertTrue(btnEdit.isDisabled());
            assertTrue(btnDelete.isDisabled());
            return null;
        });
    }

    //  ● Local store
    /** Rejects an ordinary user before resolving the connection. */
    @Test
    void requiresAdministrator() throws Exception {
        onFx(() -> {
            var user = new UserContext(AppUser.builder().userLevel(UserLevel.User).isActive(true).build());
            var failure = assertThrows(CompletionException.class, () -> open("Missing", user));
            assertInstanceOf(SecurityException.class, failure.getCause());
            return null;
        });
    }
    /** Loads the actual system tables and projects the English and Greek columns. */
    @Test
    void loadsLocalTranslations(@TempDir Path directory) throws Exception {
        var info = new DbConnectionInfo();
        info.setName("Translations" + UUID.randomUUID());
        info.setConnectionString("Database=" + directory.resolve("translations.db"));
        Db.connections().add(info);
        try {
            SystemSchema.register(info.name()).execute();
            var store = new SqlStore(info);
            String insert = "insert into " + DbConfig.sysLangTableName()
                    + " (Id, Code, Name, CultureName, IsDefault, IsActive) values ";
            store.execSql(insert + "('E','en','English','en-US',1,1)");
            store.execSql(insert + "('G','el','Greek','el-GR',0,1)");
            ResourceTranslationService.save(store, "E", "Greeting", "Hello");
            ResourceTranslationService.save(store, "G", "Greeting", "Γεια");
            onFx(() -> {
                open(info.name(), new UserContext(AppUser.builder().userLevel(UserLevel.Admin).isActive(true).build()));
                return null;
            });
            awaitFx(() -> !grid.isDisabled(), "SQLite translations");
            onFx(() -> {
                assertEquals(1, cboLanguage.getItems().size());
                assertEquals("Greek", cboLanguage.getValue().toString());
                assertEquals("Hello", grid.getColumns().get(1).getCellData(0));
                assertEquals("Γεια", grid.getColumns().get(2).getCellData(0));
                post("  ");
                return null;
            });
            awaitFx(() -> !grid.isDisabled(), "Translation cleared");
            try (var tbl = ResourceTranslationService.load(store)) {
                assertNull(tbl.rows().getFirst().get("Lang_2"));
                assertEquals("Hello", tbl.rows().getFirst().get("Lang_1"));
            }
            onFx(() -> {
                btnEdit.fire();
                var stage = dialog("Edit Translation");
                area(stage, false).setText("Καλημέρα");
                click(stage, "Save");
                return null;
            });
            awaitFx(() -> !grid.isDisabled(), "Translation saved");
            try (var tbl = ResourceTranslationService.load(store)) {
                assertEquals("Καλημέρα", tbl.rows().getFirst().get("Lang_2"));
            }
            onFx(() -> {
                btnDelete.fire();
                click(dialog("Question"), "Yes");
                return null;
            });
            awaitFx(() -> !grid.isDisabled(), "Resource deleted");
            try (var tbl = ResourceTranslationService.load(store)) {
                assertTrue(tbl.rows().isEmpty());
            }
        } finally {
            Schemas.list().remove(Schemas.find("System", info.name()));
            DbSchemas.remove(info.name());
            Db.connections().remove(info.name());
        }
    }
}
