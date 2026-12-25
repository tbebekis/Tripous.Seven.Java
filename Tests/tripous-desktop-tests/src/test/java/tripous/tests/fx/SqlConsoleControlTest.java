/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.tests.fx;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

import javafx.geometry.Orientation;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.SplitPane;
import javafx.scene.control.TabPane;
import javafx.scene.control.TextArea;
import javafx.scene.control.ToolBar;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.Pane;
import javafx.scene.text.Text;
import javafx.stage.Stage;
import org.junit.jupiter.api.Test;
import tripous.data.DbConnectionInfo;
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
