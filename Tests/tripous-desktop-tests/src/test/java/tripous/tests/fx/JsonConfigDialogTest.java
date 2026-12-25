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
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;

import javafx.application.Platform;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.TabPane;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.stage.Stage;
import javafx.stage.Window;
import javafx.stage.WindowEvent;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import tripous.ILocalizer;
import tripous.Json;
import tripous.Texts;
import tripous.TypeStore;
import tripous.data.ConfigDialogChanges;
import tripous.data.ConfigDialogEntry;
import tripous.data.ConfigDialogPacket;
import tripous.data.ConfigPropertyDef;
import tripous.data.ConfigScope;
import tripous.data.ConfigValueKind;
import tripous.desktop.fx.ConfigDialog;
import tripous.desktop.fx.MessageBox;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises server packets through the public dialog API without a database or HTTP server. */
public class JsonConfigDialogTest extends FxTest {
    private static final String PACKET = """
            {"Scopes":{"Company":[{"Definition":{"Name":"Note","Kind":"String","Scopes":"All"},"Value":"Office"}],
            "User":[{"Definition":{"Name":"Language","Kind":"Lookup","TypeName":"RemoteLanguages","Scopes":"All"},
            "Choices":{"01":"Greek","02":"English"},"Value":"01"},
            {"Definition":{"Name":"Note","Kind":"String","Scopes":"All"},"Value":"Home"},
            {"Definition":{"Name":"Count","Kind":"Integer","Scopes":"All"},"Value":"1"},
            {"Definition":{"Name":"Layout","Kind":"Object","Scopes":"All","EditorClassName":"%s"},"Value":"  {}  "},
            {"Definition":{"Name":"Preview","Kind":"Object","Scopes":"All"},"Value":"{}"}]}}
            """.formatted(Editor.class.getName());
    private final List<String> sent = new ArrayList<>();
    private ConfigDialog dialog;
    private CompletableFuture<Void> result;
    private ComboBox<?> cboScope;

    /** Represents the same object with different whitespace from its original packet. */
    public static class Editor extends ConfigDialogTest.ObjectEditor {
        //  ● Values
        /** Normalizes insignificant whitespace when reading the editor. */
        @Override
        public String saveValue() {
            return super.saveValue().strip();
        }
    }

