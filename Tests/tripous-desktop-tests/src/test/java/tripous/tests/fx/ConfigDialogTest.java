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
import java.util.EnumSet;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import javafx.application.Platform;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.TabPane;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.stage.Stage;
import javafx.stage.Window;
import javafx.stage.WindowEvent;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tripous.AppUser;
import tripous.TypeStore;
import tripous.UserContext;
import tripous.UserLevel;
import tripous.data.Config;
import tripous.data.ConfigPropertyDef;
import tripous.data.ConfigScope;
import tripous.data.ConfigValueKind;
import tripous.data.DataRegistry;
import tripous.data.Db;
import tripous.data.DbConfig;
import tripous.data.DbConnectionInfo;
import tripous.data.DbSchemas;
import tripous.data.LookupDef;
import tripous.data.Schemas;
import tripous.data.SqlStore;
import tripous.data.SystemSchema;
import tripous.desktop.fx.ConfigDialog;
import tripous.desktop.fx.IConfigEditor;
import tripous.desktop.fx.MessageBox;
import tripous.desktop.fx.Ui;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises local settings through real JavaFX windows and a private SQLite system schema. */
public class ConfigDialogTest extends FxTest {
    private final String name = "Config" + UUID.randomUUID();
    private final String previous = DbConfig.defaultConnectionName();
    private final List<ConfigPropertyDef> properties = new ArrayList<>();
    private final List<String> themes = Ui.supportedThemes();
    private final UserContext admin = new UserContext(AppUser.builder().id("admin").userName("Alice")
            .userLevel(UserLevel.Admin).isActive(true).build(), SystemSchema.DEFAULT_COMPANY_ID);
    private LookupDef lookup;
    private ConfigDialog dialog;
    private CompletableFuture<Void> result;
    private ComboBox<?> cboScope;

    /** A registered editor that requires JavaFX access for both directions. */
    public static class ObjectEditor extends TextArea implements IConfigEditor {
        //  ● Values
        /** Presents the supplied value. */
        @Override
        public void loadValue(ConfigPropertyDef definition, String value) {
            assertTrue(Platform.isFxApplicationThread());
            setText(value);
        }
        /** Captures the draft without persisting it. */
        @Override
        public String saveValue() {
            assertTrue(Platform.isFxApplicationThread());
            return getText();
        }
    }

    //  ● Fixture
    /** Installs the system tables and a valid audit identity for each test. */
    @BeforeEach
    void prepare(@TempDir Path directory) throws Exception {
        var info = new DbConnectionInfo();
        info.setName(name);
        info.setConnectionString("Database=" + directory.resolve("settings.db") + ";foreign_keys=true");
        Db.connections().add(info);
        DbConfig.setDefaultConnectionName(name);
        SystemSchema.register(name).execute();
        new SqlStore(info).execSql("""
                INSERT INTO SYS_APP_USER (Id, UserName, Password, Salt, FullName, UserLevelId)
                VALUES ('admin', 'Alice', 'fixture', 'fixture', 'Alice', 4)
                """);
        TypeStore.register(ObjectEditor.class);
    }
    /** Releases only registrations owned by the test. */
    @AfterEach
    void cleanup() throws Exception {
        onFx(() -> {
            for (var window : List.copyOf(Window.getWindows())) {
                if (window instanceof ConfigDialog || window instanceof MessageBox) {
                    window.hide();
                }
            }
            Ui.setSupportedThemes(themes);
            return null;
        });
        properties.forEach(def -> DataRegistry.configProperties().remove(def));
        if (lookup != null) {
            DataRegistry.lookups().remove(lookup);
        }
        Schemas.list().remove(Schemas.find("System", name));
        DbSchemas.remove(name);
        DbConfig.setDefaultConnectionName(previous);
        Db.connections().remove(name);
    }
    /** Adds a test definition with known defaults. */
    private ConfigPropertyDef property(String key, ConfigValueKind kind, String value) {
        var def = DataRegistry.addConfigProperty(key).setKind(kind).setDefaultValue(value);
        properties.add(def);
        return def;
    }
    /** Locates a standard action. */
    private static Button button(Stage stage, String text) {
        return stage.getScene().getRoot().lookupAll(".button").stream().filter(Button.class::isInstance)
                .map(Button.class::cast).filter(btn -> text.equals(btn.getText())).findFirst().orElseThrow();
    }
    /** Returns the visible editor for a simple property name. */
    private TextField field(String key) {
        return (TextField) dialog.getScene().lookup("#" + key);
    }
    /** Waits for the background operation and JavaFX layout to complete. */
    private void ready() throws Exception {
        awaitFx(() -> dialog.isShowing() && !button(dialog, "Cancel").isDisabled(), "Settings ready");
    }
    /** Opens the requested mode and finds its scope selector. */
    private void open(UserContext context, boolean application) throws Exception {
        onFx(() -> {
            result = (application ? ConfigDialog.showApplicationSettings()
                    : ConfigDialog.showModal(context)).toCompletableFuture();
            dialog = Window.getWindows().stream().filter(ConfigDialog.class::isInstance)
                    .map(ConfigDialog.class::cast).findFirst().orElseThrow();
            cboScope = (ComboBox<?>) dialog.getScene().lookup(".combo-box");
            return null;
        });
        ready();
    }
    /** Selects a scope through the actual combo box. */
    private void select(ConfigScope target) throws Exception {
        onFx(() -> {
            cboScope.getSelectionModel().select(cboScope.getItems().indexOf(target));
            return null;
        });
    }
    /** Answers the pending discard confirmation. */
    private void answer(String text) throws Exception {
        onFx(() -> {
            var box = Window.getWindows().stream().filter(MessageBox.class::isInstance)
                    .map(MessageBox.class::cast).findFirst().orElseThrow();
            button(box, text).fire();
            return null;
        });
        ready();
    }
    /** Submits the currently visible page. */
    private void accept() throws Exception {
        onFx(() -> {
            button(dialog, "OK").fire();
            return null;
        });
    }

