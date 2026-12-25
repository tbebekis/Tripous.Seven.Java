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
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CompletionStage;
import java.util.function.Consumer;
import java.util.function.Function;

import javafx.application.Platform;
import javafx.beans.binding.Bindings;
import javafx.beans.binding.IntegerBinding;
import javafx.geometry.Orientation;
import javafx.scene.control.Button;
import javafx.scene.control.SplitPane;
import javafx.scene.control.Tab;
import javafx.scene.control.TabPane;
import javafx.scene.control.TableView;
import javafx.scene.control.TextArea;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.Pane;
import javafx.scene.shape.Rectangle;
import javafx.scene.text.Text;
import javafx.scene.text.TextAlignment;
import tripous.Strings;
import tripous.Texts;
import tripous.data.DataRow;
import tripous.data.DataTable;
import tripous.data.DbConnectionInfo;
import tripous.data.SqlStore;

/** Interactive SQL editor with history navigation and a log shared with the host. */
public class SqlConsoleControl extends BorderPane {
    private final ToolBar toolBar = new ToolBar();
    private final SqlConsoleHistory history = new SqlConsoleHistory();
    private final Button btnPrior;
    private final Button btnNext;
    private final Button btnExecute;
    private final TextArea edtSql = new TextArea();
    private final IntegerBinding lineCount = Bindings.size(edtSql.getParagraphs());
    private final TextArea edtLog = new TextArea();
    private final TabPane pagerResults = new TabPane();
    private final List<Consumer<String>> logMessage = new ArrayList<>();
    private final List<Runnable> closeRequested = new ArrayList<>();
    private DbConnectionInfo connectionInfo;
    private String connectionName;
    private Function<SqlConsoleStatementItem, CompletionStage<Boolean>> confirmExecStatementAsync;
    private int statementCounter;
    private int selectCounter;
    private boolean executing;

    /** Carries either a result table or an update count back to JavaFX. */
    private record StatementResult(DataTable tbl, int affectedRows) {
    }

    //  ● Editor
    /** Displays line numbers outside the editable text and follows vertical scrolling. */
    private Pane createLineNumbers() {
        var numbers = new Text("1");
        numbers.setTextAlignment(TextAlignment.RIGHT);
        numbers.setStyle("-fx-fill: -fx-text-base-color;");
        numbers.setOpacity(0.7);
        numbers.fontProperty().bind(edtSql.fontProperty());
        numbers.translateYProperty().bind(edtSql.scrollTopProperty().negate());
        var gutter = new Pane(numbers) {
            /** Aligns the first line with the editor after the skin has applied its insets. */
            @Override
            protected void layoutChildren() {
                numbers.setLayoutX(6);
                numbers.setLayoutY(edtSql.getBaselineOffset());
            }
        };
        gutter.setMouseTransparent(true);
        gutter.setMinHeight(0);
        gutter.setPrefHeight(0);
        var clip = new Rectangle();
        clip.widthProperty().bind(gutter.widthProperty());
        clip.heightProperty().bind(gutter.heightProperty());
        gutter.setClip(clip);
        numbers.layoutBoundsProperty().addListener((observable, old, bounds) ->
                gutter.setPrefWidth(bounds.getWidth() + 12));
        gutter.setPrefWidth(numbers.getLayoutBounds().getWidth() + 12);
        lineCount.addListener((observable, old, size) -> {
            int count = size.intValue();
            var text = new StringBuilder("1");
            for (int line = 2; line <= count; line++) {
                text.append('\n').append(line);
            }
            numbers.setText(text.toString());
        });
        return gutter;
    }
    /** Displays SQL without adding an execution to the history. */
    private void displayText(String sqlText) {
        String text = Objects.requireNonNullElse(sqlText, "").replace("\r\n", "\n").replace('\r', '\n');
        if (!text.equals(edtSql.getText())) {
            edtSql.setText(text);
            edtSql.positionCaret(0);
        }
    }
    /** Enables navigation only when another history entry is available. */
    private void updateToolBar() {
        btnPrior.setDisable(history.bof());
        btnNext.setDisable(history.eof());
    }
    /** Appends one message and publishes it without the display line ending. */
    private void appendLog(String text) {
        edtLog.appendText(text + "\n");
        edtLog.positionCaret(edtLog.getLength());
        List.copyOf(logMessage).forEach(listener -> listener.accept(text));
    }

