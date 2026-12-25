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
import java.util.function.Consumer;

import javafx.beans.binding.Bindings;
import javafx.beans.binding.IntegerBinding;
import javafx.geometry.Orientation;
import javafx.scene.control.Button;
import javafx.scene.control.SplitPane;
import javafx.scene.control.Tab;
import javafx.scene.control.TabPane;
import javafx.scene.control.TextArea;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.Pane;
import javafx.scene.shape.Rectangle;
import javafx.scene.text.Text;
import javafx.scene.text.TextAlignment;
import tripous.Strings;
import tripous.Texts;
import tripous.data.DbConnectionInfo;

/** Interactive SQL editor with history navigation and a log shared with the host. */
public class SqlConsoleControl extends BorderPane {
    private final ToolBar toolBar = new ToolBar();
    private final SqlConsoleHistory history = new SqlConsoleHistory();
    private final Button btnPrior;
    private final Button btnNext;
    private final TextArea edtSql = new TextArea();
    private final IntegerBinding lineCount = Bindings.size(edtSql.getParagraphs());
    private final TextArea edtLog = new TextArea();
    private final TabPane pagerResults = new TabPane();
    private final List<Consumer<String>> logMessage = new ArrayList<>();
    private final List<Runnable> closeRequested = new ArrayList<>();
    private DbConnectionInfo connectionInfo;
    private String connectionName;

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

    //  ● Construction
    /** Creates the console on the JavaFX application thread. */
    public SqlConsoleControl() {
        btnPrior = toolBar.addButton("arrow_left.png", Texts.L("Previous"), history::prior);
        btnNext = toolBar.addButton("arrow_right.png", Texts.L("Next"), history::next);
        toolBar.addButton("lightning.png", Texts.L("Execute (F5)")).setDisable(true);
        toolBar.addButton("door_out.png", Texts.L("Close"), () -> List.copyOf(closeRequested).forEach(Runnable::run));
        setTop(toolBar.panel());
        history.addCurrentSqlTextChangedListener(() -> {
            displayText(history.currentSqlText());
            updateToolBar();
        });
        updateToolBar();

        edtSql.setStyle("-fx-font-family: Monospaced;");
        edtSql.setWrapText(false);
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