    //  ● Fixture
    /** Closes windows left open by a test. */
    @AfterEach
    void cleanup() throws Exception {
        onFx(() -> {
            for (var window : List.copyOf(Window.getWindows())) {
                if (window instanceof ConfigDialog || window instanceof MessageBox) {
                    window.hide();
                }
            }
            return null;
        });
    }
    /** Records submissions and simulates a successful response. */
    private CompletionStage<Void> save(String text) {
        assertTrue(Platform.isFxApplicationThread());
        sent.add(text);
        return CompletableFuture.completedStage(null);
    }
    /** Opens a packet with controllable host callbacks. */
    private void open(String text, Function<String, CompletionStage<Void>> save,
                      Function<Window, CompletionStage<Void>> connection) throws Exception {
        TypeStore.register(Editor.class);
        onFx(() -> {
            result = ConfigDialog.showJsonModal(text, save, null, connection).toCompletableFuture();
            dialog = Window.getWindows().stream().filter(ConfigDialog.class::isInstance)
                    .map(ConfigDialog.class::cast).findFirst().orElseThrow();
            cboScope = (ComboBox<?>) dialog.getScene().lookup(".combo-box");
            return null;
        });
        ready();
    }
    /** Returns the object editor from its own tab. */
    private Editor editor() {
        return (Editor) ((TabPane) dialog.getScene().lookup(".tab-pane")).getTabs().get(1).getContent();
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
    /** Returns the visible scalar label and object tab caption in the current scope. */
    private List<String> captions() {
        var edtCurrency = field("Currency");
        var lblCurrency = dialog.getScene().getRoot().lookupAll(".label").stream().filter(Label.class::isInstance)
                .map(Label.class::cast).filter(lbl -> lbl.getLabelFor() == edtCurrency).findFirst().orElseThrow();
        var tabs = (TabPane) dialog.getScene().lookup(".tab-pane");
        return List.of(lblCurrency.getText(), tabs.getTabs().get(1).getText());
    }

    //  ● JSON settings
    /** Shows the literal name and the translated same-name key in different scopes after JSON transfer. */
    @Test
    void localizesOnlyExplicitKeys() throws Exception {
        var packet = new ConfigDialogPacket();
        for (var scope : List.of(ConfigScope.User, ConfigScope.Company)) {
            var currency = new ConfigPropertyDef().setKind(ConfigValueKind.String);
            currency.setName("Currency");
            var layout = new ConfigPropertyDef().setKind(ConfigValueKind.Object);
            layout.setName("Layout");
            if (scope == ConfigScope.Company) {
                currency.setTitleKey(currency.name());
                layout.setTitleKey(layout.name());
            }
            packet.scopes().put(scope, new ConfigDialogEntry[] {
                    new ConfigDialogEntry(currency, "EUR", null), new ConfigDialogEntry(layout, "{}", null)});
        }
        var previous = Texts.current();
        Texts.setCurrent(new ILocalizer() {
            /** Resolves a setting title. */
            @Override
            public String getText(String key) {
                return getText(key, key);
            }
            /** Supplies translations for the scalar label and object tab. */
            @Override
            public String getText(String key, String fallback) {
                return "Currency".equals(key) ? "Νόμισμα" : "Layout".equals(key) ? "Διάταξη" : fallback;
            }
            /** Uses the same test translations in all languages. */
            @Override
            public String getText(String languageId, String key, String fallback) {
                return getText(key, fallback);
            }
        });
        try {
            open(Json.serialize(packet), this::save, null);
            assertEquals(List.of("Currency", "Layout"), onFx(this::captions));
            select(ConfigScope.Company);
            ready();
            assertEquals(List.of("Νόμισμα", "Διάταξη"), onFx(this::captions));
            accept();
            result.get(5, TimeUnit.SECONDS);
            assertTrue(sent.isEmpty());
        } finally {
            Texts.setCurrent(previous);
        }
    }
    /** Lookup keys keep leading zeroes and unchanged normalized objects are omitted. */
    @Test
    void savesChangedKeys() throws Exception {
        open(PACKET, this::save, null);
        onFx(() -> {
            assertEquals(List.of(ConfigScope.Company, ConfigScope.User), cboScope.getItems());
            assertEquals(ConfigScope.User, cboScope.getValue());
            var cboLanguage = (ComboBox<?>) dialog.getScene().lookup("#Language");
            assertEquals(0, cboLanguage.getSelectionModel().getSelectedIndex());
            cboLanguage.getSelectionModel().select(1);
            field("Count").setText("01");
            field("Note").clear();
            return null;
        });
        accept();
        result.get(5, TimeUnit.SECONDS);
        assertEquals(1, sent.size());
        assertEquals(Map.of("Scope", "User", "Values", Map.of("Language", "02", "Note", "")),
                Json.deserialize(sent.getFirst(), Map.class));
    }
    /** A declined scope switch retains the exact custom control and its long draft. */
    @Test
    void savesCustomDraft() throws Exception {
        open(PACKET, this::save, null);
        String draft = "{\"data\":\"" + "x".repeat(900) + "\"}";
        var original = onFx(() -> {
            var tabs = (TabPane) dialog.getScene().lookup(".tab-pane");
            assertFalse(((TextArea) tabs.getTabs().get(2).getContent()).isEditable());
            editor().setText(draft);
            return editor();
        });
        select(ConfigScope.Company);
        answer("No");
        onFx(() -> {
            assertSame(original, editor());
            assertEquals(ConfigScope.User, cboScope.getValue());
            return null;
        });
        accept();
        result.get(5, TimeUnit.SECONDS);
        var changes = Json.deserialize(sent.getFirst(), ConfigDialogChanges.class);
        assertEquals(Map.of("Layout", draft), changes.values());
    }
    /** Confirming a switch drops the previous scope's changes. */
    @Test
    void savesOnlyCurrentScope() throws Exception {
        open(PACKET, this::save, null);
        onFx(() -> {
            editor().setText("[]");
            return null;
        });
        select(ConfigScope.Company);
        answer("Yes");
        onFx(() -> {
            assertEquals("Office", field("Note").getText());
            field("Note").setText("Company");
            return null;
        });
        accept();
        result.get(5, TimeUnit.SECONDS);
        var changes = Json.deserialize(sent.getFirst(), ConfigDialogChanges.class);
        assertEquals(ConfigScope.Company, changes.scope());
        assertEquals(Map.of("Note", "Company"), changes.values());
    }
    /** Empty scopes are selectable and require no submission. */
    @Test
    void usesFirstAvailableScope() throws Exception {
        open("""
                {"Scopes":{"System":[],"Company":[]}}
                """, this::save, null);
        assertEquals(ConfigScope.System, onFx(() -> cboScope.getValue()));
        accept();
        result.get(5, TimeUnit.SECONDS);
        assertTrue(sent.isEmpty());
    }
    /** The optional connection action runs with the dialog as owner and preserves drafts. */
    @Test
    void editsConnection() throws Exception {
        var pending = new CompletableFuture<Void>();
        open(PACKET, this::save, owner -> {
            assertSame(dialog, owner);
            return pending;
        });
        onFx(() -> {
            field("Note").setText("Draft");
            button(dialog, "Web API Address").fire();
            assertTrue(button(dialog, "Cancel").isDisabled());
            return null;
        });
        pending.complete(null);
        ready();
        onFx(() -> {
            assertEquals("Draft", field("Note").getText());
            field("Note").setText("Home");
            return null;
        });
        accept();
        result.get(5, TimeUnit.SECONDS);
        assertTrue(sent.isEmpty());
    }
    /** A failed submission leaves the draft ready for a deliberate retry. */
    @Test
    void retriesSave() throws Exception {
        var pending = new CompletableFuture<Void>();
        open(PACKET, text -> {
            sent.add(text);
            return sent.size() == 1 ? pending : CompletableFuture.completedStage(null);
        }, null);
        onFx(() -> {
            field("Note").setText("Draft");
            button(dialog, "OK").fire();
            button(dialog, "OK").fire();
            dialog.fireEvent(new WindowEvent(dialog, WindowEvent.WINDOW_CLOSE_REQUEST));
            assertTrue(dialog.isShowing());
            assertEquals(1, sent.size());
            return null;
        });
        pending.completeExceptionally(new IllegalStateException("Rejected"));
        ready();
        assertEquals("Draft", onFx(() -> field("Note").getText()));
        accept();
        result.get(5, TimeUnit.SECONDS);
        assertEquals(2, sent.size());
        assertEquals(sent.getFirst(), sent.getLast());
    }
    /** Ambiguous property names cannot be represented in a change map. */
    @Test
    void rejectsDuplicateNames() {
        assertThrows(IllegalArgumentException.class, () -> ConfigDialog.showJsonModal(
                PACKET.replace("Preview", "note"), this::save));
    }
}
