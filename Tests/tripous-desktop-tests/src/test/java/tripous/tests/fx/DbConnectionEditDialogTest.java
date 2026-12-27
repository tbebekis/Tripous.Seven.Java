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
import java.sql.DriverManager;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.PasswordField;
import javafx.scene.control.TabPane;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.stage.Window;
import javafx.stage.WindowEvent;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tripous.data.DbConPropType;
import tripous.data.DbConnectionInfo;
import tripous.data.DbServerType;
import tripous.desktop.fx.DbConnectionEditDialog;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises provider-driven connection editing and real SQLite checks in JavaFX. */
public class DbConnectionEditDialogTest extends FxTest {
    private final DbConnectionInfo info = new DbConnectionInfo();
    private DbConnectionEditDialog dialog;

    //  ● Fixture
    /** Finds the newly opened dialog after its controls have been populated. */
    private void ready() throws Exception {
        awaitFx(() -> {
            dialog = Window.getWindows().stream().filter(DbConnectionEditDialog.class::isInstance)
                    .map(DbConnectionEditDialog.class::cast).findFirst().orElse(null);
            return dialog != null && dialog.getScene().lookup("#lblMessage") != null;
        }, "Connection dialog");
    }
    /** Opens the editor and returns its completion separately. */
    private CompletableFuture<Boolean> open(boolean test) throws Exception {
        var result = onFx(() -> DbConnectionEditDialog.showModal(info, null, test).toCompletableFuture());
        ready();
        return result;
    }
    /** Finds an action by its visible caption. */
    private Button button(String text) {
        return dialog.getScene().getRoot().lookupAll(".button").stream().filter(Button.class::isInstance)
                .map(Button.class::cast).filter(btn -> text.equals(btn.getText())).findFirst().orElse(null);
    }
    /** Returns the editor associated with a caption. */
    private TextField field(String caption) {
        return dialog.getScene().getRoot().lookupAll(".label").stream().filter(Label.class::isInstance)
                .map(Label.class::cast).filter(lbl -> caption.equals(lbl.getText())).map(Label::getLabelFor)
                .map(TextField.class::cast).findFirst().orElseThrow();
    }
    /** Finds a provider property by its logical name. */
    private TextField property(String name) {
        return (TextField) dialog.getScene().lookup("#" + name);
    }
    /** Returns the provider selector. */
    private ComboBox<?> provider() {
        return (ComboBox<?>) dialog.getScene().lookup(".combo-box");
    }
    /** Reads the validation or test outcome. */
    private String message() {
        return ((Label) dialog.getScene().lookup("#lblMessage")).getText();
    }
    /** Closes any remaining window after a failed assertion. */
    @AfterEach
    void cleanup() throws Exception {
        onFx(() -> {
            if (dialog != null) {
                dialog.hide();
            }
            return null;
        });
    }

