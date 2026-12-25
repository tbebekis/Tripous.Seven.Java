/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.tests.fx;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

import javafx.application.Platform;
import javafx.geometry.Orientation;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.SplitPane;
import javafx.scene.control.TabPane;
import javafx.scene.control.TableView;
import javafx.scene.control.TextArea;
import javafx.scene.control.ToolBar;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.Pane;
import javafx.scene.text.Text;
import javafx.stage.Stage;
import javafx.stage.Window;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tripous.data.DataRow;
import tripous.data.DbConnectionInfo;
import tripous.data.SqlStore;
import tripous.desktop.fx.MessageBox;
import tripous.desktop.fx.PleaseWaitDialog;
import tripous.desktop.fx.SqlConsoleControl;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises the SQL console through the public host API and its rendered controls. */
public class SqlConsoleControlTest extends FxTest {
    //  ● Fixture
    /** Finds the native button by its accessible caption. */
    private static Button button(SqlConsoleControl console, String caption) {
        return ((ToolBar) console.getTop()).getItems().stream().filter(Button.class::isInstance)
                .map(Button.class::cast).filter(btn -> caption.equals(btn.getAccessibleText())).findFirst().orElseThrow();
    }
    /** Returns the result pager below the SQL editor. */
    private static TabPane pager(SqlConsoleControl console) {
        return (TabPane) ((SplitPane) console.getCenter()).getItems().getLast();
    }

    /** Returns the SQL editor above the results. */
    private static TextArea editor(SqlConsoleControl console) {
        var split = (SplitPane) console.getCenter();
        return (TextArea) ((BorderPane) split.getItems().getFirst()).getCenter();
    }
    /** Returns the accumulated log text. */
    private static String log(SqlConsoleControl console) {
        return ((TextArea) pager(console).getTabs().getFirst().getContent()).getText();
    }
    /** Describes one isolated SQLite database. */
    private static DbConnectionInfo connection(Path file) {
        var info = new DbConnectionInfo();
        info.setName(file.getFileName().toString());
        info.setConnectionString("Database=" + file);
        return info;
    }
    /** Returns the result grid at the given tab index. */
    @SuppressWarnings("unchecked")
    private static TableView<DataRow> grid(SqlConsoleControl console, int index) {
        return (TableView<DataRow>) pager(console).getTabs().get(index).getContent();
    }