    //  ● Execution
    /** Captures all settings together before invoking any asynchronous confirmation. */
    private static DbConnectionInfo snapshot(DbConnectionInfo source) {
        var copy = new DbConnectionInfo();
        synchronized (source) {
            copy.setName(source.name());
            copy.setDbServerType(source.dbServerType());
            copy.setConnectionString(source.connectionString());
            copy.setCommandTimeoutSeconds(source.commandTimeoutSeconds());
            copy.setTransactionIsolationLevel(source.transactionIsolationLevel());
        }
        return copy;
    }
    /** Binds a read-only list grid and releases its listeners when the result tab is removed. */
    private void showResult(DataTable tbl) {
        var grid = new TableView<DataRow>();
        var binder = GridBinder.bindGrid(grid, tbl.defaultView(), true);
        try {
            binder.setFilterPanelVisible(true);
            var page = new Tab(Texts.L("Result") + " " + selectCounter, grid);
            page.tabPaneProperty().addListener((observable, old, pane) -> {
                if (pane == null) {
                    binder.close();
                }
            });
            pagerResults.getTabs().add(page);
            pagerResults.getSelectionModel().select(page);
        } catch (RuntimeException failure) {
            binder.close();
            throw failure;
        }
    }
    /** Executes one statement using the batch store on a worker thread. */
    private static StatementResult runSql(SqlStore store, SqlConsoleStatementItem statement) {
        try {
            return statement.isSelect() ? new StatementResult(store.select(statement.sqlText()), 0)
                    : new StatementResult(null, store.execSql(statement.sqlText()));
        } catch (SQLException failure) {
            throw new CompletionException(failure);
        }
    }
    /** Closes the progress window before displaying a result or reporting an error. */
    private CompletionStage<Void> runStatement(SqlStore store, SqlConsoleStatementItem statement) {
        String message = statement.isSelect() ? "Executing SQL SELECT statement..." : "Executing SQL statement...";
        var wait = new PleaseWaitDialog(Texts.L(message));
        wait.initOwner(Ui.getParentWindow(this));
        wait.show();
        return CompletableFuture.supplyAsync(() -> runSql(store, statement))
                .whenCompleteAsync((result, failure) -> wait.closeDialog(), Platform::runLater)
                .thenAcceptAsync(result -> {
                    String count;
                    if (statement.isSelect()) {
                        showResult(result.tbl());
                        count = "Returned rows: " + result.tbl().rows().size();
                    } else {
                        count = "Affected rows: " + result.affectedRows();
                    }
                    appendLog("Statement " + statementCounter + " successfully executed.\n" + count
                            + "\nSQL: " + statement.sqlText() + "\n");
                }, Platform::runLater);
    }
    /** A declined command is skipped without cancelling subsequent statements. */
    private CompletionStage<Void> executeStatement(SqlStore store, SqlConsoleStatementItem statement) {
        statementCounter++;
        if (statement.isSelect()) {
            selectCounter++;
            return runStatement(store, statement);
        }
        if (confirmExecStatementAsync == null) {
            return runStatement(store, statement);
        }
        return confirmExecStatementAsync.apply(statement).thenComposeAsync(accepted -> {
            if (Boolean.TRUE.equals(accepted)) {
                return runStatement(store, statement);
            }
            appendLog("Statement " + statementCounter + ": canceled.");
            return CompletableFuture.completedFuture(null);
        }, Platform::runLater);
    }
    /** Stops the batch on the first failure and reports it once. */
    private CompletionStage<Void> reportFailure(Throwable failure) {
        while (failure instanceof CompletionException && failure.getCause() != null) {
            failure = failure.getCause();
        }
        String message = failure.getMessage();
        if (Strings.trim(message).isEmpty()) {
            message = Texts.L("SQL execution failed.");
        }
        appendLog(message);
        return MessageBox.error(message, this);
    }

