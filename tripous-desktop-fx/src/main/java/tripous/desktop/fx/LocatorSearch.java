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
import java.util.Objects;
import java.util.concurrent.CompletionStage;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;

import javafx.application.Platform;
import javafx.beans.value.ChangeListener;
import javafx.event.EventHandler;
import javafx.scene.Node;
import javafx.scene.control.TableRow;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.layout.Region;
import javafx.stage.Popup;
import tripous.Strings;
import tripous.Texts;
import tripous.data.DataColumn;
import tripous.data.DataRow;
import tripous.data.LocatorContext;
import tripous.data.LocatorDef;
import tripous.data.LocatorRequest;
import tripous.data.LocatorResult;
import tripous.data.LocatorResultStatus;
import tripous.data.Locators;

/** Shares locator requests and the result popup across editors owned by one JavaFX host. */
final class LocatorSearch implements AutoCloseable {
    /** Each edit has its own identity, even when the same term is entered twice. */
    private record Query(TextField editor, LocatorDef definition, DataRow row, String field, String term,
                         LocatorContext context) {
    }

    private final Region owner;
    private final Supplier<DataRow> currentRow;
    private final BooleanSupplier active;
    private final Consumer<DataRow> selected;
    private final List<Runnable> detach = new ArrayList<>();
    private final EventHandler<KeyEvent> keyHandler = this::handleKey;
    private final ChangeListener<Object> hostChanged = (sender, previous, value) -> invalidate();
    private final Popup popup = new Popup();
    private final TableView<DataRow> grid = new TableView<>();
    private Function<LocatorRequest, CompletionStage<LocatorResult>> remoteSearch;
    private GridBinder binder;
    private GridFilterPanel filters;
    private boolean detailGrid;
    private LocatorResult displayed;
    private Query current;
    private boolean updating;
    private boolean closed;

    //  ● Search
    /** Cancels earlier requests on every edit, including removal of the trigger. */
    private void changed(TextField edt, LocatorDef definition, String field, String text) {
        if (updating || closed) {
            return;
        }
        invalidate();
        String term = Strings.trim(text);
        if (!edt.isEditable() || !term.endsWith("?") || !active.getAsBoolean()) {
            return;
        }
        int end = term.length();
        while (end > 0 && term.charAt(end - 1) == '?') {
            end--;
        }
        Query query;
        try {
            var row = currentRow.get();
            query = new Query(edt, definition, row, field, Strings.trim(term.substring(0, end)),
                    LocatorContext.fromRow(definition, row));
        } catch (RuntimeException failure) {
            report(failure);
            return;
        }
        current = query;
        // Let JavaFX finish the edit before a single match replaces the text.
        Platform.runLater(() -> search(query));
    }
    /** Checks the original editor, host and work row before consuming any result. */
    private boolean isCurrent(Query query) {
        var scene = owner.getScene();
        if (query == null || current != query || closed || !active.getAsBoolean()
                || scene == null || scene.getWindow() == null || !scene.getWindow().isShowing()
                || query.editor().getScene() != scene || !query.editor().isEditable() || query.editor().isDisabled()) {
            return false;
        }
        if (remoteSearch != null) {
            for (Node node = owner; node != null; node = node.getParent()) {
                if (!node.isVisible()) {
                    return false;
                }
            }
        }
        try {
            return query.row() == currentRow.get() && query.context().matches(query.definition(), query.row());
        } catch (IllegalStateException closedView) {
            return false;
        }
    }
    /** Executes a local request or delegates to the host's asynchronous provider. */
    private void search(Query query) {
        if (!isCurrent(query)) {
            if (current == query) {
                invalidate();
            }
            return;
        }
        var request = new LocatorRequest();
        request.setContext(query.context());
        request.setSearchField(query.field());
        request.setSearchTerm(query.term());
        request.setMultiRow(true);
        LocatorResult local;
        try {
            if (remoteSearch != null) {
                remoteSearch.apply(request).whenComplete((result, failure) ->
                        Platform.runLater(() -> complete(query, result, failure)));
                return;
            }
            local = Locators.execute(query.definition(), request);
        } catch (Exception failure) {
            complete(query, null, failure);
            return;
        }
        complete(query, local, null);
    }
    /** Releases obsolete results silently. Only the open popup retains its table. */
    private void complete(Query query, LocatorResult result, Throwable failure) {
        try {
            if (!isCurrent(query)) {
                return;
            }
            if (failure != null) {
                report(failure);
            } else if (result == null) {
                report(new IllegalStateException("Missing locator result."));
            } else if (result.hasSingleResult() && result.table() != null) {
                selected.accept(result.table().rows().getFirst());
            } else if (result.hasMultipleResults() && result.table() != null) {
                openPopup(query, result);
            } else if (result.status() == LocatorResultStatus.NoResult || result.hasTooManyResults()) {
                String message = Strings.trim(result.message());
                if (message.isEmpty()) {
                    message = result.hasTooManyResults() ? Texts.L("Too many results.") : Texts.L("No rows found.");
                }
                LogBox.appendLine("Locator: " + message);
                MessageBox.info(message, owner);
            } else {
                String message = Strings.trim(result.message());
                report(new IllegalStateException(message.isEmpty() ? "Invalid locator result." : message));
            }
        } catch (RuntimeException error) {
            invalidate();
            report(error);
        } finally {
            if (current == query && displayed == null) {
                current = null;
            }
            if (result != null && result != displayed) {
                result.close();
            }
        }
    }
    /** Routes lookup failures through the desktop log and dialog service. */
    private void report(Throwable failure) {
        LogBox.appendLine(failure);
        MessageBox.error(Objects.toString(failure.getMessage(), failure.toString()), owner);
    }

