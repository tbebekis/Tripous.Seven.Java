/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.desktop.fx;

import java.sql.SQLException;
import java.util.EnumMap;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CompletionStage;
import java.util.function.Supplier;

import javafx.application.Platform;
import javafx.event.EventTarget;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Control;
import javafx.scene.control.Label;
import javafx.scene.control.PasswordField;
import javafx.scene.control.Tab;
import javafx.scene.control.TabPane;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.WindowEvent;
import tripous.Strings;
import tripous.Texts;
import tripous.data.DbConAdapter;
import tripous.data.DbConAdapters;
import tripous.data.DbConProp;
import tripous.data.DbConPropDef;
import tripous.data.DbConPropType;
import tripous.data.DbConProps;
import tripous.data.DbConnectionInfo;
import tripous.data.DbServerType;
import tripous.data.SqlProviders;

/** Edits a Tripous connection or displays its public summary. */
public class DbConnectionEditDialog extends DialogWindow {
    /** Supplies an editable target or only the public fields for an information request. */
    private record Request(DbConnectionInfo target, String name, DbServerType provider, int timeout, boolean allowTest) {
    }

    /** Retains the initial editor representation separately from the original connection property. */
    private record Editor(Supplier<String> read, String initial) {
    }

    private final TextField edtName = new TextField();
    private final ComboBox<DbServerType> cboProvider = new ComboBox<>();
    private final TextField edtTimeout = new TextField();
    private final TextArea edtPreview = new TextArea();
    private final Label lblMessage = new Label();
    private final GridPane fields = new GridPane();
    private final Tab tabProperties = new Tab(Texts.L("Properties"), fields);
    private final Tab tabPreview = new Tab(Texts.L("Connection String"), edtPreview);
    private final TabPane tabs = new TabPane(tabProperties);
    private final Button btnTest = new Button(Texts.L("Test Connection"));
    private final Button btnOK = new Button(Texts.L("OK"));
    private final Button btnCancel = new Button(Texts.L("Cancel"));
    private final VBox content = new VBox(10);
    private final EnumMap<DbConPropType, Editor> editors = new EnumMap<>(DbConPropType.class);
    private Request request;
    private DbConAdapter adapter;
    private DbConProps original;
    private boolean busy;

    //  ● Layout
    /** Places a caption and its control in keyboard order. */
    private void addField(String caption, Control control) {
        var lbl = new Label(Texts.L(caption));
        lbl.setLabelFor(control);
        control.setMaxWidth(Double.MAX_VALUE);
        GridPane.setHgrow(control, Priority.ALWAYS);
        fields.addRow(fields.getRowCount(), lbl, control);
    }
    /** Builds controls from the selected adapter without changing the caller's connection. */
    private void applyProvider() {
        fields.getChildren().removeIf(node -> GridPane.getRowIndex(node) >= 2);
        editors.clear();
        edtPreview.clear();
        lblMessage.setText("");
        adapter = DbConAdapters.get(cboProvider.getValue());
        original = null;
        try {
            original = adapter.serverType() == request.provider()
                    ? adapter.parse(request.target().connectionString()) : new DbConProps();
        } catch (IllegalArgumentException invalid) {
            lblMessage.setText(Texts.L("Invalid connection string."));
        }
        btnOK.setDisable(original == null);
        btnTest.setDisable(original == null);
        if (original != null) {
            for (var def : adapter.propDefs()) {
                addProperty(def);
            }
        }
        addField("Cmd Timeout (secs)", edtTimeout);
    }
    /** Preserves omitted options on existing connections and uses defaults on new ones. */
    private void addProperty(DbConPropDef def) {
        var type = def.propType();
        var prop = original.find(type);
        String value = prop != null ? prop.value() : original.size() == 0 ? def.defaultValue() : "";
        Control control;
        Supplier<String> read;
        if (type == DbConPropType.IntegratedSecurity || type == DbConPropType.TrustServerCertificate) {
            // Some adapters recognize imported flags that their JDBC drivers cannot accept.
            if (def.nativeKey() == null && prop == null) {
                return;
            }
            var chValue = new CheckBox();
            chValue.setSelected(Boolean.parseBoolean(value));
            control = chValue;
            read = () -> chValue.isSelected() ? "True" : def.nativeKey() == null ? "" : "False";
        } else if (type == DbConPropType.SslMode) {
            var cboMode = new ComboBox<String>();
            cboMode.getItems().setAll(def.validValues());
            if (original.size() == 0) {
                cboMode.getSelectionModel().selectFirst();
            } else if (!value.isEmpty()) {
                cboMode.setValue(value);
            }
            control = cboMode;
            read = () -> Objects.toString(cboMode.getValue(), "");
        } else {
            var edtValue = type == DbConPropType.Password ? new PasswordField() : new TextField();
            edtValue.setText(value);
            control = edtValue;
            read = type == DbConPropType.Password ? edtValue::getText : () -> Strings.trim(edtValue.getText());
        }
        control.setId(type.name());
        addField(def.label(), control);
        editors.put(type, new Editor(read, read.get()));
    }

