/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.desktop.fx;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.CompletionException;
import java.util.function.Consumer;

import javafx.beans.value.ChangeListener;
import javafx.event.EventHandler;
import javafx.geometry.Insets;
import javafx.scene.control.Button;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.BorderPane;
import tripous.data.DataView;
import tripous.data.MemTable;

/** Connects a detail grid's compact toolbar and shortcuts to the same command targets. */
final class DetailGridCommands implements AutoCloseable {
    private final UiItemContext context;
    private final UiDetailTableInfo info;
    private final BorderPane panel;
    private final ToolBar bar = new ToolBar();
    private final Map<DetailGridCommandContext, Button> buttons = new LinkedHashMap<>();
    private final EventHandler<KeyEvent> keyHandler = this::keyPressed;
    private final Runnable refresh = this::refresh;
    private final ChangeListener<Object> stateChanged = (observable, oldValue, value) -> refresh();
    private final ChangeListener<Boolean> busyChanged = (observable, wasBusy, busy) -> setBusy(busy);
    private final Consumer<MemTable.MasterChangedArgs> masterChanged = args -> followMaster();
    private final DataView dsDetail;
    private DataView dsMaster;
    private boolean disabledForCommand;
    private boolean closed;

    //  ● Command state
    /** Updates Add when the parent view changes, including when no detail rows exist. */
    private void followMaster() {
        if (dsMaster != null) {
            dsMaster.removeChangeListener(refresh);
        }
        var tblMaster = info.table().master();
        dsMaster = tblMaster == null ? null : tblMaster.dataView();
        if (dsMaster != null) {
            dsMaster.addChangeListener(refresh);
        }
        refresh();
    }
    /** Leaves the tab content under JavaFX control and preserves an already disabled grid. */
    private void setBusy(boolean busy) {
        var grid = info.grid();
        if (busy && !grid.isDisable() && !grid.disableProperty().isBound()) {
            disabledForCommand = true;
            grid.setDisable(true);
        } else if (!busy && disabledForCommand) {
            disabledForCommand = false;
            if (!grid.disableProperty().isBound()) {
                grid.setDisable(false);
            }
        }
        refresh();
    }
    /** Matches shortcuts only within the originating grid. */
    private void keyPressed(KeyEvent event) {
        for (var target : buttons.keySet()) {
            var gesture = target.command().keyGesture();
            if (gesture != null && gesture.match(event)) {
                event.consume();
                execute(target);
                return;
            }
        }
    }
    /** Blocks repeated dispatch while the host is awaiting confirmation or a remote result. */
    private void execute(DetailGridCommandContext target) {
        var handler = context.gridHandler();
        if (closed || context.gridBusy().get() || handler == null || !handler.canExecute(target)) {
            return;
        }
        try {
            var operation = handler.execute(target);
            if (!operation.toCompletableFuture().isDone()) {
                context.gridBusy().set(true);
            }
            operation.whenCompleteAsync((result, failure) -> finish(failure), ItemPage::onFx);
        } catch (RuntimeException failure) {
            finish(failure);
        }
    }
    /** Restores all sibling grids and reports asynchronous failures on the application thread. */
    private void finish(Throwable failure) {
        context.gridBusy().set(false);
        if (!closed) {
            refresh();
            if (failure != null) {
                Throwable cause = failure instanceof CompletionException && failure.getCause() != null
                        ? failure.getCause() : failure;
                DesktopExceptionHandler.observe(MessageBox.error(cause.getMessage(), info.grid()));
            }
        }
    }
    /** Evaluates the host policy for every button. */
    private void refresh() {
        var handler = context.gridHandler();
        if (!closed) {
            buttons.forEach((target, btn) -> btn.setDisable(context.gridBusy().get()
                    || handler == null || !handler.canExecute(target)));
        }
    }

    //  ● Construction
    /** Places the native toolbar above the table and observes the two work views. */
    DetailGridCommands(UiItemContext context, UiDetailTableInfo info, BorderPane panel) {
        this.context = context;
        this.info = info;
        this.panel = panel;
        dsDetail = info.table().dataView();
        for (var command : context.gridHandler().getGridCommands()) {
            if (command.isVisible()) {
                var target = new DetailGridCommandContext(command, info, context);
                var btn = bar.addButton(command.imageFileName(), command.toolTip(), event -> execute(target));
                btn.setId(command.name());
                btn.setAccessibleText(command.title());
                btn.setFocusTraversable(false);
                if (btn.getGraphic() == null) {
                    btn.setText(command.title());
                }
                buttons.put(target, btn);
            }
        }
        if (!buttons.isEmpty()) {
            bar.panel().setPadding(new Insets(2, 4, 2, 4));
            panel.setTop(bar.panel());
        }
        context.gridBusy().addListener(busyChanged);
        var grid = info.grid();
        grid.addEventFilter(KeyEvent.KEY_PRESSED, keyHandler);
        grid.editableProperty().addListener(stateChanged);
        grid.disabledProperty().addListener(stateChanged);
        grid.getSelectionModel().selectedItemProperty().addListener(stateChanged);
        dsDetail.addChangeListener(refresh);
        info.table().addMasterChangedListener(masterChanged);
        try {
            followMaster();
        } catch (RuntimeException failure) {
            close();
            throw failure;
        }
    }

    //  ● Lifetime
    /** Detaches listeners before releasing the table binding. */
    @Override
    public void close() {
        if (!closed) {
            closed = true;
            var grid = info.grid();
            grid.removeEventFilter(KeyEvent.KEY_PRESSED, keyHandler);
            grid.editableProperty().removeListener(stateChanged);
            grid.disabledProperty().removeListener(stateChanged);
            grid.getSelectionModel().selectedItemProperty().removeListener(stateChanged);
            dsDetail.removeChangeListener(refresh);
            info.table().removeMasterChangedListener(masterChanged);
            if (dsMaster != null) {
                dsMaster.removeChangeListener(refresh);
            }
            context.gridBusy().removeListener(busyChanged);
            setBusy(false);
            panel.setTop(null);
            buttons.values().forEach(btn -> btn.setOnAction(null));
            bar.removeAll();
            bar.setPanel(null);
        }
    }
}
