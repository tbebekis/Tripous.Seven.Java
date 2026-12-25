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
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CompletionStage;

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
import javafx.stage.WindowEvent;
import tripous.Strings;
import tripous.Texts;
import tripous.UserContext;
import tripous.data.Config;
import tripous.data.ConfigPropertyDef;
import tripous.data.ConfigScope;
import tripous.data.ConfigValueKind;
import tripous.data.DataRegistry;
import tripous.data.DataTableDef;
import tripous.data.DbConfig;
import tripous.data.SqlParams;
import tripous.data.SqlStores;

/** Edits registered settings for one owner at a time. */
public class ConfigDialog extends DialogWindow {
    /** Distinguishes application settings from an opening without a signed-in user. */
    private record Request(UserContext context, boolean applicationOnly) {
    }

    /** Holds one successful background load until the replacement editors are ready. */
    private record Page(String owner, List<ConfigSettingsPane.Setting> settings) {
    }

    private final BorderPane content = new BorderPane();
    private final ComboBox<ConfigScope> cboScope = new ComboBox<>();
    private final Label lblOwner = new Label();
    private final Label lblMessage = new Label();
    private final Button btnOK = new Button(Texts.L("OK"));
    private final Button btnCancel = new Button(Texts.L("Cancel"));
    private Request request;
    private ConfigScope scope;
    private ConfigSettingsPane settings;
    private boolean busy;

    //  ● Local settings
    /** Lists the scopes in presentation order, separately from their database identifiers. */
    private List<ConfigScope> editableScopes() {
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
    /** Resolves owner captions, definitions, effective values and lookup choices off the UI thread. */
    private Page load(ConfigScope target) {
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
            result.sort(Comparator.comparing((ConfigSettingsPane.Setting item) -> Strings.trim(item.definition().groupName()))
                    .thenComparing(item -> ConfigSettingsPane.title(item.definition())));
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
    /** Validates all controls before starting any local writes. */
    private void accept() {
        if (busy || settings == null) {
            return;
        }
        lblMessage.setText("");
        try {
            var values = settings.values();
            var target = scope;
            setBusy(true);
            CompletableFuture.runAsync(() -> save(target, values)).whenCompleteAsync((ignored, failure) -> {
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
        var header = new HBox(8, lblScope, cboScope, lblOwner);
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
    /** Selects User by default, or System for applications without accounts. */
    @Override
    protected CompletionStage<Void> windowInitialize() {
        request = inputData() instanceof Request input ? input
                : new Request(inputData() instanceof UserContext context ? context : null, false);
        cboScope.getItems().setAll(editableScopes());
        cboScope.valueProperty().addListener((observable, old, target) -> changeScope(target));
        setBusy(false);
        cboScope.getSelectionModel().selectFirst();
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
    /** Opens system settings without a user for an application with no accounts. */
    public static CompletionStage<Void> showApplicationSettings() {
        return showApplicationSettings(null);
    }
    /** Opens application-only settings with an explicit caller. */
    public static CompletionStage<Void> showApplicationSettings(EventTarget caller) {
        return DialogWindow.showModal(ConfigDialog.class, new Request(null, true), caller).thenAccept(info -> { });
    }
}