    //  ● Scope changes
    /** Declining preserves the exact control. Confirming loads another owner without writing the draft. */
    @Test
    void confirmsScopeChange() throws Exception {
        property("Greeting", ConfigValueKind.String, "Default");
        Config.setApplicationValue("Greeting", "Inherited");
        open(admin, false);
        var edt = onFx(() -> {
            assertEquals(List.of(ConfigScope.User, ConfigScope.Company, ConfigScope.System), cboScope.getItems());
            assertEquals("Inherited", field("Greeting").getText());
            field("Greeting").setText("Draft");
            return field("Greeting");
        });
        select(ConfigScope.Company);
        answer("No");
        onFx(() -> {
            assertEquals(ConfigScope.User, cboScope.getValue());
            assertSame(edt, field("Greeting"));
            assertEquals("Draft", edt.getText());
            return null;
        });
        select(ConfigScope.Company);
        answer("Yes");
        onFx(() -> {
            assertEquals(ConfigScope.Company, cboScope.getValue());
            assertEquals("Inherited", field("Greeting").getText());
            field("Greeting").setText("Company");
            return null;
        });
        accept();
        result.get(5, TimeUnit.SECONDS);
        assertNull(Config.getValue("Greeting", ConfigScope.User, admin));
        assertEquals("Company", Config.getValue("Greeting", ConfigScope.Company, admin));
    }
    /** Failed replacement editors leave the original scope intact even after confirmation. */
    @Test
    void failedScopeLoad() throws Exception {
        property("Greeting", ConfigValueKind.String, "Default");
        property("Broken", ConfigValueKind.Object, "{}").setEditorClassName("MissingConfigEditor")
                .setScopes(EnumSet.of(ConfigScope.System));
        open(new UserContext(admin.currentUser()), false);
        onFx(() -> {
            assertEquals(List.of(ConfigScope.User, ConfigScope.System), cboScope.getItems());
            field("Greeting").setText("Draft");
            return null;
        });
        select(ConfigScope.System);
        answer("Yes");
        onFx(() -> {
            assertEquals(ConfigScope.User, cboScope.getValue());
            assertEquals("Draft", field("Greeting").getText());
            button(dialog, "Cancel").fire();
            return null;
        });
        result.get(5, TimeUnit.SECONDS);
        assertNull(Config.getValue("Greeting", ConfigScope.User, admin));
    }
    /** Clean scope changes require no confirmation and use the selected owner. */
    @Test
    void loadsSelectedOwner() throws Exception {
        property("Greeting", ConfigValueKind.String, "Default");
        Config.setValue("Greeting", "User value", ConfigScope.User, admin);
        Config.setValue("Greeting", "System value", ConfigScope.System, admin);
        open(admin, false);
        assertEquals("User value", onFx(() -> field("Greeting").getText()));
        select(ConfigScope.System);
        ready();
        onFx(() -> {
            assertEquals("System value", field("Greeting").getText());
            assertEquals(ConfigScope.System, cboScope.getValue());
            return null;
        });
    }
    /** Custom editors participate in dirty checking and read-only objects are never written. */
    @Test
    void protectsObjectDraft() throws Exception {
        property("Layout", ConfigValueKind.Object, "{}").setEditorClassName(ObjectEditor.class.getName());
        property("Preview", ConfigValueKind.Object, "{}");
        open(admin, false);
        String draft = "{\"text\":\"" + "a".repeat(600) + "\"}";
        var edt = onFx(() -> {
            var tabs = (TabPane) dialog.getScene().lookup(".tab-pane");
            assertEquals(3, tabs.getTabs().size());
            var editor = assertInstanceOf(ObjectEditor.class, tabs.getTabs().get(1).getContent());
            assertFalse(((TextArea) tabs.getTabs().get(2).getContent()).isEditable());
            editor.setText(draft);
            return editor;
        });
        select(ConfigScope.System);
        answer("No");
        assertEquals(draft, onFx(edt::getText));
        accept();
        result.get(5, TimeUnit.SECONDS);
        assertEquals(draft, Config.getValue("Layout", ConfigScope.User, admin));
        assertNull(Config.getValue("Preview", ConfigScope.User, admin));
    }
    /** Restricts a regular user to permitted user settings. */
    @Test
    void restrictsUser() throws Exception {
        property("Visible", ConfigValueKind.String, "ok");
        property("Private", ConfigValueKind.String, "no").setSecurityLevel(UserLevel.Admin);
        property("SystemOnly", ConfigValueKind.String, "no").setScopes(EnumSet.of(ConfigScope.System));
        open(new UserContext(AppUser.builder().id("user").userLevel(UserLevel.User).build()), false);
        onFx(() -> {
            assertEquals(List.of(ConfigScope.User), cboScope.getItems());
            assertNotNull(field("Visible"));
            assertNull(field("Private"));
            assertNull(field("SystemOnly"));
            button(dialog, "Cancel").fire();
            return null;
        });
        result.get(5, TimeUnit.SECONDS);
    }
    /** A missing identity does not implicitly grant application settings. */
    @Test
    void anonymousOpening() throws Exception {
        open(null, false);
        onFx(() -> {
            assertTrue(cboScope.getItems().isEmpty());
            assertTrue(button(dialog, "OK").isDisabled());
            return null;
        });
    }

