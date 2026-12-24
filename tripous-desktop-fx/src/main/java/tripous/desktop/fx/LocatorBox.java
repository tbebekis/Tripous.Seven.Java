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

import javafx.application.Platform;
import javafx.scene.control.Button;
import javafx.scene.control.TableRow;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.stage.Popup;
import tripous.Strings;
import tripous.Texts;
import tripous.data.DataRow;
import tripous.data.DataView;
import tripous.data.LocatorContext;
import tripous.data.LocatorDef;
import tripous.data.LocatorMapPlan;
import tripous.data.LocatorRequest;
import tripous.data.LocatorResult;
import tripous.data.LocatorResultStatus;
import tripous.data.Locators;

/** Searches a locator from its displayed fields and publishes the selected source row. */
public class LocatorBox extends HBox implements AutoCloseable {
    private final Map<String, TextField> editors = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
    private final List<Consumer<DataRow>> listeners = new ArrayList<>();
    private final Consumer<DataView.PositionChangedArgs> positionChanged = args -> invalidateSearch();
    private final Button btnMenu = new Button("...");
    private final Popup popup = new Popup();
    private final TableView<DataRow> grid = new TableView<>();
    private LocatorDef definition;
    private DataView DS;
    private Object keyValue;
    private Function<LocatorRequest, CompletionStage<LocatorResult>> remoteSearch;
    private GridBinder binder;
    private LocatorResult displayed;
    private TextField origin;
    private long revision;
    private boolean readOnly;
    private boolean updating;
    private boolean closed;

    //  ● Editors
    /** Makes only declared search fields writable. */
    private void applyReadOnly() {
        var fields = definition == null ? List.<String>of() : definition.getAllSearchFields();
        editors.forEach((name, edt) -> edt.setEditable(!readOnly && fields.stream().anyMatch(name::equalsIgnoreCase)));
    }
    /** Writes display data without treating a stored question mark as a search. */
    private void display(String name, Object value) {
        var edt = editors.get(name);
        if (edt != null) {
            boolean previous = updating;
            updating = true;
            try {
                edt.setText(Objects.toString(value, ""));
            } finally {
                updating = previous;
            }
        }
    }
    /** Creates one field in the definition's result order. */
    private TextField createEditor(String name) {
        var edt = new TextField();
        edt.setPromptText(name);
        edt.setPrefWidth(120);
        edt.setMinWidth(0);
        edt.textProperty().addListener((sender, previous, text) -> {
            if (updating || editors.get(name) != edt) {
                return;
            }
            invalidateSearch();
            String term = Strings.trim(text);
            if (edt.isEditable() && term.endsWith("?")) {
                long version = revision;
                int end = term.length();
                while (end > 0 && term.charAt(end - 1) == '?') {
                    end--;
                }
                String search = Strings.trim(term.substring(0, end));
                // Finish the JavaFX text edit before a single result replaces its contents.
                Platform.runLater(() -> search(edt, name, search, version));
            }
        });
        edt.addEventFilter(KeyEvent.KEY_PRESSED, this::handleKey);
        return edt;
    }

    //  ● Search
    /** Invalidates pending completions and drops the previous popup projection. */
    private void invalidateSearch() {
        revision++;
        popup.hide();
        releaseResults();
    }
    /** Requires a live, writable control on the original search revision. */
    private boolean isCurrent(long version) {
        return version == revision && !closed && !readOnly && !isDisabled() && definition != null
                && getScene() != null && getScene().getWindow() != null && getScene().getWindow().isShowing();
    }
    /** Executes a local request or hands it to the host's asynchronous provider. */
    private void search(TextField edt, String name, String term, long version) {
        if (!isCurrent(version)) {
            return;
        }
        DataRow row;
        try {
            row = DS == null ? null : DS.current();
        } catch (IllegalStateException failure) {
            report(failure);
            return;
        }
        var context = new LocatorContext(definition.name());
        if (row != null) {
            context.params().put("Row", row);
            context.params().put("DataRow", row);
        }
        var request = new LocatorRequest();
        request.setContext(context);
        request.setSearchField(name);
        request.setSearchTerm(term);
        request.setMultiRow(true);
        LocatorResult local;
        try {
            if (remoteSearch != null) {
                remoteSearch.apply(request).whenComplete((result, failure) ->
                        Platform.runLater(() -> complete(edt, version, row, result, failure)));
                return;
            }
            local = Locators.execute(definition, request);
        } catch (Exception failure) {
            complete(edt, version, row, null, failure);
            return;
        }
        complete(edt, version, row, local, null);
    }
    /** Consumes even obsolete results on the JavaFX thread. Only an open popup keeps its result. */
    private void complete(TextField edt, long version, DataRow row, LocatorResult result, Throwable failure) {
        try {
            if (!isCurrent(version) || (DS != null && DS.current() != row)) {
                return;
            }
            if (failure != null) {
                report(failure);
            } else if (result == null) {
                report(new IllegalStateException("Missing locator result."));
            } else if (result.hasSingleResult() && result.table() != null) {
                assignRow(result.table().rows().getFirst());
            } else if (result.hasMultipleResults() && result.table() != null) {
                openPopup(edt, result);
            } else if (result.status() == LocatorResultStatus.NoResult || result.hasTooManyResults()) {
                String message = Strings.trim(result.message());
                if (message.isEmpty()) {
                    message = result.hasTooManyResults() ? Texts.L("Too many results.") : Texts.L("No rows found.");
                }
                LogBox.appendLine("Locator: " + message);
                MessageBox.info(message, this);
            } else {
                String message = Strings.trim(result.message());
                report(new IllegalStateException(message.isEmpty() ? "Invalid locator result." : message));
            }
        } catch (RuntimeException error) {
            invalidateSearch();
            report(error);
        } finally {
            if (result != null && result != displayed) {
                result.close();
            }
        }
    }
    /** Routes lookup failures through the desktop log and dialog service. */
    private void report(Throwable failure) {
        LogBox.appendLine(failure);
        MessageBox.error(Objects.toString(failure.getMessage(), failure.toString()), this);
    }