    //  ● Popup
    /** Projects only the visible list fields and selects the first match. */
    private void openPopup(Query query, LocatorResult result) {
        var columns = new ArrayList<DataColumn<?>>();
        for (String name : query.definition().getListVisibleFields()) {
            var col = result.table().findColumn(name);
            if (col != null) {
                columns.add(col);
            }
        }
        if (columns.isEmpty()) {
            throw new IllegalStateException("No visible locator result columns.");
        }
        boolean filtering = detailGrid && Ui.settings().showLocatorGridFilterPanel();
        popup.setHideOnEscape(!filtering);
        if (filtering) {
            filters = new GridFilterPanel(grid, columns, result.view().rows());
        } else {
            var definitions = new ArrayList<GridColumnDef>();
            for (var col : columns) {
                definitions.add(GridColumnDef.from(col).setVisibleIndex(definitions.size()));
            }
            binder = GridBinder.bindGrid(grid, result.view(), definitions);
        }
        displayed = result;
        var edt = query.editor();
        grid.setPrefSize(Math.clamp(owner.getWidth(), 300, 800), (filters == null ? 32 : 92) + 26 * Math.min(result.count(), 8));
        var bounds = edt.localToScreen(edt.getBoundsInLocal());
        popup.show(owner, bounds.getMinX(), bounds.getMaxY());
        grid.requestFocus();
    }
    /** Detaches the grid before releasing the table owned by a completed request. */
    private void releaseResults() {
        if (filters != null) {
            filters.close();
            filters = null;
        }
        if (binder != null) {
            binder.close();
            binder = null;
        }
        if (displayed != null) {
            displayed.close();
            displayed = null;
        }
    }
    /** Chooses or dismisses a result without consuming form keys outside a search. */
    private void handleKey(KeyEvent event) {
        if (event.getSource() == grid && event.getTarget() instanceof TextField) {
            return;
        }
        if (popup.isShowing() && (event.getCode() == KeyCode.ENTER || event.getCode() == KeyCode.ESCAPE)) {
            event.consume();
            finishPopup(event.getCode() == KeyCode.ENTER);
        }
    }
    /** Keeps the selected source row alive through the synchronous host callback. */
    private void finishPopup(boolean accept) {
        var query = current;
        var row = grid.getSelectionModel().getSelectedItem();
        if (accept && row == null) {
            return;
        }
        var result = displayed;
        displayed = null;
        popup.hide();
        try (result) {
            if (result != null && isCurrent(query)) {
                if (accept) {
                    selected.accept(row);
                }
                if (!closed && active.getAsBoolean() && query.editor().getScene() != null) {
                    query.editor().requestFocus();
                }
            }
        } catch (RuntimeException failure) {
            report(failure);
        } finally {
            if (current == query) {
                current = null;
            }
        }
    }

    //  ● Construction
    /** Borrows the host and its row. The selection callback consumes a row before its result closes. */
    LocatorSearch(Region owner, Supplier<DataRow> currentRow, BooleanSupplier active, Consumer<DataRow> selected) {
        this.owner = owner;
        this.currentRow = currentRow;
        this.active = active;
        this.selected = selected;
        grid.setEditable(false);
        grid.addEventFilter(KeyEvent.KEY_PRESSED, keyHandler);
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
        popup.setOnHidden(event -> {
            if (displayed != null) {
                current = null;
            }
            releaseResults();
        });
    }

    //  ● Editors
    /** Enables the desktop filter preference only for detail grid searches. */
    void setDetailGrid(boolean value) {
        detailGrid = value;
    }
    /** Includes the queued request and any open result popup until selection or dismissal. */
    boolean isPending() {
        return current != null;
    }
    /** Connects a search field until the host rebuilds or ends the edit. */
    void attach(TextField edt, LocatorDef definition, String field) {
        ChangeListener<String> listener = (sender, previous, text) -> changed(edt, definition, field, text);
        edt.sceneProperty().addListener(hostChanged);
        edt.editableProperty().addListener(hostChanged);
        edt.disabledProperty().addListener(hostChanged);
        edt.textProperty().addListener(listener);
        edt.addEventFilter(KeyEvent.KEY_PRESSED, keyHandler);
        detach.add(() -> {
            edt.sceneProperty().removeListener(hostChanged);
            edt.editableProperty().removeListener(hostChanged);
            edt.disabledProperty().removeListener(hostChanged);
            edt.textProperty().removeListener(listener);
            edt.removeEventFilter(KeyEvent.KEY_PRESSED, keyHandler);
        });
    }
    /** Displays stored text without treating a final question mark as input. */
    void display(TextField edt, Object value) {
        invalidate();
        boolean previous = updating;
        updating = true;
        try {
            edt.setText(Objects.toString(value, ""));
        } finally {
            updating = previous;
        }
    }
    /** Replaces the search provider and invalidates requests from the previous provider. */
    void setRemoteSearchAsync(Function<LocatorRequest, CompletionStage<LocatorResult>> value) {
        invalidate();
        remoteSearch = value;
    }

    //  ● Lifetime
    /** Invalidates queued and outstanding requests and closes the previous popup. */
    void invalidate() {
        current = null;
        if (popup.isShowing()) {
            popup.hide();
        }
        releaseResults();
    }
    /** Disconnects obsolete editors before the host installs new ones. */
    void detachEditors() {
        invalidate();
        detach.forEach(Runnable::run);
        detach.clear();
    }
    /** Releases listeners, popup data and the optional asynchronous provider. */
    @Override
    public void close() {
        if (!closed) {
            closed = true;
            detachEditors();
            remoteSearch = null;
        }
    }
}
