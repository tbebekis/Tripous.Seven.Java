/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.desktop.fx;

import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeSet;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CompletionStage;
import java.util.function.Function;

import javafx.application.Platform;
import javafx.event.EventTarget;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.stage.Window;
import javafx.stage.WindowEvent;
import tripous.Json;
import tripous.Strings;
import tripous.Texts;
import tripous.UserContext;
import tripous.data.Config;
import tripous.data.ConfigDialogChanges;
import tripous.data.ConfigDialogPacket;
import tripous.data.ConfigPropertyDef;
import tripous.data.ConfigScope;
import tripous.data.ConfigValueKind;
import tripous.data.DataRegistry;
import tripous.data.DataTableDef;
import tripous.data.DbConfig;
import tripous.data.LookupItem;
import tripous.data.SqlParams;
import tripous.data.SqlStores;

/** Edits registered or server-supplied settings for one owner at a time. */
public class ConfigDialog extends DialogWindow {
    /** Distinguishes application settings from an opening without a signed-in user. */
    private record Request(UserContext context, boolean applicationOnly) {
    }

    /** Keeps the packet and host callbacks specific to this opening. */
    private record JsonRequest(ConfigDialogPacket packet, Function<String, ? extends CompletionStage<Void>> save,
                               Function<Window, ? extends CompletionStage<Void>> editConnection) {
    }

    /** Holds one successful background load until the replacement editors are ready. */
    private record Page(String owner, List<ConfigSettingsPane.Setting> settings) {
    }

    private final HBox header = new HBox(8);
    private final BorderPane content = new BorderPane();
    private final ComboBox<ConfigScope> cboScope = new ComboBox<>();
    private final Label lblOwner = new Label();
    private final Label lblMessage = new Label();
    private final Button btnOK = new Button(Texts.L("OK"));
    private final Button btnCancel = new Button(Texts.L("Cancel"));
    private Request request;
    private JsonRequest remote;
    private ConfigScope scope;
    private ConfigSettingsPane settings;
    private boolean busy;

    //  ● Settings sources
    /** Lists the scopes in presentation order, separately from their database identifiers. */
    private List<ConfigScope> editableScopes() {
        if (remote != null) {
            return List.copyOf(remote.packet().scopes().keySet());
        }
        if (request.applicationOnly()) {
            return List.of(ConfigScope.System);
        }
        var context = request.context();
        var user = context == null ? null : context.currentUser();
        if (user == null || Strings.trim(user.id()).isEmpty()) {
            return List.of();
        }
        var result = new ArrayList<ConfigScope>();
        result.add(ConfigScope.User);
        if (user.isAdmin() || user.isGod()) {
            if (!Strings.trim(context.companyId()).isEmpty()) {
                result.add(ConfigScope.Company);
            }
            result.add(ConfigScope.System);
        }
        return result;
    }
    /** Reads packet choices as their original string keys without consulting the local registry. */
    private Page packetPage(ConfigScope target) {
        var settings = new ArrayList<ConfigSettingsPane.Setting>();
        for (var entry : remote.packet().scopes().get(target)) {
            var choices = new ArrayList<LookupItem>();
            if (entry.choices() != null) {
                entry.choices().forEach((key, caption) -> choices.add(new LookupItem(key, caption)));
            }
            settings.add(new ConfigSettingsPane.Setting(entry.definition(), entry.value(), choices));
        }
        return new Page("", settings);
    }
    /** Resolves owner captions, definitions, effective values and lookup choices off the UI thread. */
    private Page load(ConfigScope target) {
        if (remote != null) {
            return packetPage(target);
        }
        try {
            var context = request.context();
            var store = SqlStores.createDefaultSqlStore();
            String owner = switch (target) {
                case User -> context.currentUser().userName();
                case System -> request.applicationOnly() ? Texts.L("Application") : Config.SYSTEM_OWNER_KEY;
                case Company -> {
                    String table = DbConfig.sysCompanyTableName();
                    DataTableDef.validateIdentifier(table);
                    yield store.stringResult("SELECT Name FROM " + table + " WHERE Id = :Id", null,
                            new SqlParams().add("Id", context.companyId()));
                }
            };
            var result = new ArrayList<ConfigSettingsPane.Setting>();
            for (var def : DataRegistry.configProperties()) {
                if (def.canAccess(context) && def.supportsScope(target)) {
                    String value = Config.getValue(def.name(), target, context, store);
                    if (value == null) {
                        value = Config.getValue(def.name(), context, store);
                    }
                    result.add(new ConfigSettingsPane.Setting(def, value, def.kind() == ConfigValueKind.Lookup
                            ? DataRegistry.lookups().get(def.typeName()).create().getList() : List.of()));
                }
            }
            return new Page(owner, result);
        } catch (SQLException failure) {
            throw new CompletionException(failure);
        }
    }
    /** Uses the same access checks and per-property transactions as other Config callers. */
    private void save(ConfigScope target, Map<ConfigPropertyDef, String> values) {
        try {
            var store = SqlStores.createDefaultSqlStore();
            for (var entry : values.entrySet()) {
                var def = entry.getKey();
                if (request.applicationOnly()) {
                    Config.setApplicationValue(def.name(), entry.getValue(), store);
                } else {
                    Config.setValue(def.name(), entry.getValue(), target, request.context(), store);
                }
            }
        } catch (SQLException failure) {
            throw new CompletionException(failure);
        }
    }
    /** Sends only modified values from the current scope and leaves an unchanged packet untouched. */
    private CompletionStage<Void> submit() {
        var values = settings.values(remote != null);
        var target = scope;
        if (remote == null) {
            return CompletableFuture.runAsync(() -> save(target, values));
        }
        if (values.isEmpty()) {
            return CompletableFuture.completedStage(null);
        }
        var changes = new LinkedHashMap<String, String>();
        values.forEach((def, value) -> changes.put(def.name(), value));
        return remote.save().apply(Json.serialize(new ConfigDialogChanges(target, changes)));
    }
    /** Validates packet structure and rejects ambiguous names before displaying any editor. */
    private static ConfigDialogPacket readPacket(String text) {
        var packet = Json.deserialize(text, ConfigDialogPacket.class);
        if (packet == null || packet.scopes() == null) {
            throw new IllegalArgumentException("The settings packet is empty.");
        }
        for (var entries : packet.scopes().values()) {
            if (entries == null) {
                throw new IllegalArgumentException("Missing settings array.");
            }
            var names = new TreeSet<String>(String.CASE_INSENSITIVE_ORDER);
            for (var entry : entries) {
                if (entry == null || entry.definition() == null) {
                    throw new IllegalArgumentException("Missing setting definition.");
                }
                var def = entry.definition();
                def.checkDescriptor();
                if (!names.add(def.name())) {
                    throw new IllegalArgumentException("Duplicate setting: " + def.name());
                }
            }
        }
        return packet;
    }