    //  ● Editing
    /** Checks all six provider layouts and constructs JDBC settings without opening a connection. */
    @Test
    void providers() throws Exception {
        for (var type : DbServerType.values()) {
            info.setName("Local");
            info.setDbServerType(DbServerType.Sqlite);
            info.setConnectionString("");
            var result = open(false);
            onFx(() -> {
                assertNull(button("Test Connection"));
                var cboProvider = provider();
                assertEquals(List.of(DbServerType.values()), cboProvider.getItems());
                cboProvider.getSelectionModel().select(cboProvider.getItems().indexOf(type));
                property("Database").setText("example");
                if (type != DbServerType.Sqlite) {
                    property("Server").setText("localhost");
                    property("UserId").setText("sample");
                    assertFalse(property("Port").getText().isBlank());
                }
                assertInstanceOf(PasswordField.class, property("Password"));
                button("OK").fire();
                return null;
            });
            assertTrue(result.get(5, TimeUnit.SECONDS));
            assertEquals(type, info.dbServerType());
            assertNotNull(info.jdbcConnectionSettings());
        }
    }
    /** Preview redacts passwords and additional options while OK preserves their actual values. */
    @Test
    void maskedPreview() throws Exception {
        String password = " " + UUID.randomUUID() + "; ";
        String option = UUID.randomUUID().toString();
        info.setName("Old");
        info.setDbServerType(DbServerType.PostgreSql);
        info.setConnectionString("Host=localhost;Database=sample;UID=demo;Pwd=\"" + password + "\";Extra=" + option);
        var result = open(true);
        onFx(() -> {
            assertEquals(password, property("Password").getText());
            assertEquals("", property("Port").getText());
            field("Name").setText("  Renamed\u00a0");
            property("Database").setText("newdb");
            var tabs = (TabPane) dialog.getScene().lookup(".tab-pane");
            tabs.getSelectionModel().select(1);
            var edtPreview = (TextArea) tabs.getTabs().get(1).getContent();
            assertFalse(edtPreview.isEditable());
            String preview = edtPreview.getText();
            assertFalse(preview.contains(password.strip()) || preview.contains(option));
            assertTrue(preview.contains("Password=********;") && preview.contains("Extra=********;"));
            assertTrue(preview.contains("Database=newdb;"));
            assertEquals("Old", info.name());
            button("OK").fire();
            return null;
        });
        assertTrue(result.get(5, TimeUnit.SECONDS));
        assertEquals("Renamed", info.name());
        var props = info.getConnectionStringAdapter().parse(info.connectionString());
        assertEquals(password, props.getValue(DbConPropType.Password));
        assertEquals(option, props.getValue(DbConPropType.Other));
        assertNull(props.find(DbConPropType.Port));
        assertNull(props.find(DbConPropType.SslMode));
    }
    /** Imported Oracle aliases and unedited options retain their meaning and relative order. */
    @Test
    void oracleAlias() throws Exception {
        info.setName("Local");
        info.setDbServerType(DbServerType.Oracle);
        info.setConnectionString("Extra=first;Data Source=ALIAS;UserId=before;Second=last;");
        var result = open(false);
        onFx(() -> {
            property("UserId").setText("after");
            button("OK").fire();
            return null;
        });
        assertTrue(result.get(5, TimeUnit.SECONDS));
        assertEquals("Extra=first;Data Source=ALIAS;Second=last;UserId=after;", info.connectionString());
        assertEquals("jdbc:oracle:thin:@ALIAS", info.jdbcConnectionSettings().url());
    }
    /** An unreadable source cannot be silently replaced by provider defaults. */
    @Test
    void malformedSource() throws Exception {
        String source = "Database=first;Filename=second";
        info.setConnectionString(source);
        var result = open(true);
        onFx(() -> {
            assertTrue(button("Test Connection").isDisabled());
            assertTrue(button("OK").isDisabled());
            assertEquals("Invalid connection string.", message());
            button("Cancel").fire();
            return null;
        });
        assertFalse(result.get(5, TimeUnit.SECONDS));
        assertEquals(source, info.connectionString());
    }
    /** Rejects bad input before either action and accepts a zero timeout. */
    @Test
    void validation() throws Exception {
        var result = open(true);
        onFx(() -> {
            button("OK").fire();
            assertEquals("Name is required.", message());
            field("Name").setText("New");
            button("Test Connection").fire();
            assertEquals("File Path is required.", message());
            property("Database").setText("sample");
            var edtTimeout = field("Cmd Timeout (secs)");
            for (String value : List.of("", "x", "1.5", "-1", "2147483648")) {
                edtTimeout.setText(value);
                for (String action : List.of("OK", "Test Connection")) {
                    button(action).fire();
                    assertTrue(message().contains("timeout"));
                    assertTrue(dialog.isShowing());
                    assertFalse(edtTimeout.isDisabled());
                    assertEquals("", info.name());
                }
            }
            edtTimeout.setText("0");
            button("OK").fire();
            return null;
        });
        assertTrue(result.get(5, TimeUnit.SECONDS));
        assertEquals(0, info.commandTimeoutSeconds());
    }
    /** Cancel discards provider and editor changes including password changes. */
    @Test
    void cancel() throws Exception {
        info.setConnectionString("Database=before");
        var result = open(true);
        onFx(() -> {
            field("Name").setText("Draft");
            property("Password").setText(UUID.randomUUID().toString());
            provider().getSelectionModel().select(1);
            button("Cancel").fire();
            return null;
        });
        assertFalse(result.get(5, TimeUnit.SECONDS));
        assertEquals(DbServerType.Sqlite, info.dbServerType());
        assertEquals("Database=before", info.connectionString());
        assertEquals("", info.name());
    }
    /** Summary mode accepts only public fields and offers no preview, test or save. */
    @Test
    void summary() throws Exception {
        var result = onFx(() -> DbConnectionEditDialog.showInfo("Sample", DbServerType.Oracle, 42, null).toCompletableFuture());
        ready();
        onFx(() -> {
            assertTrue(dialog.getScene().getWidth() >= 560);
            assertTrue(dialog.getScene().getHeight() >= 280);
            assertEquals("Sample", field("Name").getText());
            assertFalse(field("Name").isEditable());
            assertEquals("42", field("Cmd Timeout (secs)").getText());
            assertFalse(field("Cmd Timeout (secs)").isEditable());
            assertTrue(provider().isDisabled());
            assertEquals(DbServerType.Oracle, provider().getValue());
            assertNull(property("Password"));
            assertNull(button("Test Connection"));
            assertNull(button("OK"));
            assertEquals(1, ((TabPane) dialog.getScene().lookup(".tab-pane")).getTabs().size());
            button("Close").fire();
            return null;
        });
        result.get(5, TimeUnit.SECONDS);
    }

    //  ● Connectivity
    /** A check blocks competing actions until the JavaFX completion and never creates a database. */
    @Test
    void testConnection(@TempDir Path directory) throws Exception {
        Path file = directory.resolve("check.db");
        info.setName("Local");
        var result = open(true);
        for (boolean exists : List.of(false, true)) {
            if (exists) {
                try (var connection = DriverManager.getConnection("jdbc:sqlite:" + file)) {
                    assertFalse(connection.isClosed());
                }
            }
            onFx(() -> {
                property("Database").setText(file.toString());
                button("Test Connection").fire();
                assertTrue(property("Database").isDisabled());
                assertTrue(provider().isDisabled());
                for (String action : List.of("OK", "Cancel", "Test Connection")) {
                    assertTrue(button(action).isDisabled());
                    button(action).fire();
                }
                dialog.fireEvent(new WindowEvent(dialog, WindowEvent.WINDOW_CLOSE_REQUEST));
                assertTrue(dialog.isShowing());
                return null;
            });
            awaitFx(() -> !button("Test Connection").isDisabled(), "Connection test finished");
            assertEquals(exists ? "Connection succeeded." : "Connection failed.", onFx(this::message));
            assertEquals(exists, Files.exists(file));
            assertEquals("", info.connectionString());
        }
        onFx(() -> {
            button("Cancel").fire();
            return null;
        });
        assertFalse(result.get(5, TimeUnit.SECONDS));
    }
}