    //  ● Popup
    /** Projects only the visible list fields and selects the first match. */
    private void openPopup(TextField edt, LocatorResult result) {
        var columns = new ArrayList<GridColumnDef>();
        for (String name : definition.getListVisibleFields()) {
            var col = result.table().findColumn(name);
            if (col != null) {
                columns.add(GridColumnDef.from(col).setVisibleIndex(columns.size()));
            }
        }
        if (columns.isEmpty()) {
            throw new IllegalStateException("No visible locator result columns.");
        }
        binder = GridBinder.bindGrid(grid, result.view(), columns);
        displayed = result;
        origin = edt;
        grid.setPrefSize(Math.clamp(getWidth(), 300, 800), 32 + 26 * Math.min(result.count(), 8));
        var bounds = edt.localToScreen(edt.getBoundsInLocal());
        popup.show(this, bounds.getMinX(), bounds.getMaxY());
        grid.requestFocus();
    }
    /** Detaches the grid before releasing the table owned by a completed request. */
    private void releaseResults() {
        if (binder != null) {
            binder.close();
            binder = null;
        }
        if (displayed != null) {
            displayed.close();
            displayed = null;
        }
        origin = null;
    }
    /** Chooses or dismisses a result without consuming form keys outside a search. */
    private void handleKey(KeyEvent event) {
        if (popup.isShowing() && (event.getCode() == KeyCode.ENTER || event.getCode() == KeyCode.ESCAPE)) {
            event.consume();
            finishPopup(event.getCode() == KeyCode.ENTER);
        }
    }
    /** Keeps the selected source row alive until all listeners have returned. */
    private void finishPopup(boolean accept) {
        var edt = origin;
        var row = grid.getSelectionModel().getSelectedItem();
        var result = displayed;
        displayed = null;
        invalidateSearch();
        try (result) {
            if (accept && row != null && result != null) {
                assignRow(row);
            }
            if (edt != null && !closed) {
                edt.requestFocus();
            }
        } catch (RuntimeException failure) {
            report(failure);
        }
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
        grid.setEditable(false);
        grid.addEventFilter(KeyEvent.KEY_PRESSED, this::handleKey);
        grid.setRowFactory(view -> {
            var row = new TableRow<DataRow>();
            row.setOnMouseClicked(event -> {
                if (!row.isEmpty() && event.getButton() == MouseButton.PRIMARY && event.getClickCount() == 2) {
                    grid.getSelectionModel().select(row.getIndex());
                    finishPopup(true);
                }
            });
            return row;
        });
        popup.getContent().add(grid);
        popup.setAutoHide(true);
        popup.setOnHidden(event -> releaseResults());
        sceneProperty().addListener((sender, previous, scene) -> invalidateSearch());
        disabledProperty().addListener((sender, previous, disabled) -> invalidateSearch());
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
        invalidateSearch();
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
            invalidateSearch();
            applyReadOnly();
        }
    }
    /** Returns the selected or externally assigned key. */
    public Object keyValue() {
        return keyValue;
    }
    /** Displays a key without notifying selection listeners. */
    public void setKeyValue(Object value) {
        invalidateSearch();
        keyValue = value;
    }
    /** Returns the borrowed context view, or null for a standalone search. */
    public DataView contextRowProvider() {
        return DS;
    }
    /** Uses the current row of a borrowed view for request parameters. */
    public void setContextRowProvider(DataView value) {
        invalidateSearch();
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
        invalidateSearch();
        remoteSearch = value;
    }

    //  ● Display
    /** Updates one displayed field without launching a search. */
    public void setTargetBoxValue(String fieldName, Object value) {
        invalidateSearch();
        display(fieldName, value);
    }
    /** Clears the visible fields without changing the key. */
    public void clearTargetBoxes() {
        invalidateSearch();
        editors.keySet().forEach(name -> display(name, null));
    }
    /** Displays a source row by locator field name. */
    public void refreshTargetBoxes(DataRow row) {
        invalidateSearch();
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
            remoteSearch = null;
            listeners.clear();
            setReadOnly(true);
        }
    }
}