    //  ● Dialog operations
    /** Blocks competing actions and window close during a scope transition or save. */
    private void setBusy(boolean value) {
        busy = value;
        content.setDisable(value);
        btnOK.setDisable(value || settings == null);
    }
    /** Restores the loaded scope and reports a failure without replacing any draft. */
    private void finish(Throwable failure) {
        if (!isShowing()) {
            return;
        }
        if (failure != null) {
            var cause = failure instanceof CompletionException ? failure.getCause() : failure;
            lblMessage.setText(Objects.toString(cause.getMessage(), cause.getClass().getSimpleName()));
        }
        cboScope.setValue(scope);
        setBusy(false);
        if (failure == null) {
            btnCancel.requestFocus();
        }
    }
    /** Installs controls only after the new page has loaded and all custom editors have initialized. */
    private void display(ConfigScope target, Page page) {
        if (isShowing()) {
            page.settings().sort(Comparator.comparing((ConfigSettingsPane.Setting item) ->
                    Strings.trim(item.definition().groupName())).thenComparing(item ->
                    ConfigSettingsPane.title(item.definition())));
            var next = new ConfigSettingsPane(page.settings());
            content.setCenter(next);
            settings = next;
            scope = target;
            lblOwner.setText(Strings.trim(page.owner()).isEmpty() ? "" : Texts.L("Owner") + ": " + page.owner());
        }
    }
    /** Prompts before discarding a draft and keeps the original pane on refusal or failure. */
    private void changeScope(ConfigScope target) {
        if (busy || target == scope || !cboScope.getItems().contains(target)) {
            return;
        }
        setBusy(true);
        lblMessage.setText("");
        try {
            var confirm = settings != null && settings.hasChanges()
                    ? MessageBox.yesNo(Texts.L("Discard unsaved changes and switch scope?"), this)
                    : CompletableFuture.completedStage(true);
            confirm.thenCompose(yes -> yes && isShowing()
                    ? CompletableFuture.supplyAsync(() -> load(target))
                            .thenAcceptAsync(page -> display(target, page), Platform::runLater)
                    : CompletableFuture.completedStage(null))
                    .whenCompleteAsync((ignored, failure) -> finish(failure), Platform::runLater);
        } catch (RuntimeException failure) {
            finish(failure);
        }
    }
    /** Lets the host edit the server address without replacing the current settings page. */
    private void editRemoteConnection() {
        if (busy) {
            return;
        }
        setBusy(true);
        lblMessage.setText("");
        try {
            remote.editConnection().apply(this).whenCompleteAsync((ignored, failure) -> finish(failure), Platform::runLater);
        } catch (RuntimeException failure) {
            finish(failure);
        }
    }
    /** Keeps the dialog open on validation or persistence failure in either mode. */
    private void accept() {
        if (busy || settings == null) {
            return;
        }
        lblMessage.setText("");
        try {
            setBusy(true);
            submit().whenCompleteAsync((ignored, failure) -> {
                finish(failure);
                if (failure == null && isShowing()) {
                    setModalResult(ModalResult.Ok);
                }
            }, Platform::runLater);
        } catch (RuntimeException failure) {
            finish(failure);
        }
    }