    //  ● Connection properties
    /** Preserves untouched options in their original order and appends edited properties. */
    private DbConProps properties() {
        var result = new DbConProps();
        var changes = new DbConProps();
        for (var def : adapter.propDefs()) {
            var type = def.propType();
            var editor = editors.get(type);
            if (editor != null) {
                String value = editor.read().get();
                if (original.size() == 0 || !Objects.equals(value, editor.initial())) {
                    var prop = original.find(type);
                    changes.add(new DbConProp(type, prop == null ? null : prop.keyword(), value));
                }
            }
        }
        for (var prop : original) {
            if (changes.find(prop.propType()) == null) {
                result.add(prop);
            }
        }
        for (var prop : changes) {
            if (!prop.value().isEmpty()) {
                result.add(prop);
            }
        }
        return result;
    }
    /** Shows a read-only preview without exposing passwords, extra values or raw parser errors. */
    private void preview() {
        try {
            if (original == null) {
                edtPreview.clear();
                return;
            }
            var masked = new DbConProps();
            for (var prop : properties()) {
                boolean sensitive = prop.propType() == DbConPropType.Password || prop.propType() == DbConPropType.Other;
                masked.add(sensitive ? new DbConProp(prop.propType(), prop.keyword(), "********") : prop);
            }
            edtPreview.setText(adapter.toConnectionString(masked));
        } catch (IllegalArgumentException invalid) {
            edtPreview.setText(Texts.L("Invalid connection string."));
        }
    }
    /** Brings validation feedback back to the property page. */
    private void reject(String message) {
        tabs.getSelectionModel().select(tabProperties);
        lblMessage.setText(message);
    }
    /** Validates a single draft before either testing or accepting it. */
    private void submit(boolean test) {
        if (busy || request.target() == null || original == null || test && !request.allowTest()) {
            return;
        }
        String name = Strings.trim(edtName.getText());
        if (name.isEmpty()) {
            reject(Texts.L("Name is required."));
            return;
        }
        int timeout;
        try {
            timeout = Integer.parseInt(Strings.trim(edtTimeout.getText()));
            if (timeout < 0) {
                throw new NumberFormatException();
            }
        } catch (NumberFormatException invalid) {
            reject(Texts.L("Command timeout must be a non-negative integer."));
            edtTimeout.requestFocus();
            return;
        }
        var props = properties();
        for (var def : adapter.propDefs()) {
            if (def.isRequired() && (!props.hasProp(def.propType()) || Strings.trim(props.getValue(def.propType())).isEmpty())) {
                reject(Texts.L(def.label()) + " " + Texts.L("is required."));
                return;
            }
        }
        String text;
        try {
            text = adapter.toConnectionString(props);
        } catch (IllegalArgumentException invalid) {
            reject(Texts.L("Invalid connection string."));
            return;
        }
        if (test) {
            testConnection(adapter, text);
            return;
        }
        var target = request.target();
        synchronized (target) {
            target.setName(name);
            target.setDbServerType(adapter.serverType());
            target.setCommandTimeoutSeconds(timeout);
            target.setConnectionString(text);
        }
        setModalResult(ModalResult.Ok);
    }
    /** Checks a snapshot off JavaFX and prevents competing actions through completion. */
    private void testConnection(DbConAdapter selected, String text) {
        busy = true;
        content.setDisable(true);
        lblMessage.setText(Texts.L("Testing connection..."));
        CompletableFuture.runAsync(() -> {
            try {
                SqlProviders.getSqlProvider(selected.serverType()).ensureConnection(selected.toJdbcConnectionSettings(text));
            } catch (SQLException failure) {
                throw new CompletionException(failure);
            }
        }).whenCompleteAsync((ignored, failure) -> {
            busy = false;
            if (isShowing()) {
                content.setDisable(false);
                lblMessage.setText(Texts.L(failure == null ? "Connection succeeded." : "Connection failed."));
            }
        }, Platform::runLater);
    }