    //  ● Construction
    /** Creates the console on the JavaFX application thread. */
    public SqlConsoleControl() {
        btnPrior = toolBar.addButton("arrow_left.png", Texts.L("Previous"), history::prior);
        btnNext = toolBar.addButton("arrow_right.png", Texts.L("Next"), history::next);
        btnExecute = toolBar.addButton("lightning.png", Texts.L("Execute (F5)"), this::execute);
        toolBar.addButton("door_out.png", Texts.L("Close"), () -> List.copyOf(closeRequested).forEach(Runnable::run));
        setTop(toolBar.panel());
        history.addCurrentSqlTextChangedListener(() -> {
            displayText(history.currentSqlText());
            updateToolBar();
        });
        updateToolBar();

        edtSql.setStyle("-fx-font-family: Monospaced;");
        edtSql.setWrapText(false);
        edtSql.addEventFilter(KeyEvent.KEY_PRESSED, event -> {
            if (event.getCode() == KeyCode.F5) {
                event.consume();
                btnExecute.fire();
            }
        });
        edtSql.setAccessibleText(Texts.L("SQL"));
        var editor = new BorderPane(edtSql);
        editor.setLeft(createLineNumbers());
        edtLog.setEditable(false);
        edtLog.setWrapText(false);
        var log = new Tab(Texts.L("Log"), edtLog);
        log.setClosable(false);
        pagerResults.getTabs().add(log);
        var split = new SplitPane(editor, pagerResults);
        split.setOrientation(Orientation.VERTICAL);
        split.setDividerPositions(0.6);
        setCenter(split);
    }

    //  ● Connection
    /** Returns the current connection or null when no connection is selected. */
    public DbConnectionInfo connectionInfo() {
        return connectionInfo;
    }
    /** Keeps the latest settings object and logs a change of active name only once. */
    public void setConnection(DbConnectionInfo value) {
        connectionInfo = value;
        String name = value == null ? null : value.name();
        if (Strings.isSameText(connectionName, name)) {
            return;
        }
        connectionName = name;
        appendLog(name == null ? Texts.L("Active connection cleared.")
                : Texts.L("Active connection changed to") + ": " + name);
    }

    //  ● SQL text
    /** Shows the supplied SQL and transfers focus to the editor. */
    public void showSqlText(String sqlText) {
        displayText(sqlText);
        edtSql.requestFocus();
    }

    //  ● SQL execution
    /** Includes pending confirmations and error reporting in the workbench close guard. */
    boolean isExecuting() {
        return executing;
    }
    /** Returns the optional confirmation callback for non-SELECT statements. */
    public Function<SqlConsoleStatementItem, CompletionStage<Boolean>> confirmExecStatementAsync() {
        return confirmExecStatementAsync;
    }
    /** Installs a confirmation callback or restores automatic execution when null. */
    public void setConfirmExecStatementAsync(Function<SqlConsoleStatementItem, CompletionStage<Boolean>> value) {
        confirmExecStatementAsync = value;
    }
    /** Executes the current editor contents sequentially against one snapshot of the active connection. */
    public CompletionStage<Void> execute() {
        AppForm.checkFxThread();
        if (executing) {
            return CompletableFuture.completedFuture(null);
        }
        if (connectionInfo == null) {
            appendLog(Texts.L("No connection selected."));
            return CompletableFuture.completedFuture(null);
        }
        String text = edtSql.getText();
        if (Strings.trim(text).isEmpty()) {
            return CompletableFuture.completedFuture(null);
        }
        executing = true;
        btnExecute.setDisable(true);
        CompletableFuture<Void> batch = CompletableFuture.completedFuture(null);
        try {
            var settings = snapshot(connectionInfo);
            var store = new SqlStore(settings);
            history.add(text, settings.dbServerType());
            for (var statement : history.current().sqlStatements()) {
                batch = batch.thenComposeAsync(ignored -> executeStatement(store, statement), Platform::runLater);
            }
        } catch (RuntimeException failure) {
            batch = CompletableFuture.failedFuture(failure);
        }
        return batch.exceptionallyComposeAsync(this::reportFailure, Platform::runLater)
                .whenCompleteAsync((ignored, failure) -> {
                    executing = false;
                    btnExecute.setDisable(false);
                }, Platform::runLater).minimalCompletionStage();
    }

    //  ● Subscriptions
    /** Subscribes to console log messages. */
    public void addLogMessageListener(Consumer<String> listener) {
        logMessage.add(Objects.requireNonNull(listener, "listener"));
    }
    /** Stops receiving console log messages. */
    public void removeLogMessageListener(Consumer<String> listener) {
        logMessage.remove(listener);
    }
    /** Subscribes to requests to close the host. */
    public void addCloseRequestedListener(Runnable listener) {
        closeRequested.add(Objects.requireNonNull(listener, "listener"));
    }
    /** Stops receiving close requests. */
    public void removeCloseRequestedListener(Runnable listener) {
        closeRequested.remove(listener);
    }
}