    //  ● Execution
    /** Exercises F5, default execution, local filtering, result cleanup and history navigation. */
    @Test
    void executeBatch(@TempDir Path directory) throws Exception {
        String sql = "create table Items (Name text); insert into Items values ('Alpha'), ('Beta'); "
                + "select Name from Items order by Name; select 'a' as Value";
        var stage = onFx(Stage::new);
        try {
            var console = onFx(() -> {
                var control = new SqlConsoleControl();
                stage.setScene(new Scene(control, 720, 550));
                stage.show();
                control.setConnection(connection(directory.resolve("batch.db")));
                control.showSqlText(sql);
                assertNull(control.confirmExecStatementAsync());
                editor(control).fireEvent(new KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.F5,
                        false, false, false, false));
                assertTrue(button(control, "Execute (F5)").isDisabled());
                return control;
            });
            awaitFx(() -> !button(console, "Execute (F5)").isDisabled(), "F5 batch");
            onFx(() -> {
                var pager = pager(console);
                assertEquals(3, pager.getTabs().size());
                assertEquals("Result 2", pager.getSelectionModel().getSelectedItem().getText());
                assertEquals("a", grid(console, 2).getItems().getFirst().get(0));
                assertTrue(log(console).contains("Affected rows: 2"));
                assertTrue(log(console).contains("Returned rows: 2"));
                assertTrue(log(console).contains("Statement 4 successfully executed."));
                pager.getSelectionModel().select(1);
                var grid = grid(console, 1);
                assertFalse(grid.isEditable());
                assertEquals(2, grid.getItems().size());
                console.applyCss();
                console.layout();
                GridLocatorCellTest.filter(grid, 0, "Al%", KeyCode.ENTER);
                assertEquals(1, grid.getItems().size());
                assertEquals("Alpha", grid.getItems().getFirst().get(0));
                pager.getTabs().remove(1);
                assertTrue(grid.getColumns().isEmpty());
                console.showSqlText("select 'A' as Value");
                button(console, "Execute (F5)").fire();
                return null;
            });
            awaitFx(() -> !button(console, "Execute (F5)").isDisabled(), "Toolbar execution");
            onFx(() -> {
                assertEquals("A", grid(console, 2).getItems().getFirst().get(0));
                button(console, "Previous").fire();
                assertEquals(sql, editor(console).getText());
                button(console, "Next").fire();
                assertEquals("select 'A' as Value", editor(console).getText());
                return null;
            });
        } finally {
            onFx(() -> {
                stage.close();
                return null;
            });
        }
    }
    /** Changing both the original settings and the selected connection cannot redirect pending writes. */
    @Test
    void snapshotAndConfirmation(@TempDir Path directory) throws Exception {
        var file = directory.resolve("first.db");
        var first = connection(file);
        var other = connection(directory.resolve("other.db"));
        var originalStore = new SqlStore(connection(file));
        var otherStore = new SqlStore(other);
        originalStore.execSql("create table Items (Name text)");
        otherStore.execSql("create table Items (Name text)");
        var gate = new CompletableFuture<Boolean>();
        var confirmations = new ArrayList<String>();
        var console = onFx(SqlConsoleControl::new);
        var done = onFx(() -> {
            console.setConnection(first);
            console.setConfirmExecStatementAsync(statement -> {
                assertTrue(Platform.isFxApplicationThread());
                confirmations.add(statement.statementName());
                if (confirmations.size() == 1) {
                    first.setConnectionString(other.connectionString());
                    return gate;
                }
                console.setConnection(other);
                return CompletableFuture.completedFuture(!statement.statementName().equals("delete"));
            });
            console.showSqlText("insert into Items values ('a'); delete from Items; "
                    + "insert into Items values ('b'); select Name from Items");
            return console.execute().toCompletableFuture();
        });
        awaitFx(() -> confirmations.size() == 1, "Pending confirmation");
        onFx(() -> {
            assertFalse(done.isDone());
            console.showSqlText("delete from Items");
            assertTrue(console.execute().toCompletableFuture().isDone());
            return null;
        });
        gate.complete(true);
        done.get(10, TimeUnit.SECONDS);
        assertEquals(List.of("insert", "delete", "insert"), confirmations);
        assertEquals(2, originalStore.select("select * from Items").rows().size());
        assertTrue(otherStore.select("select * from Items").rows().isEmpty());
        onFx(() -> {
            assertSame(other, console.connectionInfo());
            assertEquals(2, grid(console, 1).getItems().size());
            assertTrue(log(console).contains("Statement 2: canceled."));
            assertEquals("delete from Items", editor(console).getText());
            return null;
        });
    }
    /** Cancelling a caller's observation cannot prevent cleanup after a pending decision. */
    @Test
    void detachedObserver(@TempDir Path directory) throws Exception {
        var gate = new CompletableFuture<Boolean>();
        var console = onFx(SqlConsoleControl::new);
        var completion = onFx(() -> {
            console.setConnection(connection(directory.resolve("observer.db")));
            console.setConfirmExecStatementAsync(statement -> gate);
            console.showSqlText("create table Items (Name text)");
            return console.execute();
        });
        assertTrue(completion.toCompletableFuture().cancel(false));
        gate.complete(false);
        completion.toCompletableFuture().get(10, TimeUnit.SECONDS);
        onFx(() -> {
            assertFalse(button(console, "Execute (F5)").isDisabled());
            assertTrue(log(console).contains("Statement 1: canceled."));
            return null;
        });
    }
    /** Fails once, stops the batch and permits the next execution after reporting the error. */
    @Test
    void executionFailure(@TempDir Path directory) throws Exception {
        var console = onFx(SqlConsoleControl::new);
        var done = onFx(() -> {
            console.showSqlText("select 1");
            console.execute();
            assertTrue(log(console).contains("No connection selected."));
            console.setConnection(connection(directory.resolve("failure.db")));
            console.showSqlText("select * from MissingItems; select 2");
            return console.execute().toCompletableFuture();
        });
        awaitFx(() -> Window.getWindows().stream().anyMatch(MessageBox.class::isInstance), "SQL error");
        onFx(() -> {
            var dialog = Window.getWindows().stream().filter(MessageBox.class::isInstance).findFirst().orElseThrow();
            dialog.hide();
            assertFalse(Window.getWindows().stream().anyMatch(PleaseWaitDialog.class::isInstance));
            assertTrue(log(console).contains("MissingItems"));
            return null;
        });
        done.get(10, TimeUnit.SECONDS);
        onFx(() -> {
            assertFalse(button(console, "Execute (F5)").isDisabled());
            assertEquals(1, pager(console).getTabs().size());
            console.showSqlText("select 3 as Value");
            return console.execute().toCompletableFuture();
        }).get(10, TimeUnit.SECONDS);
        assertEquals(2, onFx(() -> pager(console).getTabs().size()));
    }

    //  ● Editor
    /** Showing SQL moves focus without executing it or adding history entries. */
    @Test
    void showText() throws Exception {
        onFx(() -> {
            var console = new SqlConsoleControl();
            var stage = new Stage();
            try {
                stage.setScene(new Scene(console, 720, 440));
                stage.show();
                var split = (SplitPane) console.getCenter();
                assertEquals(Orientation.VERTICAL, split.getOrientation());
                assertEquals(0.6, split.getDividerPositions()[0], 0.02);
                var editor = (BorderPane) split.getItems().getFirst();
                var edtSql = (TextArea) editor.getCenter();
                var numbers = (Text) ((Pane) editor.getLeft()).getChildren().getFirst();
                assertTrue(edtSql.isEditable());
                assertFalse(edtSql.isWrapText());
                assertEquals("1", numbers.getText());
                button(console, "Close").requestFocus();
                console.showSqlText("select 'A'\r\nunion all\rselect 'a'");
                assertSame(edtSql, stage.getScene().getFocusOwner());
                assertEquals("select 'A'\nunion all\nselect 'a'", edtSql.getText());
                assertEquals("1\n2\n3", numbers.getText());
                assertTrue(button(console, "Previous").isDisabled());
                assertTrue(button(console, "Next").isDisabled());
                assertEquals(1, pager(console).getTabs().size());
                console.showSqlText(null);
                assertEquals("", edtSql.getText());
                assertEquals("1", numbers.getText());
            } finally {
                stage.close();
            }
            return null;
        });
    }

    /** Waits for the skin to scroll the caret into view after laying out a long script. */
    @Test
    void lineNumbers() throws Exception {
        var stage = onFx(Stage::new);
        try {
            var editor = onFx(() -> {
                var console = new SqlConsoleControl();
                stage.setScene(new Scene(console, 720, 440));
                stage.show();
                console.showSqlText("select 1;\n".repeat(90));
                var split = (SplitPane) console.getCenter();
                var pane = (BorderPane) split.getItems().getFirst();
                var edtSql = (TextArea) pane.getCenter();
                edtSql.positionCaret(edtSql.getLength());
                return pane;
            });
            awaitFx(() -> ((TextArea) editor.getCenter()).getScrollTop() > 0, "Editor scroll");
            onFx(() -> {
                var edtSql = (TextArea) editor.getCenter();
                var numbers = (Text) ((Pane) editor.getLeft()).getChildren().getFirst();
                assertEquals(-edtSql.getScrollTop(), numbers.getTranslateY());
                assertTrue(numbers.getText().endsWith("\n91"));
                assertEquals(edtSql.getBaselineOffset(), numbers.getLayoutY(), 1);
                return null;
            });
        } finally {
            onFx(() -> {
                stage.close();
                return null;
            });
        }
    }

    //  ● Host notifications
    /** The log reports name changes, while the console always keeps the latest settings. */
    @Test
    void connections() throws Exception {
        onFx(() -> {
            var console = new SqlConsoleControl();
            var events = new ArrayList<String>();
            Consumer<String> listener = events::add;
            console.addLogMessageListener(listener);
            var first = new DbConnectionInfo();
            first.setName("Sales");
            var replacement = new DbConnectionInfo();
            replacement.setName("SALES");
            console.setConnection(null);
            console.setConnection(first);
            console.setConnection(first);
            console.setConnection(replacement);
            assertSame(replacement, console.connectionInfo());
            assertEquals(1, events.size());
            replacement.setName("Purchases");
            console.setConnection(replacement);
            console.setConnection(null);
            assertNull(console.connectionInfo());
            assertEquals(List.of("Active connection changed to: Sales", "Active connection changed to: Purchases",
                    "Active connection cleared."), events);
            var log = pager(console).getTabs().getFirst();
            assertEquals("Log", log.getText());
            assertFalse(log.isClosable());
            var edtLog = (TextArea) log.getContent();
            assertFalse(edtLog.isEditable());
            assertFalse(edtLog.isWrapText());
            assertEquals(String.join("\n", events) + "\n", edtLog.getText());
            assertEquals(edtLog.getLength(), edtLog.getCaretPosition());
            console.removeLogMessageListener(listener);
            console.setConnection(first);
            assertEquals(3, events.size());
            assertTrue(edtLog.getText().endsWith("Sales\n"));
            return null;
        });
    }
    /** The host decides whether to close and can unsubscribe during notification. */
    @Test
    void closeRequest() throws Exception {
        onFx(() -> {
            var console = new SqlConsoleControl();
            var events = new ArrayList<String>();
            Runnable listener = () -> events.add("close");
            console.addCloseRequestedListener(() -> console.removeCloseRequestedListener(listener));
            console.addCloseRequestedListener(listener);
            button(console, "Close").fire();
            button(console, "Close").fire();
            assertEquals(List.of("close"), events);
            return null;
        });
    }
}
