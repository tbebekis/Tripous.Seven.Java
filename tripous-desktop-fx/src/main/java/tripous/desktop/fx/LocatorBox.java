/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.desktop.fx;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import java.util.concurrent.CompletionStage;
import java.util.function.Consumer;
import java.util.function.Function;

import javafx.scene.control.Button;
import javafx.scene.control.TextField;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import tripous.data.DataRow;
import tripous.data.DataView;
import tripous.data.LocatorDef;
import tripous.data.LocatorMapPlan;
import tripous.data.LocatorRequest;
import tripous.data.LocatorResult;

/** Searches a locator from its displayed fields and publishes the selected source row. */
public class LocatorBox extends HBox implements AutoCloseable {
    private final Map<String, TextField> editors = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
    private final List<Consumer<DataRow>> listeners = new ArrayList<>();
    private final Button btnMenu = new Button("...");
    private LocatorDef definition;
    private DataView DS;
    private Object keyValue;
    private boolean readOnly;
    private boolean closed;
    private final LocatorSearch search = new LocatorSearch(this, () -> DS == null ? null : DS.current(),
            () -> !readOnly && !closed, this::assignRow);
    private final Consumer<DataView.PositionChangedArgs> positionChanged = args -> search.invalidate();

    //  ● Editors
    /** Shows search prompts only in editable search fields. */
    private void applyReadOnly() {
        var fields = definition == null ? List.<String>of() : definition.getAllSearchFields();
        editors.forEach((name, edt) -> {
            boolean editable = !readOnly && fields.stream().anyMatch(name::equalsIgnoreCase);
            edt.setEditable(editable);
            edt.setPromptText(editable ? name : "");
        });
    }
    /** Writes display data without treating a stored question mark as a search. */
    private void display(String name, Object value) {
        var edt = editors.get(name);
        if (edt != null) {
            search.display(edt, value);
        }
    }
    /** Creates one field in the definition's result order. */
    private TextField createEditor(String name) {
        var edt = new TextField();
        edt.setPrefWidth(120);
        edt.setMinWidth(0);
        search.attach(edt, definition, name);
        return edt;
    }
    /** Updates the key and result fields before notifying the host. */
    private void assignRow(DataRow row) {
        keyValue = row.containsColumn(definition.keyField()) ? row.get(definition.keyField()) : null;
        refreshTargetBoxes(row);
        for (var listener : List.copyOf(listeners)) {
            listener.accept(row);
        }
    }

    //  ● Construction
    /** Creates an empty locator with a reusable menu button and read-only result grid. */
    public LocatorBox() {
        super(2);
        getStyleClass().add("locator-box");
        btnMenu.setFocusTraversable(false);
        btnMenu.getStyleClass().add("locator-box-menu-button");
    }

    //  ● Configuration
    /** Returns the definition supplying the search and display fields. */
    public LocatorDef locatorDef() {
        return definition;
    }
    /** Rebuilds the editors for a new definition. */
    public void setLocatorDef(LocatorDef value) {
        definition = value;
        rebuild();
    }
    /** Recreates the visible result fields, omitting the key. */
    public void rebuild() {
        search.detachEditors();
        keyValue = null;
        editors.clear();
        getChildren().clear();
        if (definition != null) {
            TextField last = null;
            for (String name : definition.getResultFields()) {
                if (!name.equalsIgnoreCase(definition.keyField())) {
                    last = createEditor(name);
                    editors.put(name, last);
                    getChildren().add(last);
                }
            }
            if (last != null) {
                setHgrow(last, Priority.ALWAYS);
            }
            getChildren().add(btnMenu);
            applyReadOnly();
        }
    }
    /** Returns the host's reference menu button. */
    public Button menuButton() {
        return btnMenu;
    }
    /** Returns whether the control blocks searches. */
    public boolean isReadOnly() {
        return readOnly;
    }
    /** Updates editability and cancels any outstanding search. */
    public void setReadOnly(boolean value) {
        if (value != readOnly) {
            readOnly = value;
            search.invalidate();
            applyReadOnly();
        }
    }
    /** Returns the selected or externally assigned key. */
    public Object keyValue() {
        return keyValue;
    }
    /** Displays a key without notifying selection listeners. */
    public void setKeyValue(Object value) {
        search.invalidate();
        keyValue = value;
    }
    /** Returns the borrowed context view, or null for a standalone search. */
    public DataView contextRowProvider() {
        return DS;
    }
    /** Uses the current row of a borrowed view for request parameters. */
    public void setContextRowProvider(DataView value) {
        search.invalidate();
        if (DS != null) {
            DS.removePositionListener(positionChanged);
        }
        DS = closed ? null : value;
        if (DS != null) {
            DS.addPositionListener(positionChanged);
        }
    }
    /** Supplies an asynchronous search whose returned result belongs to this control. Null restores local search. */
    public void setRemoteSearchAsync(Function<LocatorRequest, CompletionStage<LocatorResult>> value) {
        search.setRemoteSearchAsync(value);
    }

    //  ● Display
    /** Updates one displayed field without launching a search. */
    public void setTargetBoxValue(String fieldName, Object value) {
        display(fieldName, value);
    }
    /** Clears the visible fields without changing the key. */
    public void clearTargetBoxes() {
        editors.keySet().forEach(name -> display(name, null));
    }
    /** Displays a source row by locator field name. */
    public void refreshTargetBoxes(DataRow row) {
        editors.keySet().forEach(name -> display(name, row != null && row.containsColumn(name) ? row.get(name) : null));
    }
    /** Displays mapped target values from a work row. */
    public void refreshTargetBoxes(DataRow row, LocatorMapPlan plan) {
        clearTargetBoxes();
        if (row != null && plan != null) {
            for (var item : plan.items()) {
                if (row.containsColumn(item.targetField())) {
                    display(item.sourceField(), row.get(item.targetField()));
                }
            }
        }
    }

    //  ● Subscriptions
    /** Observes the selected source row synchronously, before the result table is released. */
    public void addRowSelectedListener(Consumer<DataRow> listener) {
        listeners.add(Objects.requireNonNull(listener));
    }
    /** Stops observing selections. */
    public void removeRowSelectedListener(Consumer<DataRow> listener) {
        listeners.remove(listener);
    }

    //  ● Lifetime
    /** Invalidates remote calls, detaches the borrowed view and releases any popup result. */
    @Override
    public void close() {
        if (!closed) {
            closed = true;
            setContextRowProvider(null);
            search.close();
            listeners.clear();
            setReadOnly(true);
        }
    }
}