    //  ● Construction
    /** Builds the scope selector, settings area and standard modal buttons. */
    public ConfigDialog() {
        setTitle(Texts.L("Application Settings"));
        setMinWidth(760);
        setMinHeight(500);
        var lblScope = new Label(Texts.L("Scope"));
        lblScope.setLabelFor(cboScope);
        cboScope.setPrefWidth(140);
        header.getChildren().addAll(lblScope, cboScope, lblOwner);
        header.setAlignment(Pos.CENTER_LEFT);
        btnOK.setDefaultButton(true);
        btnOK.setOnAction(event -> accept());
        btnCancel.setCancelButton(true);
        btnCancel.setOnAction(event -> setModalResult(ModalResult.Cancel));
        lblMessage.setWrapText(true);
        lblMessage.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(lblMessage, Priority.ALWAYS);
        var footer = new HBox(8, lblMessage, btnOK, btnCancel);
        footer.setAlignment(Pos.CENTER_RIGHT);
        content.setPadding(new Insets(8));
        content.setTop(header);
        content.setBottom(footer);
        header.setPadding(new Insets(0, 0, 8, 0));
        footer.setPadding(new Insets(8, 0, 0, 0));
        setScene(new Scene(content, 900, 640));
        setBusy(true);
        addEventHandler(WindowEvent.WINDOW_SHOWN, event -> Ui.center(this));
        addEventFilter(WindowEvent.WINDOW_CLOSE_REQUEST, event -> {
            if (busy) {
                event.consume();
            }
        });
    }

    //  ● Initialization
    /** Prefers User when available and otherwise selects the first supplied scope. */
    @Override
    protected CompletionStage<Void> windowInitialize() {
        if (inputData() instanceof JsonRequest json) {
            remote = json;
            if (remote.editConnection() != null) {
                var btnRemoteConnection = new Button(Texts.L("Web API Address"));
                btnRemoteConnection.setOnAction(event -> editRemoteConnection());
                header.getChildren().add(btnRemoteConnection);
            }
        } else {
            request = inputData() instanceof Request input ? input
                    : new Request(inputData() instanceof UserContext context ? context : null, false);
        }
        cboScope.getItems().setAll(editableScopes());
        cboScope.valueProperty().addListener((observable, old, target) -> changeScope(target));
        setBusy(false);
        if (cboScope.getItems().contains(ConfigScope.User)) {
            cboScope.setValue(ConfigScope.User);
        } else {
            cboScope.getSelectionModel().selectFirst();
        }
        btnCancel.requestFocus();
        return CompletableFuture.completedStage(null);
    }

    //  ● Modal display
    /** Opens the signed-in user's settings with the default owner. */
    public static CompletionStage<Void> showModal(UserContext context) {
        return showModal(context, null);
    }
    /** Opens the signed-in user's settings with the supplied caller. */
    public static CompletionStage<Void> showModal(UserContext context, EventTarget caller) {
        return DialogWindow.showModal(ConfigDialog.class, new Request(context, false), caller).thenAccept(info -> { });
    }
    /** Opens a server settings packet with the default owner. */
    public static CompletionStage<Void> showJsonModal(String text, Function<String, ? extends CompletionStage<Void>> saveJson) {
        return showJsonModal(text, saveJson, null);
    }
    /** Opens a server settings packet with an explicit caller. */
    public static CompletionStage<Void> showJsonModal(String text, Function<String, ? extends CompletionStage<Void>> saveJson,
                                                       EventTarget caller) {
        return showJsonModal(text, saveJson, caller, null);
    }
    /** Invokes host callbacks on the JavaFX thread and awaits their asynchronous completion. */
    public static CompletionStage<Void> showJsonModal(String text, Function<String, ? extends CompletionStage<Void>> saveJson,
                                                       EventTarget caller,
                                                       Function<Window, ? extends CompletionStage<Void>> editRemoteConnection) {
        Objects.requireNonNull(saveJson, "saveJson");
        var input = new JsonRequest(readPacket(text), saveJson, editRemoteConnection);
        return DialogWindow.showModal(ConfigDialog.class, input, caller).thenAccept(info -> { });
    }
    /** Opens system settings without a user for an application with no accounts. */
    public static CompletionStage<Void> showApplicationSettings() {
        return showApplicationSettings(null);
    }
    /** Opens application-only settings with an explicit caller. */
    public static CompletionStage<Void> showApplicationSettings(EventTarget caller) {
        return DialogWindow.showModal(ConfigDialog.class, new Request(null, true), caller).thenAccept(info -> { });
    }
}