    //  ● Construction
    /** Builds the properties, masked preview and dialog actions. */
    public DbConnectionEditDialog() {
        setResizable(false);
        fields.setHgap(12);
        fields.setVgap(8);
        fields.setPadding(new Insets(12));
        addField("Name", edtName);
        addField("Provider", cboProvider);
        edtPreview.setEditable(false);
        edtPreview.setWrapText(true);
        tabs.setTabClosingPolicy(TabPane.TabClosingPolicy.UNAVAILABLE);
        VBox.setVgrow(tabs, Priority.ALWAYS);
        lblMessage.setWrapText(true);
        lblMessage.setId("lblMessage");
        btnTest.setOnAction(event -> submit(true));
        btnOK.setDefaultButton(true);
        btnOK.setOnAction(event -> submit(false));
        btnCancel.setCancelButton(true);
        btnCancel.setOnAction(event -> {
            if (!busy) {
                setModalResult(ModalResult.Cancel);
            }
        });
        content.setPadding(new Insets(16));
        setScene(new Scene(content));
        // GTK fixes the initial size of a non-resizable window before windowInitialize runs.
        addEventHandler(WindowEvent.WINDOW_SHOWING, event -> {
            request = (Request) inputData();
            content.setPrefSize(560, request.target() == null ? 280 : 540);
        });
        addEventFilter(WindowEvent.WINDOW_CLOSE_REQUEST, event -> {
            if (busy) {
                event.consume();
            }
        });
    }

    //  ● Initialization
    /** Limits an information request to the three public fields. */
    @Override
    protected CompletionStage<Void> windowInitialize() {
        boolean info = request.target() == null;
        setTitle(Texts.L(info ? "Connection Info" : "Database Connection"));
        edtName.setText(request.name());
        edtTimeout.setText(Integer.toString(request.timeout()));
        cboProvider.setValue(request.provider());
        var spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        var buttons = new HBox(8, spacer, btnCancel);
        buttons.setAlignment(Pos.CENTER_RIGHT);
        if (info) {
            edtName.setEditable(false);
            edtTimeout.setEditable(false);
            cboProvider.setDisable(true);
            addField("Cmd Timeout (secs)", edtTimeout);
            btnCancel.setText(Texts.L("Close"));
        } else {
            cboProvider.getItems().setAll(DbServerType.values());
            cboProvider.valueProperty().addListener((observable, old, value) -> applyProvider());
            applyProvider();
            tabs.getTabs().add(tabPreview);
            tabPreview.setOnSelectionChanged(event -> {
                if (tabPreview.isSelected()) {
                    preview();
                }
            });
            buttons.getChildren().add(1, btnOK);
            if (request.allowTest()) {
                buttons.getChildren().addFirst(btnTest);
            }
        }
        content.getChildren().setAll(tabs, lblMessage, buttons);
        Ui.center(this);
        btnCancel.requestFocus();
        return CompletableFuture.completedStage(null);
    }

    //  ● Modal display
    /** Opens the connection editor with the default owner. */
    public static CompletionStage<Boolean> showModal(DbConnectionInfo connectionInfo) {
        return showModal(connectionInfo, null);
    }
    /** Opens the connection editor with testing enabled. */
    public static CompletionStage<Boolean> showModal(DbConnectionInfo connectionInfo, EventTarget caller) {
        return showModal(connectionInfo, caller, true);
    }
    /** Updates the supplied connection only on OK. Remote clients can suppress local testing. */
    public static CompletionStage<Boolean> showModal(DbConnectionInfo connectionInfo, EventTarget caller, boolean allowConnectionTest) {
        var target = Objects.requireNonNull(connectionInfo, "connectionInfo");
        var input = new Request(target, target.name(), target.dbServerType(), target.commandTimeoutSeconds(), allowConnectionTest);
        return DialogWindow.showModal(DbConnectionEditDialog.class, input, caller).thenApply(DialogInfo::result);
    }
    /** Shows the public connection summary without requesting credentials. */
    public static CompletionStage<Void> showInfo(String name, DbServerType provider, int commandTimeout, EventTarget caller) {
        var input = new Request(null, name, Objects.requireNonNull(provider, "provider"), commandTimeout, false);
        return DialogWindow.showModal(DbConnectionEditDialog.class, input, caller).thenAccept(info -> { });
    }
}
