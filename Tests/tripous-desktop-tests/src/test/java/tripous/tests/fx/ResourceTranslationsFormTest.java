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
    private TableView<?> grid;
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
                col.setReadOnly(true);
            }
        }
        tbl.acceptChanges();
        return tbl;
    }
    /** Opens the registered class through the normal application form lifecycle. */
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
        grid = (TableView<?>) form.getCenter();
        var controls = ((ToolBar) form.getTop()).getItems();
        cboLanguage = (ComboBox<?>) controls.stream().filter(ComboBox.class::isInstance).findFirst().orElseThrow();
        btnRefresh = (Button) controls.getFirst();
    }
    /** Delays each load independently while leaving the session responsible for authorization. */
    private void openSession() throws Exception {
        onFx(() -> {
            open(new ResourceTranslationSource(() -> {
                var stage = new CompletableFuture<DataTable>();
                loads.add(stage);
                return stage;
            }, (language, key, value) -> CompletableFuture.failedStage(new AssertionError()),
                    key -> CompletableFuture.failedStage(new AssertionError())), null);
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
                return null;
            });
        } finally {
            Schemas.list().remove(Schemas.find("System", info.name()));
            DbSchemas.remove(info.name());
            Db.connections().remove(info.name());
        }
    }
}