    //  ● Application mode
    /** Exercises numeric validation and the supported scalar editors without a signed-in user. */
    @Test
    void savesApplicationSettings() throws Exception {
        property("Count", ConfigValueKind.Integer, "4");
        property("Amount", ConfigValueKind.Decimal, "0.5");
        property("Notes", ConfigValueKind.Memo, "");
        property("Flag", ConfigValueKind.Boolean, "false");
        property("Hidden", ConfigValueKind.String, "secret").setSecurityLevel(UserLevel.Admin);
        lookup = DataRegistry.addLookup(name).setConnectionName(name)
                .setSqlText("select 1 as Id, 'One' as Name union all select 2, 'Two'");
        property("Choice", ConfigValueKind.Lookup, "1").setTypeName(name);
        property(Ui.THEME, ConfigValueKind.String, "Forest");
        Ui.setSupportedThemes(List.of("Forest", "Slate"));
        open(null, true);
        onFx(() -> {
            assertEquals(List.of(ConfigScope.System), cboScope.getItems());
            assertNull(field("Hidden"));
            field("Count").setText("4.5");
            field("Amount").setText("12.34");
            ((CheckBox) dialog.getScene().lookup("#Flag")).setSelected(true);
            ((TextArea) dialog.getScene().lookup("#Notes")).setText("a\nb");
            var cbo = (ComboBox<?>) dialog.getScene().lookup("#Choice");
            assertEquals("One", cbo.getValue().toString());
            cbo.getSelectionModel().select(1);
            var theme = dialog.getScene().getRoot().lookupAll(".combo-box").stream()
                    .filter(node -> Ui.THEME.equals(node.getId())).findFirst().orElseThrow();
            ((ComboBox<?>) theme).getSelectionModel().select(1);
            return null;
        });
        accept();
        assertFalse(result.isDone());
        assertNull(Config.getValue("Amount", ConfigScope.System, null));
        onFx(() -> {
            assertEquals("4.5", field("Count").getText());
            field("Count").setText("7");
            return null;
        });
        accept();
        result.get(5, TimeUnit.SECONDS);
        assertEquals("7", Config.getValue("Count"));
        assertEquals("12.34", Config.getValue("Amount"));
        assertEquals("true", Config.getValue("Flag"));
        assertEquals("a\nb", Config.getValue("Notes"));
        assertEquals("2", Config.getValue("Choice"));
        assertEquals("Slate", Config.getValue(Ui.THEME));
    }
    /** A callback can fail after commit. The user can retry without losing the current editors. */
    @Test
    void retriesSave() throws Exception {
        var entered = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var writes = new AtomicInteger();
        property("Name", ConfigValueKind.String, "old").setApplyValueFunc((def, value) -> {
            if (writes.incrementAndGet() == 1) {
                entered.countDown();
                try {
                    release.await(5, TimeUnit.SECONDS);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                }
                throw new IllegalStateException("Callback failed");
            }
        });
        open(admin, false);
        onFx(() -> {
            field("Name").setText("new");
            return null;
        });
        try {
            accept();
            assertTrue(entered.await(5, TimeUnit.SECONDS));
            onFx(() -> {
                assertTrue(button(dialog, "OK").isDisabled());
                dialog.fireEvent(new WindowEvent(dialog, WindowEvent.WINDOW_CLOSE_REQUEST));
                assertTrue(dialog.isShowing());
                button(dialog, "OK").fire();
                return null;
            });
        } finally {
            release.countDown();
        }
        ready();
        onFx(() -> {
            assertEquals("new", field("Name").getText());
            assertTrue(dialog.getScene().getRoot().lookupAll(".label").stream()
                    .anyMatch(node -> node instanceof Label lbl && "Callback failed".equals(lbl.getText())));
            return null;
        });
        accept();
        result.get(5, TimeUnit.SECONDS);
        assertEquals(2, writes.get());
    }
}
